# Memberships: o vínculo entre uma pessoa e uma organização

> **English summary.** `ORG-06` delivers the membership aggregate and the `memberships` table:
> one row per (organization, identity), primary key `(tenant_id, identity_id)`, an independent
> role per organization (`OWNER`, `ADMIN`, `MANAGER`, `MEMBER`, `VIEWER`) and a status (`ACTIVE`,
> `REVOKED`). The table follows the Row-Level Security baseline exactly (ENABLE + FORCE, canonical
> policy in `USING` and `WITH CHECK`); the runtime role reads its own organization's rows and
> inserts three columns, nothing else. The same delivery replaces the fixture-only membership
> lookup with the production function `lookup.memberships_of_principal`, owned by `nexus_lookup`
> per ADR-013 (A2), which returns only the active memberships of one validated principal. Listing,
> role changes and removal are member administration (`ACC-02`, see MEMBER_ADMINISTRATION.md);
> deciding what a role may do is the permission matrix (`ACC-01`), and choosing the tenant from the
> route is the resolver (`ISO-06`).

**Estado:** implementado, testado e **integrado** na `main` (PR 34, `f4c0640`, CI e CodeQL verdes);
aceito pelo responsável em 2026-12-22. Listar, trocar papel e remover membros são a
[administração de membros](MEMBER_ADMINISTRATION.md) (`ACC-02`), que acrescentou o
privilégio de `UPDATE (role, status)` e o carimbo de `revoked_at` pelo banco descritos na seção 4.

<p align="center">
  <a href="diagrams/rendered/37-global-identity.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/37-global-identity.dark.svg">
      <img src="diagrams/rendered/37-global-identity.light.svg" width="720" alt="Uma pessoa sintética, várias organizações. O login do BFF registra uma identidade global por emissor e sujeito. Ela é OWNER da Empresa A, MANAGER da B e MEMBER da C, foi removida da D e é membro da E, que está suspensa. A listagem das organizações da pessoa usa a função de lookup restrita numa única consulta e devolve A, B, C e E com nome, slug, status e papel; D não aparece. Cada requisição nomeia a organização na rota e o resolvedor de tenant a autoriza de novo: A, B e C entregam o papel, D responde 404, E responde 403. Duas abas em organizações diferentes são requisições independentes, sem escolha guardada no servidor.">
    </picture>
  </a>
</p>

Fonte e variantes da imagem: [índice dos diagramas](diagrams/README.md), visões 17, 36, 37 e 38.

## 1. Quatro perguntas diferentes

| Pergunta | Quem responde | Estado |
|---|---|---|
| Quem é esta pessoa? (autenticação) | Keycloak e a validação do token; `identities` guarda (issuer, subject) | Implementado (`IAM-02`, `IAM-04`) |
| Esta pessoa pertence a esta organização, com que papel? | **`memberships`** | **Implementado** (`ORG-06`, este documento) |
| O que esse papel pode fazer aqui? (autorização) | Matriz de permissões do módulo `access` | Implementado (`ACC-01`, [autorização por papel](AUTHORIZATION.md)) |
| Que dados esta transação enxerga? (isolamento) | Contexto de tenant + Row-Level Security | Implementado (`ISO-01`, `ISO-02`) |

Misturar as quatro é a origem dos vazamentos típicos de SaaS: tratar "está autenticado" como
"pode ver a empresa", ou "tem papel em A" como "tem papel". Aqui cada uma tem seu componente, e a
membership só responde à segunda.

## 2. Modelo de domínio

Pacote `organizations.domain.membership`, Java puro:

| Tipo | Responsabilidade |
|---|---|
| `Membership` | Agregado identificado por `(TenantId, IdentityId)`, sem identificador artificial. `grant` cria sempre `ACTIVE`; `restore` reidrata do banco; `revoke` e `changeRole` vieram com a administração de membros (`ACC-02`) e `rejoin`, com os convites (`ACC-04`); `grantsAccess()` é verdadeiro só para `ACTIVE`. Sem setters. |
| `MembershipRole` | `OWNER`, `ADMIN`, `MANAGER`, `MEMBER`, `VIEWER`. O enum nomeia o papel; não decide permissão. |
| `MembershipStatus` | `ACTIVE`, `REVOKED`. A única volta aprovada, `REVOKED → ACTIVE` pelo aceite de um **novo** convite ([máquina de estados](data/state-machines.md#5-membership)), é `rejoin` (`ACC-04`). |
| `MembershipAlreadyRevokedException` | `organization.membership_already_revoked`, conflito. |

Na camada de aplicação, a porta `MembershipRepository` tem `add` e `find(TenantId, IdentityId)`, e
desde o `ACC-02` também `lockForAdministration` e `update`.
Não existe "listar memberships da pessoa" na porta: a descoberta entre
organizações só acontece pela função de lookup (seção 5). Duplicidade vira
`MembershipAlreadyExistsException` (`organization.membership_already_exists`, conflito), traduzida
pelo adapter **apenas** a partir da violação de `memberships_pkey`; qualquer outra falha propaga.

## 3. Persistência

Changelog `db/changelog/organizations/memberships.sql`, três changesets novos, nenhum alterado:

| Changeset | Conteúdo |
|---|---|
| `organizations-memberships-table` | Tabela, constraints, índice, RLS e grants da runtime |
| `organizations-membership-lookup-reads` | Leitura por coluna para `nexus_lookup` em `memberships` e `tenants` |
| `organizations-lookup-memberships-of-principal` | A função de lookup e a receita de propriedade do ADR-013 |

| Invariante | Onde é garantida |
|---|---|
| Uma membership por (organização, pessoa) | `memberships_pkey (tenant_id, identity_id)`; nunca por leitura prévia |
| A organização existe | `memberships_tenant_fkey → tenants(id)`; como `tenants` não tem `tenant_id`, a chave pareia o tenant com ele mesmo e não aponta para outra organização |
| A pessoa existe | `memberships_identity_fkey → identities(id)` (tabela global) |
| Papel e estado válidos | `memberships_role_valid`, `memberships_status_valid` |
| Revogada tem data de fim; ativa não | `memberships_revocation_consistent`, `memberships_revoked_after_created` |
| Datas não são forjadas | `created_at` com `default now()` e fora do `INSERT` concedido |
| Nova membership nasce ativa | `status` fora do `INSERT` concedido; vale o default `ACTIVE` |

Índices: a chave primária começa por `tenant_id` e atende "os membros desta organização" e "esta
pessoa aqui". `memberships_identity_id_idx (identity_id)` atende "as organizações desta pessoa",
que é a pergunta do lookup, e a verificação da chave estrangeira para `identities`.

## 4. Isolamento e privilégios

| Role | Pode | Não pode |
|---|---|---|
| `nexus_app` | `SELECT` das linhas da organização ligada à transação; `INSERT (tenant_id, identity_id, role)` na própria organização; `UPDATE (role, status)` nas linhas da própria organização (`ACC-02`) | `DELETE`, `TRUNCATE`; `UPDATE` de `tenant_id`, `identity_id`, `created_at` ou `revoked_at`; inserir `status` ou `created_at`; ver, criar ou alterar linha de outra organização; ler qualquer linha sem contexto |
| `nexus_lookup` | `SELECT (tenant_id, identity_id, role, status)` em `memberships` e `(id, status)` em `tenants`, mais `(name, slug)` desde o `ORG-03`, por policies só de leitura | Qualquer outra coluna (versão, datas), escrita, login |
| `PUBLIC` | Nada | Tudo |

A policy `memberships_tenant_isolation` é a forma canônica do `ISO-02`, verificada no build pelo
`TenantIsolationCatalog`. As duas policies de `nexus_lookup` usam `using (true)` porque a restrição
de linhas está no `WHERE` da função, que é o único código executado com essa role; a declaração
nominal `ApprovedLookupAccess.APPLICATION` lista exatamente essas colunas, e qualquer coluna, função
ou privilégio a mais reprova o build.

Revogar e trocar papel usam `UPDATE (role, status)`, concedido pela administração de membros
(`ACC-02`, changeset `organizations/membership-administration.sql`). `revoked_at` não é gravável
pela runtime: a trigger `memberships_stamp_revocation` o carimba pela transição de status
(`ACTIVE` → `REVOKED`: agora; volta a `ACTIVE`: limpo; demais casos: mantido). O mesmo privilégio é
o que permite o lock das linhas (`FOR UPDATE`) que protege o último OWNER.

## 5. Lookup de memberships antes do contexto (`ISO-03`)

```
lookup.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, tenant_status text)
```

| Caso | Resultado |
|---|---|
| Pessoa com memberships ativas em A e B | Duas linhas, ordenadas por `tenant_id` |
| Membership revogada | Não aparece |
| Pessoa sem membership ou desconhecida | Nenhuma linha |
| Organização suspensa | Aparece com `tenant_status = SUSPENDED`; quem decide a resposta é o resolvedor (`GOV-15`) |
| Argumento nulo | Nenhuma linha (`STRICT`) |

`SECURITY DEFINER`, `STABLE`, `STRICT`, `search_path` fixo, dona `nexus_lookup`, executável só por
`nexus_app`, como determina o [ADR-013](../adr/ADR-013-lookup-function-ownership.md).

**Fronteira de confiança.** A função garante que um principal nunca conhece os vínculos de outro;
ela não sabe se o (issuer, subject) recebido veio de um token válido. Essa prova cabe ao chamador:
o resolvedor de tenant (`ISO-06`) é o único chamador e passa apenas o emissor e o sujeito do token
validado no login, guardados na sessão do servidor ([resolução do
tenant](TENANT_ACCESS_RESOLUTION.md)).

## 6. Evidências

| Evidência | Onde |
|---|---|
| 11 testes de domínio: criação, restauração, revogação terminal, igualdade pela chave | `MembershipTest` |
| 11 testes de persistência com PostgreSQL real: ida e volta, três papéis independentes da mesma pessoa, duplicidade, revogada bloqueia nova concessão (a volta é pelo convite), identidade inexistente, guarda de contexto, rollback, 4 concessões concorrentes iguais → 1 linha, 4 distintas → 4 | `MembershipRepositoryIntegrationTest` |
| 9 testes de RLS como `nexus_app`: só a própria organização, controle positivo, sem contexto, contexto malformado, `WITH CHECK`, operações negadas, chave estrangeira, sessão reutilizada A → B → A, leituras concorrentes | `MembershipRowLevelSecurityIntegrationTest` |
| 9 testes do lookup: linhas exatas para ativas, revogadas, ausentes, organização suspensa e várias memberships; só três colunas; a runtime não lê as tabelas; a declaração é exigida pelos verificadores | `MembershipLookupIntegrationTest` |
| Mutações: 7 de 8 mortas (policy permissiva, `UPDATE` concedido, revogadas devolvidas, suspensas filtradas, lookup lendo `name`, sem guarda, sem `FORCE`). A sobrevivente, "toda chave duplicada vira já-existe", é equivalente hoje porque `memberships_pkey` é a única constraint única | Registro no checklist |
| Recuperação: o laboratório do `VAL-03` cria memberships, restaura e verifica isolamento e lookup no banco restaurado | [runbook de recuperação](../operations/runbooks/database-recovery.md) |

## 7. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Identificador próprio (UUID) na membership | O blueprint define a chave pelo par; um UUID exigiria outra constraint única para impedir dois vínculos e convidaria referências que ignoram o tenant |
| Papel global na identidade | Contradiz o requisito central: o papel vale em uma organização |
| Lookup por view ou leitura direta pela runtime | Daria à runtime todas as memberships de todos os clientes; rejeitado no ADR-013 |
| Filtrar organizações suspensas na função | Esconderia a diferença entre "suspensa" e "sem acesso", que o resolvedor precisa responder de forma distinta (`GOV-15`) |
| `UPDATE` para a runtime já no `ORG-06` | Privilégio sem uso concreto naquele momento; concedido no `ACC-02`, só em `role` e `status`, junto com os casos de uso que o usam |

## 8. Trade-offs e riscos residuais

- Reconvidar uma pessoa revogada reativa a mesma linha (desenho aprovado, D-04 da
  rastreabilidade), pelo aceite de um novo convite (`ACC-04`, [convites](INVITATIONS.md)). Uma
  concessão (`add`) para um par que já existe continua recusada como duplicidade.
- A proibição de remover ou rebaixar o último OWNER não é uma constraint: é a regra
  `OwnerContinuity`, aplicada sob o lock ordenado das linhas de OWNER
  ([administração de membros](MEMBER_ADMINISTRATION.md), seção 4). Uma constraint ou trigger que
  contasse OWNERs não veria, em `READ COMMITTED`, a alteração concorrente ainda não confirmada.
- O lookup devolve organizações suspensas; um resolvedor que esqueça o estado concederia contexto
  a uma organização suspensa. O `ISO-06` tem esse teste em três níveis (unitário, banco e HTTP), e a
  mutação que ignora o estado é reprovada.

## 9. O que quebra se alguém mudar

| Mudança | Consequência | O que detecta |
|---|---|---|
| Remover `FORCE` ou tornar a policy permissiva | Vazamento entre organizações | `TenantIsolationCatalog` e testes de RLS |
| Conceder `DELETE`, ou `UPDATE` além de `role` e `status`, à runtime | Membership apagada, movida ou com fim forjado | `MembershipRowLevelSecurityIntegrationTest` (operações negadas e carimbo de `revoked_at`) |
| Devolver mais colunas no lookup | Exposição de dados antes do contexto | `RestrictedLookupCatalog` e teste de colunas |
| Trocar a chave primária por um UUID | Dois vínculos para a mesma pessoa | Testes de duplicidade e de concorrência |
| Traduzir qualquer violação de unicidade como duplicidade | Erro mascarado se outra constraint única surgir | Revisão (mutante hoje equivalente, seção 6) |
