# ADR-013 — Propriedade e privilégios das funções de lookup anteriores ao contexto de tenant

- **Status:** Aceito como direção arquitetural em 2026-12-20 (`GOV-23`): alternativa A2.
  Mecanismo implementado e validado em 2026-12-21 (`ISO-03`): schema `lookup`, privilégios,
  verificação de catálogo no build e a receita executada pelo Liquibase 5.0.5 sobre PostgreSQL
  17.12, com fixtures. Em 2026-12-21 (`IAM-04`) entrou a primeira função de produção,
  `lookup.identity_of_principal`, criada pela receita e aprovada pela verificação de catálogo no
  schema da aplicação (seção "Funções em produção"). A função de memberships depende de `ORG-01` e
  `ORG-02`. A aprovação definitiva é do responsável pelo projeto
- **Data:** 2026-12-20
- **Capacidades afetadas:** Tenant Isolation; Identity and Access Management; Team Membership &
  Invitations; Payment Processing
- **Prioridade:** P0

> **English summary.** ADR-002 requires the pre-context lookups (memberships of the authenticated
> identity, invitation by token hash, charge by provider reference) to be narrow `SECURITY DEFINER`
> functions owned by `nexus_lookup`. The documented recipe (`ALTER FUNCTION ... OWNER TO
> nexus_lookup`) fails on PostgreSQL 17.12 with `permission denied for schema public`. Six
> alternatives were reproduced against a real server. Proposed: a dedicated schema owned by the
> migration role, functions created by it and transferred to `nexus_lookup` under a `CREATE` grant
> that is given and taken back inside the same migration transaction, schema-qualified bodies and
> `search_path = pg_catalog, pg_temp`. The evidence is versioned and reproducible.

## Contexto

O [ADR-002](ADR-002-shared-database-row-level-security.md) define que três consultas acontecem
antes de existir um tenant validado e que cada uma é uma função `SECURITY DEFINER` de propósito
único, de propriedade de `nexus_lookup` (role sem login, sem `BYPASSRLS`), executável apenas por
`nexus_app`. O Blueprint v3.1 exige "lookup restrito à identidade autenticada, com role de acesso
mínimo separada", sem superusuário.

A receita que estava na guideline de banco não funciona. No PostgreSQL 17.12, transferir a
propriedade de uma função exige duas condições independentes de quem executa o comando:

1. poder assumir a nova dona (`SET ROLE`), o que o provisionamento já concede a `nexus_migrator`;
2. a **nova dona** ter `CREATE` no schema da função, o que `nexus_lookup` não tem em `public`.

A segunda condição falha com `ERROR: 42501 permission denied for schema public`. O problema estava
registrado como risco `R-13`. Este ADR decide **onde as funções vivem, quem as cria e quais
privilégios restam depois da migration**, com base em experimentos e não em leitura de
documentação.

Restrições que a decisão precisa respeitar:

- nenhuma função genérica capaz de consultar dados arbitrários de qualquer organização;
- nada de `BYPASSRLS` ou superusuário no runtime;
- `ENABLE` e `FORCE ROW LEVEL SECURITY` permanecem em todas as tabelas tenant-scoped;
- `nexus_app` continua sem ser membro de nenhuma role;
- o script de provisionamento (única etapa que roda como superusuário) deve crescer o mínimo.

## Evidência

Todos os fatos abaixo foram observados em um container novo de `postgres:17.12-alpine` (o digest
fixado no `compose.yaml`), provisionado pelo script do projeto e com o changeset de base aplicado
como `nexus_migrator`. O kit é versionado em
[`docs/security/investigations/lookup-function-ownership/`](../security/investigations/lookup-function-ownership/README.md):
um script sobe o container, executa cada experimento, grava a saída ao lado do SQL e confere todas
as asserções. Última execução: **65 de 65 verificações de valor verdadeiras, 70 de 70 SQLSTATE
iguais ao esperado, 47 linhas de erro, todas previstas**.

O modelo usado é descartável (`tenants`, `identities`, `memberships` com a policy normativa); não
é o schema do produto, que ainda não existe.

