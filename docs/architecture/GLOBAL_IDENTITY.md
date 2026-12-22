# Identidade global

> **Summary (EN):** `IAM-04`, delivered. One person is one identity, keyed by the
> OpenID Connect pair (issuer, subject), never by e-mail; memberships, roles and tenants are
> separate concepts that arrive later. Delivered: the `identities` table (UUID v4, unique
> `(issuer, subject)`, only the columns the blueprint requires), the register-only access of the
> runtime role (INSERT, no SELECT), resolution through the first production restricted lookup
> (`lookup.identity_of_principal`), a global-table check that makes the table's access model a
> build rule, and `RegisterIdentityUseCase`: idempotent, exactly one first access under
> concurrency, rejecting untrusted issuers. With the BFF (`IAM-02`): the identity is registered in
> the login callback, before the session exists, and `GET /app/api/v1/session` returns it.

Visão: [uma pessoa, duas empresas](diagrams/rendered/37-global-identity.light.svg)
([escuro](diagrams/rendered/37-global-identity.dark.svg)). Relacionados:
[lookup restrito](RESTRICTED_MEMBERSHIP_LOOKUP.md), [isolamento por RLS](TENANT_ROW_LEVEL_SECURITY.md),
[ADR-004](../adr/ADR-004-oidc-bff-and-resource-server.md),
[ADR-013](../adr/ADR-013-lookup-function-ownership.md).

## 1. Escopo do `IAM-04`

Definição no checklist: **"Registro de identidade (`iss` + `sub`)"**, com critérios "identidade
criada no primeiro acesso" e "endpoint de sessão atual", dependendo de `IAM-02` e `ISO-02`.

| Critério ou parte | Situação | Por quê |
|---|---|---|
| Tabela `identities` com UUID v4 e `UNIQUE (issuer, subject)` | **Implementado** | Changeset `identity-global-identities-table` |
| Registro idempotente, uma identidade por par, um único primeiro acesso sob concorrência | **Implementado** | `RegisterIdentityUseCase` e `JdbcIdentityRegistry` |
| Recusa de emissor não configurado | **Implementado** | `TrustedIdentityIssuers`, ligado ao mesmo `NEXUS_OIDC_ISSUER_URI` da validação do token |
| Identidade criada **no primeiro acesso** | **Implementado (`IAM-02`)** | O callback do login OIDC chama o caso de uso com `iss` e `sub` do ID token validado, **antes** de a sessão ser autenticada ([sequência de autenticação](sequence/authentication.md)). Falha no registro: nenhuma sessão. Provado em `BrowserLoginIntegrationTest` (primeiro acesso, acessos seguintes, dois logins simultâneos, recusas sem registro) e contra o Keycloak real no smoke test |
| **Endpoint de sessão atual** (`GET /app/api/v1/session`) | **Implementado (`IAM-02`)** | Devolve `identityId`, `firstAccess` e o endereço de logout do provedor; nenhum token, claim ou subject |
| Proteção da tabela global (grants, policies, verificação) | **Implementado para `identities`** | Fatia mínima do `ISO-04`; `plans` e `provisioning_requests` continuam no `ISO-04` ([classificação](GLOBAL_TABLES.md)) |

A API `/api/v1` (Resource Server) não registra identidades: ela atende integrações por Client
Credentials, cujo `sub` é um service principal (`IAM-05`), não uma pessoa.

## 2. O problema

Uma consultora atende uma agência digital e uma consultoria. Sem identidade global, ela teria
duas contas, duas senhas e dois perfis, e cada empresa veria só a "sua" pessoa. Com identidade
global:

