# Identidade global

> **Summary (EN):** `IAM-04`, delivered. One person is one identity, keyed by the
> OpenID Connect pair (issuer, subject), never by e-mail; memberships, roles and tenants are
> separate concepts with tables of their own. Delivered: the `identities` table (UUID v4, unique
> `(issuer, subject)`; the optional display name came later, section 11.2), the register-only access of the
> runtime role (INSERT, no SELECT), resolution through the first production restricted lookup
> (`lookup.identity_of_principal`), a global-table check that makes the table's access model a
> build rule, and `RegisterIdentityUseCase`: idempotent, exactly one first access under
> concurrency, rejecting untrusted issuers. With the BFF (`IAM-02`): the identity is registered in
> the login callback, before the session exists, and `GET /app/api/v1/session` returns it.

Visão: [uma pessoa, várias empresas](diagrams/rendered/37-global-identity.light.svg)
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
| **Endpoint de sessão atual** (`GET /app/api/v1/session`) | **Implementado (`IAM-02`)** | Devolve `identityId`, `displayName` (desde o `WEB-04`: o nome gravado naquele login, seção 11.2; `null` quando o provedor não informou), `firstAccess` e o endereço de logout do provedor; nenhum token, claim bruta, e-mail ou subject |
| Proteção da tabela global (grants, policies, verificação) | **Implementado para `identities`** | Fatia mínima do `ISO-04`; `plans` e `provisioning_requests` vieram depois, com a mesma verificação ([classificação](GLOBAL_TABLES.md)) |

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

O `GOV-27` acrescentou `display_name`, opcional: o nome de exibição informado pelo provedor
(seção 11.2).

| Decisão | Motivo |
|---|---|
| Chave externa é o par (`issuer`, `subject`) | O `sub` só é único dentro do emissor e é a única claim que o provedor promete nunca reatribuir |
| E-mail **não** identifica | Muda, é reaproveitado e pode ser reivindicado em outro provedor. Contas de emissores diferentes com o mesmo e-mail nunca são unidas automaticamente |
| Sem normalização (trim, caixa, barra final) | OpenID Connect compara como texto exato; qualquer normalização poderia juntar duas pessoas em uma identidade |
| Valores impossíveis são recusados, não corrigidos | Sujeito vazio, com espaço ou controle, maior que 255 caracteres; emissor que não é URL http(s) |
| Sem e-mail | O blueprint exige só UUID v4 e a unicidade do par. Dado pessoal sem finalidade não é coletado; o nome entrou quando uma funcionalidade precisou dele (`GOV-27`, seção 11.2) |
| Nada de token, senha, segredo ou payload de JWT | O Nexus não autentica (ADR-004); o token só é lido para extrair o par |

As mesmas regras valem em dois lugares: no value object `ExternalIdentity` e nas constraints da
tabela, para quem escrever sem passar pelo domínio.

## 4. Acesso de cada role

| Role | Pode | Não pode |
|---|---|---|
| `nexus_app` (runtime) | `INSERT (id, issuer, subject)`, policy `FOR INSERT WITH CHECK (true)` | `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE`; definir `created_at`. Não lista nem procura identidades |
| `nexus_lookup` | `SELECT (id, issuer, subject, display_name)`, policy `FOR SELECT USING (true)`; dona de `lookup.identity_of_principal` e de `lookup.display_names` | Escrever; ler outra coluna |
| `nexus_profile_writer` | Dona, sem login, de `identity_profile.record_display_name`: localizar a linha pelo par e alterar só `display_name` ([ADR-015](../adr/ADR-015-display-name-writer.md)) | Alterar qualquer outra coluna; inserir ou apagar |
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
| `ACC-02` (implementado) | Lista os membros pela tabela `memberships`; os nomes vêm de `lookup.display_names`, restrita aos membros ativos da organização da transação |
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
| Modelo de acesso declarado e exigido | `GlobalTableCatalogIntegrationTest` (uma fixture por regra) |
| Função de lookup real conforme o modelo do ADR-013 | `RestrictedLookupCatalogIntegrationTest` com `ApprovedLookupAccess.APPLICATION` |

Mutações executadas e revertidas, cada uma detectada: `SELECT` para a runtime; sem a unicidade
do par; `INSERT` sem `ON CONFLICT`; emissor não conferido; sujeito com `trim`.

## 9. Trade-offs

- **Dois comandos por registro** (insert e lookup), um por login. Custo sob carga não medido.
- **`WITH CHECK (true)`:** com uma injeção de SQL, a runtime poderia inserir identidades
  arbitrárias. Não revela dados (não há leitura), e a defesa primária continua sendo SQL
  parametrizado.
- **Sem e-mail na identidade:** o `IAM-02` não pedia nem gravava e-mail ou nome (escopo só `openid`).
  Os dois entraram com finalidade aprovada: o nome é gravado (`GOV-27`, seção 11.2); o e-mail
  verificado fica só na sessão, para o aceite de convites (`ACC-04`, [convites](INVITATIONS.md)).

## 10. O que quebra se alguém mudar