## Decisão proposta

**Alternativa A2: schema dedicado de propriedade da role de migrations, com transferência de
propriedade das funções.**

1. **Schema dedicado** `lookup`, criado pelo script de provisionamento com
   `CREATE SCHEMA lookup AUTHORIZATION nexus_migrator`. `nexus_migrator` não tem `CREATE` no banco
   e por isso não pode criar o schema; conceder esse privilégio alargaria a role de migrations.
2. **A função é criada por `nexus_migrator`**, em changeset comum, sem `SET ROLE`. Funções criadas
   por `nexus_migrator` já nascem sem `EXECUTE` para `PUBLIC`, por causa dos privilégios padrão do
   changeset de base.
3. **`EXECUTE` é concedido a `nexus_app` antes da transferência.** Depois dela, `nexus_migrator`
   deixa de poder alterar a lista de privilégios da função.
4. **Transferência com `CREATE` transitório no schema dedicado**, tudo na mesma transação do
   changeset:

   ```sql
   revoke all on function lookup.memberships_of_principal(text, text) from public;
   grant execute on function lookup.memberships_of_principal(text, text) to nexus_app;
   grant create on schema lookup to nexus_lookup;
   alter function lookup.memberships_of_principal(text, text) owner to nexus_lookup;
   revoke create on schema lookup from nexus_lookup;
   ```

   O `GRANT` não confirmado nunca é visível a outra sessão (verificado com duas sessões
   concorrentes). Depois do commit, `nexus_lookup` não tem `CREATE` nem `USAGE` no schema e a
   função continua funcionando: a dona de uma função não precisa de privilégio no schema que a
   contém.
5. **Corpo com nomes qualificados por schema e `search_path` fixado com `pg_temp` por último:**

   ```sql
   create function lookup.memberships_of_principal(p_issuer text, p_subject text)
     returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
     language sql
     stable
     strict
     security definer
     set search_path = pg_catalog, pg_temp
   as $$
     select m.tenant_id, m.role, m.status, t.status
       from public.identities i
       join public.memberships m on m.identity_id = i.id
       join public.tenants t on t.id = m.tenant_id
      where i.issuer = p_issuer
        and i.subject = p_subject
   $$;
   ```

   A forma `set search_path = pg_catalog, public`, que estava na guideline, **é sequestrável**:
   quando `pg_temp` não é listado, o PostgreSQL o consulta primeiro para relações. O experimento
   criou tabelas temporárias com os mesmos nomes e a função devolveu a linha forjada.
6. **Leitura de `nexus_lookup`:** `SELECT` por coluna, apenas nas colunas que a função lê, mais
   policies `FOR SELECT TO nexus_lookup` nas tabelas envolvidas. Só os grants não bastam: com
   `FORCE` e sem policy aplicável, a role não enxerga nenhuma linha.
7. **`nexus_app` recebe** `USAGE` no schema `lookup` e `EXECUTE` em cada função. Nada mais.
8. **`TEMPORARY` continua revogado** de `nexus_app` e de `PUBLIC` no banco (já é assim). É a
   barreira externa: sem ela o sequestro por `pg_temp` nem pode ser tentado.
9. **Alterar o corpo de uma função** é `DROP` + criar + conceder + transferir, no mesmo changeset.
   `CREATE OR REPLACE` como `nexus_migrator` falha com `must be owner`, o que é o comportamento
   desejado: a função publicada não muda sem passar de novo por todos os passos.

O que este ADR fixa é o modelo de propriedade e de privilégios. A implementação (`ISO-03`) fixou o
schema `lookup` e o contrato da função de memberships:

```sql
lookup.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, tenant_status text)
```

Diferença em relação ao esboço acima: a função devolve **só memberships `ACTIVE`** e por isso não
devolve `membership_status` (seria sempre o mesmo valor). Uma membership `REVOKED` não aparece; uma
organização `SUSPENDED` aparece com o status, para o Resolver responder `403` (`GOV-15`). O
contrato completo, a matriz de privilégios e as provas estão em
[`RESTRICTED_MEMBERSHIP_LOOKUP.md`](../architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md).