| Conceito | O que é | Onde vive | Estado |
|---|---|---|---|
| Autenticação | O provedor (Keycloak) prova quem é a pessoa e emite o token | Keycloak; validação no Spring Security | Implementado |
| **Identidade** | Quem a pessoa é para o Nexus: o par (`issuer`, `subject`) e um `IdentityId` interno | `identities` (`organizations`) | **Implementado** |
| Membership | A relação dessa identidade com **uma** organização, com status | `memberships` | Implementado (`ORG-06`, [memberships](MEMBERSHIPS.md)) |
| Papel | O nome do papel **naquela** organização; o que ele permite é a matriz de permissões | `memberships.role` e matriz de permissões (`ACC-01`, [autorização por papel](AUTHORIZATION.md)) | Implementado |
| Tenant | A organização em que os dados de negócio são usados | `tenants`, contexto por transação | Contexto implementado; tabela `tenants` implementada no `ORG-01` ([organização](ORGANIZATION.md)) |

**Ser registrado não concede nada.** Uma identidade sem membership não vê organização alguma,
não escolhe tenant, não lê dado de outra empresa e não é administradora de nada. Quem concede é
a membership, verificada a cada requisição (`ISO-06`).

## 3. O modelo

```sql
create table public.identities (
  id         uuid        not null primary key,     -- UUID v4, gerado pela aplicação
  issuer     text        not null,                 -- iss, exatamente como no token
  subject    text        not null,                 -- sub, exatamente como no token
  created_at timestamptz not null default now(),
  unique (issuer, subject)
);
```

| Decisão | Motivo |
|---|---|
| Chave externa é o par (`issuer`, `subject`) | O `sub` só é único dentro do emissor e é a única claim que o provedor promete nunca reatribuir |
| E-mail **não** identifica | Muda, é reaproveitado e pode ser reivindicado em outro provedor. Contas de emissores diferentes com o mesmo e-mail nunca são unidas automaticamente |
| Sem normalização (trim, caixa, barra final) | OpenID Connect compara como texto exato; qualquer normalização poderia juntar duas pessoas em uma identidade |
| Valores impossíveis são recusados, não corrigidos | Sujeito vazio, com espaço ou controle, maior que 255 caracteres; emissor que não é URL http(s) |
| Sem e-mail e nome | O blueprint exige só UUID v4 e a unicidade do par. Dado pessoal sem finalidade não é coletado; entra com a funcionalidade que o usar (sessão do `IAM-02`) |
| Nada de token, senha, segredo ou payload de JWT | O Nexus não autentica (ADR-004); o token só é lido para extrair o par |

As mesmas regras valem em dois lugares: no value object `ExternalIdentity` e nas constraints da
tabela, para quem escrever sem passar pelo domínio.

## 4. Acesso de cada role

| Role | Pode | Não pode |
|---|---|---|
| `nexus_app` (runtime) | `INSERT (id, issuer, subject)`, policy `FOR INSERT WITH CHECK (true)` | `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE`; definir `created_at`. Não lista nem procura identidades |
| `nexus_lookup` | `SELECT (id, issuer, subject)`, policy `FOR SELECT USING (true)`; dona de `lookup.identity_of_principal` | Escrever; ler outra coluna |
| `nexus_migrator` | Dona da tabela | Ler linhas sem policy (`FORCE`) |

A runtime descobre o identificador de **um** principal pela função
`lookup.identity_of_principal(issuer, subject) returns uuid`, a primeira função real do schema
`lookup` (ADR-013, receita A2). Igualdade exata, `STRICT`, um único valor de saída: ela responde se
um par conhecido está registrado e nada mais. Dar `SELECT` à runtime permitiria enumerar todos os
pares e, com o lookup de memberships, todos os vínculos de todos os clientes.

O `WITH CHECK (true)` existe porque o banco não sabe quem está chamando. O emissor é conferido pelo
caso de uso contra os emissores configurados, e o formato pelas constraints.

**Como o build exige isso.** `identities` é a primeira tabela global. A verificação do `ISO-02`
só pode perguntar se uma tabela sem `tenant_id` foi declarada global; declarada, ela escaparia de
toda regra. Por isso cada tabela global tem uma `GlobalTableDeclaration` (finalidade, grants e
policies exatos da runtime), e `GlobalTableCatalog` reprova, nos dois sentidos, qualquer diferença:
privilégio ou policy não declarados, declaração sem o privilégio correspondente, RLS desligado ou
sem `FORCE`, outra dona, tabela declarada que não existe. As leituras do `nexus_lookup` continuam
na declaração própria (`ApprovedLookupAccess`). Não há liberação por nome de schema ou prefixo.

