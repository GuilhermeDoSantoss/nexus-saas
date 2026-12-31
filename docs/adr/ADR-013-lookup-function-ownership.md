# ADR-013 — Propriedade e privilégios das funções de lookup anteriores ao contexto de tenant

- **Status:** **Aceito.** Alternativa A2 aprovada pelo responsável pelo projeto em 2026-12-21
  (`GOV-23`), depois de aceita como direção em 2026-12-20. A aprovação é da decisão; o estado de
  cada parte da implementação está na seção "Estado da decisão"
- **Data:** 2026-12-20 (proposta); 2026-12-21 (aceite)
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
> `search_path = pg_catalog, pg_temp`. **Accepted** by the project owner on 2026-12-21. The
mechanism and its first production functions (`lookup.identity_of_principal`,
`lookup.memberships_of_principal`) are in `main`; the complete list is `ApprovedLookupAccess`, checked
against the database catalog on every build. The tenant access resolver (`ISO-06`) is their
caller and passes only the `issuer` and `subject` of the identity token validated at login, kept in
the server-side session. The evidence is versioned and reproducible.

## Problema

Antes de existir um tenant validado, a aplicação precisa responder três perguntas, cada uma a
partir de um dado que ainda não é de nenhum tenant: de quais organizações é membro a identidade
autenticada, a qual organização pertence um convite e a qual organização pertence uma cobrança
notificada pelo provedor. Com `FORCE ROW LEVEL SECURITY` e sem `app.tenant_id`, a runtime não vê
nenhuma linha. O problema é responder exatamente essas perguntas, sem criar um caminho genérico de
leitura entre tenants e sem dar privilégio a mais a nenhuma role.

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

## Decisão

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

Cada função tem entrada exata e saída mínima, com a emenda descrita abaixo da tabela. Não existe sobrecarga
que devolva linhas sem argumento, padrão de busca nem SQL dinâmico; `STRICT` faz argumento `NULL` devolver nenhuma linha.

| Função | Entrada | Saída máxima |
|---|---|---|
| Identificador da identidade autenticada (`IAM-04`, acrescentada) | `issuer`, `subject` do token já validado | O `IdentityId` desse par, ou `NULL` |
| Memberships da identidade autenticada | `issuer`, `subject` do token já validado | `tenant_id`, papel e status da organização de cada membership `ACTIVE` dessa identidade |
| Convite a aceitar | hash do token do convite | `tenant_id` e id do convite |
| Cobrança notificada | provedor e referência do provedor | `tenant_id` e id do pagamento |
| Pagamento notificado sem cobrança conhecida (`PAY-05`, acrescentada) | provedor e identificador do pagamento | `tenant_id` e id do pagamento |
| Pagamentos a consultar (`PAY-06`, acrescentada) | quantos, no máximo 100 | `tenant_id` e id de cada pagamento cuja consulta ao provedor já venceu |
| Pagamentos sem desfecho (`PAY-06`, acrescentada) | nenhuma | Um número para a plataforma inteira |
| Divergências sem tratamento (`PAY-06`, acrescentada) | nenhuma | Um número para a plataforma inteira |
| Períodos do PRO que acabaram e não estão na auditoria (`PAY-06`, acrescentada) | quantos, no máximo 100 | `tenant_id` |
| Pagamentos que esperam uma pessoa (`PAY-06`, acrescentada) | quantos, no máximo 100 | `tenant_id`, id do pagamento e da divergência, motivo e desde quando. **Só para o operador**: a aplicação não pode executá-la |

O banco não tem como saber quem está chamando: a restrição "à identidade autenticada" é garantida
pela aplicação, que só passa `issuer` e `subject` extraídos do token validado, nunca de entrada do
cliente. Isso é verificado no `ISO-06` (Tenant Resolver), o código que chama a função: a borda HTTP
lê o par só da sessão, uma regra ArchUnit impede outros módulos de construir o valor que o carrega,
e testes provam que cabeçalhos, query e uma identidade de sessão divergente não mudam o resultado.

**Emenda do `PAY-06` (2026-12-29), a confirmar pelo responsável.** Até aqui toda função respondia sobre algo que
quem chama já conhecia: um principal, um hash, uma chave. A rotina de reconciliação não tem organização nem
pessoa, e a pergunta dela é justamente *quais* pagamentos têm trabalho a fazer. `lookup.payments_to_check` é a
primeira função que **lista** linhas de várias organizações, e por isso é mais estreita em tudo o mais:

- devolve dois identificadores aleatórios por linha e nada sobre o pagamento: nem estado, valor, pessoa ou
  cobrança. Ler ou mudar o pagamento continua a exigir uma transação da organização dele, sob RLS;