| Mudança | Consequência | O que pega |
|---|---|---|
| Dar `SELECT` em `identities` à runtime | Enumeração de todas as pessoas de todos os clientes | `GlobalTableCatalog`; `GlobalIdentityTableIntegrationTest` |
| Remover `UNIQUE (issuer, subject)` | Duas identidades para a mesma pessoa; memberships divididas | Testes de duplicidade e de concorrência |
| Verificar antes de inserir, sem `ON CONFLICT` | Erro de unicidade ou duplicata sob concorrência | Testes de concorrência |
| Normalizar emissor ou sujeito | Duas pessoas viram uma | `ExternalIdentityTest` |
| Identificar por e-mail | Tomada de conta entre provedores | Revisão; modelo e testes não têm e-mail |
| Registrar emissor vindo da requisição | Identidade criada sem autenticação | Emissor conferido no caso de uso; o chamador lê só o ID token validado (`IdentityRegisteringOidcUserServiceTest`) |

## 11. Nome de exibição (`GOV-27`): proposta original

**Problema.** A visão de colaboração (`ACC-02`) e a futura atribuição de tarefas mostram pessoas só
por identificador. Um gestor não deveria reconhecer colegas por UUID. Nada aqui foi implementado.
(Registro da proposta e dos fatos daquela data; o que foi implementado está na seção 11.2.)

**Fatos atuais, verificados no repositório.** O login do BFF pede só o escopo `openid`
(`BrowserLoginConfiguration`); o cliente `nexus-bff` do realm tem como escopo padrão só `basic`, que
não entrega nome; `identities` guarda `id`, `issuer`, `subject` e `created_at`, e a runtime não pode
lê-la (só pelas funções de lookup). Os usuários sintéticos do realm têm nome, sobrenome e e-mail
cadastrados.

**Requisitos que qualquer opção respeita.** A identidade continua sendo emissor + sujeito; o nome
nunca autentica nem identifica; o `IdentityId` não muda; emissor e sujeito nunca vão ao navegador;
e-mail não é pedido; nome não entra em auditoria nem em log.

| Opção | Como | Custos e riscos |
|---|---|---|
| **A. Nome do perfil OIDC** (recomendada) | Pedir também o escopo `profile`; gravar só a claim `name` em `identities.display_name` (opcional, normalizado como o nome de organização, até 150 caracteres), atualizada a cada login; ler os nomes por uma função restrita nova (receita do ADR-013) que devolve `(identity_id, display_name)` apenas dos membros ativos da organização da transação | Um dado pessoal novo, com finalidade declarada; o escopo `profile` também traz `given_name`, `family_name` e `preferred_username`, que não são gravados. Nome alterado no Keycloak só aparece no próximo login |
| B. Apelido escolhido no produto | A pessoa define o próprio nome de exibição numa tela do Nexus | Nada novo do provedor; exige tela, validação e moderação; nome vazio até a pessoa preencher |
| C. Nome por organização | Cada organização define como chama o membro | Duplica o dado por organização; pede administração e escrita entre tenants no login |
| D. Consultar o Keycloak em tempo de execução | Admin API a cada listagem | Credencial administrativa na aplicação, latência, acoplamento ao provedor; descartada |
| E. Manter só o identificador | Nada muda | A colaboração continua pouco usável |

**Detalhes da opção A.**

- **Nome ausente** (claim vazia ou ausente): `display_name` nulo; a interface mostra um rótulo neutro
  com um sufixo curto do identificador. Nunca o e-mail.
- **Nomes iguais:** o nome não é chave. A interface diferencia por papel e por um sufixo curto do
  identificador; toda ação (atribuir, remover) usa o `identityId`.
- **Troca de nome:** sobrescrita no próximo login, sem histórico (não há finalidade para guardá-lo).
- **Privacidade:** o nome só aparece para membros ativos da mesma organização, pela visão de
  colaboração e pela administrativa; não vai para tokens no navegador, auditoria ou logs. Entra no
  inventário de dados pessoais e no backup como qualquer coluna de `identities`.
- **Integrações (M2M):** sem efeito; service principals não têm nome e nenhuma rota de membros é
  exposta em `/api/v1` antes do `IAM-05`.
- **Convites (`ACC-03`, `ACC-04`):** o convidado só tem nome depois do primeiro login; até o aceite,
  o convite é identificado pelo destinatário que o convite já registra, não por nome.
- **Atribuição de tarefas:** o seletor procura por nome e grava o `identityId`.

**O que a opção A exigiria (não feito):** escopo `profile` no cliente `nexus-bff` e no login;
changeset com a coluna e a função restrita; declaração em `ApprovedLookupAccess`; atualização no
registro da identidade; campo `displayName` opcional nas duas visões de membros; testes de ausência,
duplicidade, troca e isolamento entre organizações. Estimativa: uma microtarefa do tamanho do
`IAM-04`.

### 11.1 Revisão de 2026-12-23: o objetivo está aprovado, o mecanismo de escrita não

O responsável aprovou o objetivo (nome de exibição vindo do provedor, persistido localmente, só o
estritamente necessário, atualizado no login, sem chamada ao provedor por colaborador listado, sem
API administrativa). Ao conferir a proposta contra o código, dois pontos impedem implementá-la sem
uma decisão nova:

1. **A runtime não consegue atualizar a identidade.** Ela só tem `INSERT (id, issuer, subject)`
   (seção 4). Atualizar `display_name` com `WHERE issuer = ... AND subject = ...` exige que a role
   leia essas colunas, e uma policy de leitura sem contexto deixaria enumerar todas as pessoas de
   todos os clientes, exatamente o que o `IAM-04` proíbe. `INSERT ... ON CONFLICT DO UPDATE` tem a
   mesma exigência. Provado em 2026-12-23 num PostgreSQL 17 descartável: uma role com `INSERT` e
   `UPDATE (name)`, sem `SELECT`, recebe `permission denied` tanto no `UPDATE ... WHERE k = ...`
   quanto no `INSERT ... ON CONFLICT (k) DO UPDATE`.
2. **O realm não tem o escopo `profile`.** O arquivo do realm declara seus escopos explicitamente
   (`basic` e os de integração); o escopo `profile` padrão do Keycloak, que traria também nome de
   usuário, sobrenome, data de nascimento, foto e outros, não existe ali.

**Claim mínima (sem decisão nova).** Em vez do `profile`, um escopo dedicado do realm com um único
mapper de nome completo, emitindo só a claim `name` no token de identidade. Nenhum outro atributo
chega ao aplicativo.

**Escrita (decisão necessária):**

| Opção | Como | Avaliação |
|---|---|---|
| **W1. Função restrita de escrita** (recomendada) | Função `SECURITY DEFINER`, `VOLATILE`, `STRICT`, `search_path` fixo, num schema próprio (não o `lookup`, que é só de leitura), de uma role `NOLOGIN` nova cujo único privilégio é ler `(issuer, subject)` e alterar `display_name`; `EXECUTE` só para a runtime; altera só se o valor for diferente | Mesma receita do ADR-013, aplicada a uma escrita estreita; exige ADR novo (ou emenda) e entrada nos verificadores de catálogo |
| W2. Contexto de identidade na transação | Novo `set_config('app.identity_id', ...)` pelo executor de transações; policy de leitura e escrita restrita àquela identidade | Segundo mecanismo de contexto paralelo ao de tenant; muda o executor e as regras de arquitetura |
| W3. Tabela só de inserção com o histórico de nomes | A runtime insere, a leitura pega o mais recente | Guarda nomes antigos sem finalidade, contra "só o estritamente necessário" |
| W4. Gravar só no primeiro registro | O nome entra no `INSERT` e nunca muda | Identidades já existentes ficam sem nome; troca de nome nunca aparece |

**Leitura (sem decisão nova):** função de lookup pela receita do ADR-013 que devolve
`(identity_id, display_name)` apenas das memberships ativas da organização da transação.

**Regras de valor (iguais em qualquer opção):** NFC; remover caracteres de controle e de direção de
texto; colapsar espaços; aparar; vazio vira ausente; acima de 150 caracteres é recusado (fica
ausente) em vez de truncado. Logins simultâneos da mesma pessoa escrevem o mesmo valor (vence o
último). Identidades antigas ficam sem nome até o próximo login; a interface mostra um rótulo neutro
com um sufixo curto do identificador, nunca o e-mail. O frontend escapa o nome como texto.

### 11.2 Decisão e implementação (2026-12-23)

Aprovada a alternativa **W1** com o [ADR-015](../adr/ADR-015-display-name-writer.md). Implementado:

- Escopo `nexus-display-name` no realm, com um único mapper de nome completo, só no ID token; o BFF
  pede `openid` e esse escopo.
- Coluna `identities.display_name`, opcional, com `CHECK` igual às regras do valor `DisplayName`.
- Escrita por `identity_profile.record_display_name`, de `nexus_profile_writer`, chamada pelo caso
  de uso de registro em todo login, depois do registro; nome ausente ou inválido limpa o valor.
- Leitura por `lookup.display_names`, numa chamada por página das listas de membros.
- Desde o `WEB-04`, a sessão (`GET /app/api/v1/session`) publica o nome da própria pessoa, para o
  cabeçalho da interface. É o valor que o caso de uso gravou naquele login, já limpo, e não a claim
  recebida: a pessoa vê de si o mesmo texto que os colegas veem. O nome fica com a sessão até o
  fim dela; uma mudança no provedor aparece no login seguinte. Nenhuma consulta nova ao banco: o
  valor volta do próprio registro (`RegisteredIdentity.displayName`).
- A runtime continua sem ler nem alterar `identities` diretamente (provado em
  `DisplayNameStoreIntegrationTest` e no catálogo de tabelas globais).

Provas: `DisplayNameTest` (limpeza, Unicode, limites), `DefaultRegisterIdentityUseCaseTest`,
`DisplayNameStoreIntegrationTest` (catálogo da role, do schema e da função; escrita; leitura isolada
por organização; concorrência), `DisplayNameHttpIntegrationTest`, `KeycloakRealmConfigurationTest`
(escopo emite só `name`), laboratório de membros contra o Keycloak real. Mutações: leitura sem
filtro de organização, escrita sem o sujeito e ausência não gravada, todas reprovadas.