## 5. Concorrência: uma identidade, um primeiro acesso

Duas abas, um login repetido ou duas instâncias podem registrar a mesma pessoa ao mesmo tempo.
`JdbcIdentityRegistry` executa dois comandos:

1. `insert ... on conflict do nothing`, com um UUID v4 novo;
2. `select lookup.identity_of_principal(issuer, subject)`.

| Situação | O que acontece |
|---|---|
| Pessoa nova | O `INSERT` cria a linha e informa 1; o lookup devolve o identificador criado (visível à própria transação antes do commit). `firstAccess = true` |
| Pessoa já registrada | O `INSERT` não faz nada; o lookup devolve o identificador existente. `firstAccess = false` |
| Outra sessão inserindo a mesma pessoa, sem commit | O `INSERT` **espera** no índice único. Se a outra confirma, não faz nada e o lookup devolve o identificador vencedor; se a outra desfaz, cria a própria linha |
| Dentro de uma transação maior que falha | O registro é desfeito junto; o próximo acesso volta a ser o primeiro |

Quem decide é a constraint `UNIQUE (issuer, subject)`, nunca uma verificação antes do insert. As
duas chamadas poderiam passar juntas pela verificação.

| Alternativa | Por que não |
|---|---|
| Verificar e depois inserir | Condição de corrida: duas primeiras chamadas passam pela verificação |
| `ON CONFLICT (issuer, subject) DO NOTHING` | O PostgreSQL 17 exige `SELECT` nas colunas-árbitro (`42501`, observado); a runtime não tem leitura, por desenho |
| `ON CONFLICT ... DO UPDATE ... RETURNING id` | Exige `UPDATE` e `SELECT` para a runtime |
| `SELECT ... FOR UPDATE` ou lock consultivo | Também exige leitura, e serializa logins sem necessidade |
| Lock distribuído ou Redis | Proibido como autoridade; o banco já resolve |
| Função `SECURITY DEFINER` que insere | Daria escrita à role de lookup, que só lê (ADR-013) |

O `INSERT` sem alvo também absorve uma colisão de chave primária entre dois UUID aleatórios. Nesse
caso o lookup não encontra a linha e o registro falha com `IllegalStateException`, em vez de
esconder a inconsistência.

## 6. Fronteira de confiança

```text
Keycloak ──token──▶ Spring Security valida assinatura, iss, aud, exp
                        │
                        ▼  issuer e subject do token validado, nada mais
               RegisterIdentityUseCase  ──▶ recusa emissor não configurado
                        │
                        ▼
               identities (INSERT)  +  lookup.identity_of_principal
```

- `issuer` e `subject` vêm **só** do token já validado. Cabeçalho, rota, query string ou corpo não
  provam nada e nunca chegam ao caso de uso. Quem cumpre isso é o chamador,
  `IdentityRegisteringOidcUserService` (`IAM-02`), que lê os dois valores do ID token depois da
  validação; nenhum tipo consegue impor a origem.
- O Nexus não cria login nem senha próprios e não guarda token (ADR-004). A busca de chaves do
  provedor (`SEC-06`) e a validação do JWT não foram alteradas.
- O `subject` identifica uma pessoa: não é registrado em log e aparece como `<redacted>` no
  `toString` de `ExternalIdentity` e de `RegisterIdentityInput`.

## 7. Como as próximas capacidades usam a identidade