- devolve só o que está vencido, no máximo 100 linhas, qualquer que seja o número pedido;
- não altera nem reserva nada. Quem trata cada pagamento o pega na transação da organização.

O que uma sessão da runtime comprometida ganha com ela: a relação de organizações com pagamento a consultar, sem
nome nem dado do pagamento. O contexto de organização que a rotina usa depois é uma exceção nomeada, sem pessoa e
sem permissão (`SystemTenantAccess`), que duas regras ArchUnit restringem às rotinas citadas pelo nome, cada uma
chamada só pelo próprio agendador.

Alternativas descartadas: `BYPASSRLS` ou policy sem tenant para a runtime (proibidos pelo ADR-002); percorrer
todas as organizações, uma transação para cada (custo proporcional ao número de clientes a cada dez segundos, e
exigiria uma função que listasse **todas** elas); uma role de banco e um processo só para a rotina (mais uma
credencial e um segundo pool para proteger dois identificadores; cabe reavaliar com o worker do P1).

`lookup.overdue_payments` alimenta o alerta de pagamento sem desfecho, e `lookup.untreated_divergences` o de dinheiro
sem tratamento. Cada uma devolve uma contagem, sem dizer de quem. As duas de 2026-12-31 seguem a mesma forma:
`lookup.untreated_contradictions` alimenta o alerta de pagamento confirmado que o provedor passou a negar, e
`lookup.open_payments` o indicador de pagamentos à espera de um desfecho.

**`lookup.expirations_to_record`** (2026-12-30) faz para o fim do PRO o que `payments_to_check` faz para a
reconciliação: diz em quais organizações acabou um período que ainda não está na auditoria. Devolve só o `tenant_id`,
no máximo 100 linhas, a do fim mais antigo primeiro. É a mais estreita das três: o que ela revela é que aquela
organização teve um PRO que acabou há pouco, e deixa de revelar assim que a rotina passa. O período, a data e o
pagamento ficam atrás do RLS. A alternativa de percorrer todas as organizações foi descartada pelo mesmo motivo de
antes.

**`lookup.payments_to_treat`** é a outra que lista linhas de várias organizações, e a única que a role da aplicação
não executa. Quem a executa é a dona das funções do operador de pagamentos, que só responde a um operador cadastrado e
ativo ([runbook](../operations/runbooks/payment-treatment.md)). Por isso pode dizer o motivo, que as duas da aplicação
não dizem; valor e cobrança continuam fora, e só aparecem depois, dentro da organização. Desde 2026-12-31 ela lista
também a contradição que espera por alguém, com o motivo `CONTRADICTED` e sem dizer o que o provedor respondeu. Fica no
schema `lookup`, e não na role nova, para que uma só role continue a ver mais de uma organização de cada vez. As três
entram na mesma confirmação pendente da emenda.

**A cobrança notificada são duas funções** (`PAY-05`, 2026-12-30). `lookup.payment_of_charge` é a prevista na lista
original: provedor e referência exatos. `lookup.payment_by_identifier` foi acrescentada porque a referência pode não
estar gravada: quando a resposta da criação se perde, a única pista que a notificação traz é o identificador que a
plataforma enviou, um UUID aleatório. Ela recebe também o provedor, para que a mensagem de um não alcance o pagamento
feito com outro. As duas devolvem dois identificadores e nada sobre o pagamento, e só são chamadas depois de provado
quem enviou a mensagem ([pagamentos](../architecture/PAYMENTS.md), seção 4.8). Juntar as duas numa função só, com a
regra de precedência dentro do banco, foi descartado: a regra é de negócio e fica no caso de uso, onde é testada.

### Funções em produção

| Função | Changeset | Desde |
|---|---|---|
| `lookup.identity_of_principal(text, text) returns uuid` | `identity-lookup-identity-of-principal` | `IAM-04`, 2026-12-21 |
| `lookup.payments_to_check(integer) returns table (tenant_id uuid, payment_id uuid)` | `payments-lookup-payments-to-check` | `PAY-06`, em `main` (PR 113) |
| `lookup.overdue_payments() returns bigint` | `payments-lookup-overdue-payments` | `PAY-06`, em `main` (PR 113) |
| `lookup.expirations_to_record(integer) returns table (tenant_id uuid)` | `entitlements-lookup-expirations-to-record` | `PAY-06`, em `main` (PR 116) |
| `lookup.payments_to_treat(integer) returns table (tenant_id uuid, payment_id uuid, divergence_id uuid, reason text, since timestamptz)` | `payments-lookup-payments-to-treat` | `PAY-06`, em `main` (PR 115) |
| `lookup.untreated_divergences() returns bigint` | `payments-lookup-untreated-divergences` | `PAY-06`, em `main` (PR 115) |
| `lookup.payment_of_charge(text, text) returns table (tenant_id uuid, payment_id uuid)` | `payments-lookup-payment-of-charge` | `PAY-05`, em `main` (PR 118) |
| `lookup.payment_by_identifier(text, uuid) returns table (tenant_id uuid, payment_id uuid)` | `payments-lookup-payment-by-identifier` | `PAY-05`, em `main` (PR 118) |
| `lookup.untreated_contradictions() returns bigint` | `payments-lookup-contradictions` | `PAY-06`, em revisão |
| `lookup.open_payments() returns bigint` | `payments-lookup-contradictions` | `PAY-06`, em revisão |