### O que cada função pode revelar

Cada função tem entrada exata e saída mínima. Não existe sobrecarga sem argumento, padrão de busca
nem SQL dinâmico; `STRICT` faz argumento `NULL` devolver nenhuma linha.

| Função | Entrada | Saída máxima |
|---|---|---|
| Identificador da identidade autenticada (`IAM-04`, acrescentada) | `issuer`, `subject` do token já validado | O `IdentityId` desse par, ou `NULL` |
| Memberships da identidade autenticada | `issuer`, `subject` do token já validado | `tenant_id`, papel e status da organização de cada membership `ACTIVE` dessa identidade |
| Convite a aceitar | hash do token do convite | `tenant_id` e id do convite |
| Cobrança notificada | provedor e referência do provedor | `tenant_id` e id do pagamento |

O banco não tem como saber quem está chamando: a restrição "à identidade autenticada" é garantida
pela aplicação, que só passa `issuer` e `subject` extraídos do token validado, nunca de entrada do
cliente. Isso é verificado por teste e revisão no `ISO-06` (Tenant Resolver), o primeiro código que
chama a função.

### Funções em produção

| Função | Changeset | Desde |
|---|---|---|
| `lookup.identity_of_principal(text, text) returns uuid` | `identity-lookup-identity-of-principal` | `IAM-04`, 2026-12-21 |

**Por que uma quarta função, não prevista na lista original.** O registro da identidade global
(`IAM-04`) precisa do identificador de **um** principal antes de existir qualquer tenant: no
primeiro acesso ele acabou de ser criado, nos seguintes já existia. A tabela `identities` é global
e a runtime só pode inserir nela. Alternativas descartadas:

- dar `SELECT` à runtime: enumeração de todos os pares de todos os clientes;
- `ON CONFLICT (issuer, subject)` ou `RETURNING`: o PostgreSQL 17 exige `SELECT` nas colunas para
  isso (`42501` observado);
- uma função de lookup que **insere**: daria escrita à role de lookup, que só lê.

A função segue a mesma receita, entrada exata, `STRICT` e um único valor de saída. Ela responde se
um par conhecido está registrado, e nada mais. Detalhes em
[identidade global](../architecture/GLOBAL_IDENTITY.md).

**Sobre `STABLE`.** A exigência de função não volátil não garante somente leitura: uma função
`STABLE` ainda pode chamar uma função volátil que grava, ou `set_config`, como observado no
PostgreSQL 17.12. A garantia vem dos privilégios da dona, que só lê colunas declaradas e não
executa nada criado pelas migrations. O corpo de cada função continua sendo item de revisão
([lookup restrito](../architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md), seção 8).

## Alternativas consideradas

Legenda: R = `nexus_migrator`, A = `nexus_app`, L = `nexus_lookup`.