| Capacidade | Uso |
|---|---|
| `IAM-02` (BFF, implementado) | Chama `RegisterIdentityUseCase` no callback do login; expõe `GET /app/api/v1/session` com `firstAccess`. A auditoria e a métrica de primeiro acesso entram com `AUD` e `OBS` |
| `ORG-02` (provisionamento) | A membership `OWNER` referencia o `IdentityId` |
| `ISO-03` / `ISO-06` | O lookup de memberships junta `identities` (mesmas colunas já declaradas) com `memberships` e `tenants`; o Resolver valida o tenant da rota |
| `ACC-02` | Listar membros do tenant corrente exigirá uma policy de leitura nova, restrita ao tenant, declarada e testada |
| `IAM-05` | Service principals têm vínculo próprio com o tenant; não passam por este registro |

## 8. Provas

PostgreSQL 17.12 real, aplicação completa, role de runtime.

| Comportamento | Teste |
|---|---|
| Valores preservados exatamente; recusa de vazio, espaço, controle, sujeito > 255, emissor sem http(s) | `ExternalIdentityTest` |
| Emissor não confiável recusado sem tocar o banco; comparação exata | `DefaultRegisterIdentityUseCaseTest`, `TrustedIdentityIssuerSettingsTest` |
| Primeiro acesso cria; os seguintes devolvem a mesma identidade | `IdentityRegistrationIntegrationTest` |
| Mesmo emissor e sujeitos diferentes; emissores diferentes e mesmo sujeito; caixa diferente | `IdentityRegistrationIntegrationTest` |
| 16 primeiros acessos simultâneos: uma linha, um identificador, um único `firstAccess` | `IdentityRegistrationIntegrationTest` |
| Espera pelo insert em andamento de outra sessão: adota o vencedor no commit, cria no rollback | `IdentityRegistrationIntegrationTest` (espera confirmada em `pg_stat_activity`) |
| Registro desfeito com a transação que o contém | `IdentityRegistrationIntegrationTest` |
| Runtime sem leitura, alteração, remoção ou `created_at` próprio; constraints; colunas mínimas | `GlobalIdentityTableIntegrationTest` |
| Modelo de acesso declarado e exigido | `GlobalTableCatalogIntegrationTest` (7 regras, uma fixture por regra) |
| Função de lookup real conforme o modelo do ADR-013 | `RestrictedLookupCatalogIntegrationTest` com `ApprovedLookupAccess.APPLICATION` |

Mutações executadas e revertidas, cada uma detectada: `SELECT` para a runtime; sem a unicidade
do par; `INSERT` sem `ON CONFLICT`; emissor não conferido; sujeito com `trim`.

## 9. Trade-offs

- **Dois comandos por registro** (insert e lookup), um por login. Custo sob carga não medido.
- **`WITH CHECK (true)`:** com uma injeção de SQL, a runtime poderia inserir identidades
  arbitrárias. Não revela dados (não há leitura), e a defesa primária continua sendo SQL
  parametrizado.
- **Sem e-mail e nome:** decidido no `IAM-02`: nem gravados nem pedidos (escopo só `openid`). Entram
  quando uma funcionalidade precisar deles, com finalidade aprovada.

## 10. O que quebra se alguém mudar

| Mudança | Consequência | O que pega |
|---|---|---|
| Dar `SELECT` em `identities` à runtime | Enumeração de todas as pessoas de todos os clientes | `GlobalTableCatalog`; `GlobalIdentityTableIntegrationTest` |
| Remover `UNIQUE (issuer, subject)` | Duas identidades para a mesma pessoa; memberships divididas | Testes de duplicidade e de concorrência |
| Verificar antes de inserir, sem `ON CONFLICT` | Erro de unicidade ou duplicata sob concorrência | Testes de concorrência |
| Normalizar emissor ou sujeito | Duas pessoas viram uma | `ExternalIdentityTest` |
| Identificar por e-mail | Tomada de conta entre provedores | Revisão; modelo e testes não têm e-mail |
| Registrar emissor vindo da requisição | Identidade criada sem autenticação | Emissor conferido no caso de uso; o chamador lê só o ID token validado (`IdentityRegisteringOidcUserServiceTest`) |