A tabela traz só as funções cuja justificativa está neste ADR. A relação completa das dezoito, com assinatura, retorno
e colunas lidas, é `ApprovedLookupAccess`, conferida contra o catálogo do banco a cada build.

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
| **A2** — schema dedicado de propriedade de R, transferência | Funciona. DDL comum como R; função não é executável por `PUBLIC`; L termina sem nenhum privilégio no schema | **Escolhida** |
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

## Estado da decisão

Aprovar a decisão não conclui as capacidades que dependem dela. Cada dimensão tem evidência
própria:

| Dimensão | Estado | Evidência |
|---|---|---|
| Decisão arquitetural | **Aprovada** (2026-12-21, `GOV-23`) | Este ADR; [checklist](../PROJECT_CHECKLIST.md#decisões-tomadas) |
| Infraestrutura | **Implementada, em `main`** (PR 17) | Schema `lookup` no provisionamento; changeset `tenant-isolation-restricted-lookup-schema`; `RestrictedLookupCatalog` (17 regras) e `ApprovedLookupAccess` no build |
| Validação com fixtures | **Concluída** (`ISO-03`) | Receita executada pelo Liquibase 5.0.5 em PostgreSQL 17.12: transferência, falha no meio sem resíduo, substituição, sequestro por `pg_temp`, enumeração ([lookup restrito](../architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md)) |
| Validação com tabela real | **Concluída para todas as funções** | `lookup.identity_of_principal` sobre `identities` (PR 19, em `main`). `lookup.memberships_of_principal` sobre `identities`, `memberships` e `tenants` (`ORG-06`, PR 34, em `main`), com 9 testes em PostgreSQL real e verificação no laboratório de recuperação. `lookup.invitation_by_token_hash` sobre `invitations` (`ACC-04`, em `main`). `lookup.payments_to_check` e `lookup.overdue_payments` sobre `payment_checks` e `payments` (`PAY-06`, PR 113, em `main`); `lookup.payments_to_treat` e `lookup.untreated_divergences` sobre `payments`, `payment_divergences` e `payment_treatments` (`PAY-06`, PR 115, em `main`); `lookup.expirations_to_record` sobre `subscriptions` (`PAY-06`, PR 116, em `main`); `lookup.payment_of_charge` e `lookup.payment_by_identifier` sobre `payments` (`PAY-05`, PR 118, em `main`); `lookup.untreated_contradictions` sobre `payment_contradictions` e `payment_treatments`, e `lookup.open_payments` sobre `payments` (`PAY-06`, em revisão) |
| Emenda do `PAY-06`: as três funções que listam linhas de várias organizações | **Implementada; aguarda confirmação do responsável** | "O que cada função pode revelar", acima; `PaymentReconciliationIntegrationTest`, `PaymentTreatmentIntegrationTest`, `PlanExpirationIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest` |
| Capacidade funcional | **Implementada no `ISO-06`** (em `main`) | O Tenant Resolver resolve o tenant da rota pela função de memberships e prova que só `issuer` e `subject` do token validado chegam a ela ([resolução do tenant](../architecture/TENANT_ACCESS_RESOLUTION.md)) |
| Restauração de backup | **Procedimento implementado e exercitado em laboratório** (`VAL-03`, 2026-12-21) | Restauração pelo administrador do cluster, em uma transação, sem `--no-owner`; dono `nexus_lookup`, `SECURITY DEFINER`, `search_path` e `EXECUTE` da função conferidos por impressão digital do catálogo e pela sonda como `nexus_app` ([runbook](../operations/runbooks/database-recovery.md)) |

## Consequências

- **Positivas.** O runtime continua sem nenhum caminho genérico entre tenants. Um defeito em uma
  função de lookup alcança, no máximo, leitura das colunas concedidas a `nexus_lookup`. As
  migrations continuam sendo DDL comum da role de migrations. O risco `R-13` (a receita antiga não
  funcionava) foi mitigado pela receita validada no `ISO-03` e **fechado** no `IAM-04`, quando a
  primeira função real (`identity_of_principal`) passou pela verificação de catálogo no schema da
  aplicação. O fechamento cobre o risco de propriedade e configuração; o risco funcional de uma
  função ou de quem a chama revelar vínculos é outro, `R-06`, e continua aberto.
- **Negativas e trade-offs aceitos.** O script de provisionamento ganha um schema. Alterar uma
  função custa quatro comandos em vez de um. A transferência de propriedade é um padrão pouco
  comum e precisa estar comentada em cada changeset.
- **Riscos residuais.**
  - Uma injeção de SQL em `nexus_app` ainda pode chamar a função com argumentos escolhidos. O
    alcance é a membership de uma identidade cujo par `issuer` + `subject` o atacante já conheça.
    A mitigação primária continua sendo SQL sempre parametrizado (ADR-002).
  - O banco não sabe quem chama: se o código chamador passar `issuer` e `subject` vindos do
    cliente, e não do token validado, a função responde por outra identidade (`R-06`; o chamador de
    produção foi verificado no `ISO-06`).
  - Restaurar um backup como a role de migrations falha na transferência de propriedade (ver
    "Itens não verificados"): o procedimento de restauração precisa de superusuário (`VAL-03`).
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
- ~~Restauração de um `pg_dump`~~ **Verificada manualmente em 2026-12-21** (`pg_dump` e
  `pg_restore` 17.12, formato custom, schemas `public` e `lookup`, banco migrado do Compose).
  Banco novo preparado como o provisionamento (`public` de `nexus_migrator`, schema `lookup`
  criado), entradas `SCHEMA` retiradas da lista e restauração **como superusuário**: dono, ACL,
  `SECURITY DEFINER` e `search_path` da função, ACL dos schemas, `ENABLE` e `FORCE`, policies e
  grants por coluna de `identities` idênticos aos da origem. Restauração em banco vazio sem essa
  preparação falha em `CREATE SCHEMA public` (`already exists`). Restauração **como
  `nexus_migrator`** falha em `ALTER FUNCTION ... OWNER TO nexus_lookup` com `permission denied
  for schema lookup` (o mesmo motivo do `R-13`) e, com `--exit-on-error`, deixa a função criada
  com dono errado: o banco parcial precisa ser descartado. O procedimento oficial, a automação e a
  medição de RTO e RPO são do `VAL-03`.
- Plano de consulta: medido em laboratório no `ISO-03` (acesso só por índice, inclusive para uma
  identidade em 50 organizações). Custo sob carga: `ISO-05`.
- As funções de convite e de cobrança seguem o mesmo modelo por analogia; a de memberships foi
  executada sobre fixtures e, no `ORG-06`, sobre as tabelas reais.
- O teste de que a aplicação só passa `issuer` e `subject` do token validado existe desde o `ISO-06`.
- A função de memberships no schema real entrou com o `ORG-06`, sobre `identities`, `memberships`
  e `tenants`.

## Dependências futuras

| Quem depende | O que precisa deste ADR | Microtarefa |
|---|---|---|
| Função de memberships no schema real | **Atendido** no `ORG-06`: criada no changeset de `memberships`, com a receita e a declaração em `ApprovedLookupAccess.APPLICATION` | `ORG-06` |
| Tenant Resolver | **Atendido** no `ISO-06`: chama só com `issuer` e `subject` da sessão validada; testes e regra ArchUnit que provam isso | `ISO-06` |
| Função de convite | **Atendido** no `ACC-04`. Entrada: hash do token; saída: `tenant_id` e id do convite | `ACC-04` |
| Função de cobrança | **Atendido**: provedor e referência, ou provedor e identificador do pagamento; saída: `tenant_id` e id do pagamento | `PAY-05` |
| Custo das funções sob carga | `EXPLAIN ANALYZE` com volume | `ISO-05` |
| Backup e restauração | **Atendido** no `VAL-03`, em laboratório ([runbook](../operations/runbooks/database-recovery.md)): procedimento como superusuário, depois do provisionamento | `VAL-03` |

## Referências

- PostgreSQL 17 — `ALTER FUNCTION`: https://www.postgresql.org/docs/17/sql-alterfunction.html
- PostgreSQL 17 — Writing `SECURITY DEFINER` Functions Safely:
  https://www.postgresql.org/docs/17/sql-createfunction.html#SQL-CREATEFUNCTION-SECURITY
- PostgreSQL 17 — Row Security Policies: https://www.postgresql.org/docs/17/ddl-rowsecurity.html
- [ADR-002](ADR-002-shared-database-row-level-security.md) — PostgreSQL compartilhado com
  Row-Level Security
- [Kit de reprodução](../security/investigations/lookup-function-ownership/README.md)