| Alternativa | O que foi observado | Motivo do descarte |
|---|---|---|
| **A1** — schema dedicado de propriedade de L; função criada sob `SET LOCAL ROLE nexus_lookup` | Funciona. Função criada como L **nasce executável por `PUBLIC`**, porque os privilégios padrão do changeset de base valem só para objetos criados por R. Todo DDL do schema roda sob `SET ROLE`; um changeset que esquece `RESET ROLE` tenta gravar o controle da ferramenta de migrations como L e falha | Viável, mas com duas armadilhas permanentes (`EXECUTE` para `PUBLIC` e cerimônia de `SET ROLE`) que A2 não tem |
| **A2** — schema dedicado de propriedade de R, transferência | Funciona. DDL comum como R; função não é executável por `PUBLIC`; L termina sem nenhum privilégio no schema | **Proposta** |
| **B** — manter em `public`, com `CREATE` transitório em `public` | Funciona, e o `GRANT` não confirmado é invisível a outras sessões. Se o `REVOKE` for esquecido, L passa a poder criar tabelas e funções no schema que contém todas as tabelas de tenant | Mesmo mecanismo de A2, com raio de dano maior em caso de erro |
| **C** — função `SECURITY DEFINER` de propriedade de R (dona das tabelas) | Com `FORCE`, devolve **zero linhas**, com ou sem contexto. Só funciona com policy `FOR SELECT TO nexus_migrator` (a role que executa todo DDL passa a ler memberships de todos os tenants) ou sem `FORCE`. Um defeito na função herda o poder de R: remover RLS, criar policy `USING (true)`, apagar tabelas | Contraria `FORCE`; raio de dano máximo |
| **D** — ramo adicional na policy, chaveado no principal (sem função) | Funciona como bootstrap. Policies permissivas são combinadas com `OR`: dentro de uma transação do tenant A, a consulta devolveu também a linha do tenant B do mesmo principal. É reparável tornando os ramos mutuamente exclusivos, mas exige `SELECT` de A em `identities` e espalha a exceção por três policies | A policy de negócio deixa de ter um único predicado, que é a invariante do ADR-002 |
| **E** — `SET LOCAL ROLE nexus_lookup` a partir do runtime | Exige tornar A membro de L. Depois disso a sessão de runtime lista todas as memberships de todos os tenants; com herança padrão, até consultas comuns sem contexto as devolvem | Acesso genérico entre tenants, proibido pelos requisitos |
| Conceder `CREATE` no banco a R para que ele crie o schema | Funciona | Alarga a role de migrations para economizar uma linha no script de provisionamento |
| `BYPASSRLS` ou superusuário para o runtime | Não testado | Proibido pelos requisitos e pelo ADR-002 |

Comparação das três alternativas viáveis:

| Critério | A1 | A2 | B |
|---|---|---|---|
| Acréscimo ao script de provisionamento | `CREATE SCHEMA ... AUTHORIZATION nexus_lookup` | `CREATE SCHEMA ... AUTHORIZATION nexus_migrator` | Nenhum |
| Privilégios permanentes de L | Dona do schema e das funções | Dona só das funções | Dona só das funções |
| `EXECUTE` para `PUBLIC` ao criar | Sim, até revogar | Não | Não |
| Erro de migration mais provável | Esquecer `RESET ROLE` (falha fechada) ou esquecer o `REVOKE` de `PUBLIC` (falha aberta) | Esquecer o `REVOKE CREATE` no schema dedicado | Esquecer o `REVOKE CREATE` em `public` |
| Alcance desse erro | Função executável por qualquer role | L pode criar objetos em um schema que só contém funções de lookup | L pode criar objetos ao lado de todas as tabelas de tenant |

## Consequências

- **Positivas.** O runtime continua sem nenhum caminho genérico entre tenants. Um defeito em uma
  função de lookup alcança, no máximo, leitura das colunas concedidas a `nexus_lookup`. As
  migrations continuam sendo DDL comum da role de migrations. O risco `R-13` (a receita antiga não
  funcionava) foi mitigado pela receita validada no `ISO-03` e **fechado** no `IAM-04`, quando a
  primeira função real (`identity_of_principal`) passou pela verificação de catálogo no schema da
  aplicação.
- **Negativas e trade-offs aceitos.** O script de provisionamento ganha um schema. Alterar uma
  função custa quatro comandos em vez de um. A transferência de propriedade é um padrão pouco
  comum e precisa estar comentada em cada changeset.
- **Risco residual.** Uma injeção de SQL em `nexus_app` ainda pode chamar a função com argumentos
  escolhidos. O alcance é a membership de uma identidade cujo par `issuer` + `subject` o atacante
  já conheça. A mitigação primária continua sendo SQL sempre parametrizado (ADR-002).
- **Dependência de revisão.** Uma função criada nesse schema por outra role que não
  `nexus_migrator` nasceria executável por `PUBLIC`. É item de Code Review e é reprovada no build
  (`LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED`).
- **Bancos já provisionados** não têm o schema `lookup`: a migration falha fechada e o passo de
  superusuário está validado no [runbook de falha de migration](../operations/runbooks/migration-failure.md).

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção (implementada em `ISO-03`, regras de `RestrictedLookupCatalog`) |
|---|---|---|
| `search_path` sem `pg_temp` por último, ou nomes sem schema | Função sequestrável por tabela temporária, se `TEMPORARY` for concedido algum dia | `LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED`; teste adversarial com relações temporárias plantadas |
| Conceder `TEMPORARY` a `nexus_app` ou a `PUBLIC` | Remove a barreira externa do sequestro | `schemaPrivilegesAreDenyByDefault` (`DatabaseFoundationIntegrationTest`); para `nexus_lookup`, `LOOKUP_ROLE_CAN_CREATE` |
| Esquecer o `REVOKE CREATE` depois da transferência | `nexus_lookup` passa a poder criar objetos no schema dedicado | `LOOKUP_ROLE_CAN_CREATE` (mutação executada: detectada) |
| Tornar `nexus_app` membro de `nexus_lookup` | Leitura de memberships de todos os tenants | `runtimeRoleIsNotMemberOfAnyOtherRole`; `onlyTheMigrationRoleMayAssumeTheLookupRoleAndItCannotPassItOn` fixa os membros exatos |
| Policy `FOR SELECT TO nexus_lookup` mais larga que a função precisa | Um defeito na função revela mais colunas ou linhas | `LOOKUP_READ_NOT_APPROVED` e `LOOKUP_POLICY_NOT_APPROVED`, contra a declaração por coluna |
| Função com argumento opcional, padrão de busca ou SQL dinâmico | Enumeração de identidades ou de organizações | `LOOKUP_FUNCTION_NOT_PLAIN_SQL`, `LOOKUP_FUNCTION_NOT_STRICT`, resultado fixado na declaração; teste com `NULL`, vazio, curingas e aspas |
| Criar a função com dono `nexus_migrator` "para simplificar" | Zero linhas com `FORCE`, ou pressão para remover `FORCE` | `LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE` |
| Nova função no schema sem revisão | Leitura entre tenants fora do que foi aprovado | `LOOKUP_FUNCTION_NOT_APPROVED`: toda função precisa estar em `ApprovedLookupAccess` |

## Itens não verificados

- ~~Execução pelo Liquibase 5~~ **Verificada em `ISO-03`** (Liquibase 5.0.5): criação e
  transferência no mesmo changeset; uma falha entre o `GRANT CREATE` e o `REVOKE` não deixa
  função, `CREATE` nem linha no histórico; `CREATE OR REPLACE` da função publicada é recusado; a
  substituição por `DROP` + receita completa mantém o modelo.
- Restauração de um `pg_dump`: o dump registra `ALTER FUNCTION ... OWNER TO nexus_lookup`; a ordem
  de restauração em um banco vazio não foi exercitada.
- Plano de consulta: medido em laboratório no `ISO-03` (acesso só por índice, inclusive para uma
  identidade em 50 organizações). Custo sob carga: `ISO-05`.
- As funções de convite e de cobrança seguem o mesmo modelo por analogia; só a de memberships foi
  executada, e sobre fixtures.
- O teste de que a aplicação só passa `issuer` e `subject` do token validado depende de `ISO-06`.
- A função de memberships no schema real depende de `IAM-04`, `ORG-01` e `ORG-02`.

## Referências

- PostgreSQL 17 — `ALTER FUNCTION`: https://www.postgresql.org/docs/17/sql-alterfunction.html
- PostgreSQL 17 — Writing `SECURITY DEFINER` Functions Safely:
  https://www.postgresql.org/docs/17/sql-createfunction.html#SQL-CREATEFUNCTION-SECURITY
- PostgreSQL 17 — Row Security Policies: https://www.postgresql.org/docs/17/ddl-rowsecurity.html
- [ADR-002](ADR-002-shared-database-row-level-security.md) — PostgreSQL compartilhado com
  Row-Level Security
- [Kit de reprodução](../security/investigations/lookup-function-ownership/README.md)
