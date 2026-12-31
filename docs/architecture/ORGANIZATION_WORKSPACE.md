# Espaço de trabalho: as organizações de uma pessoa (`ORG-03`)

> **English summary.** A signed-in person lists their organizations (`GET /app/api/v1/organizations`)
> with name, slug, status and their role in each, through a restricted lookup function that answers
> the whole list in one statement: active memberships only, suspended organizations kept with their
> status, an empty list before the person creates or joins one. One organization is read through
> the tenant resolver (`GET /app/api/v1/organizations/{tenantId}`), with the caller's role and an
> `ETag` carrying its version. The OWNER renames it (`PATCH`, CSRF, `If-Match` required): the
> version is compared and advanced in the same `UPDATE`, so two concurrent changes never overwrite
> each other (`412`), the caller's membership is re-validated under the member administration lock,
> and the change and its audit event commit together. There is no "switch organization" operation:
> the organization of every request is the one in its route, authorized again each time, so two
> browser tabs on two organizations are independent. Proven on PostgreSQL (forced interleavings),
> over real HTTP, with measured query plans and 11 of 11 controlled mutations killed.

**Estado:** implementado, testado, integrado na `main` (PR 50, `ba64eb1`, CI e CodeQL verdes) e
**aceito em 2026-12-23**. Desde o `API-04` (2026-12-24), o `ETag` nomeia a versão e o papel de quem lê
(`"3.owner"`), o `If-Match` é avaliado depois da permissão e da associação, uma lista é avaliada como a
RFC 9110 define, ausência ou `*` responde `428` e sintaxe inválida responde `400
request.invalid_precondition` ([precondições](../api/CONDITIONAL_REQUESTS.md)).

<p align="center">
  <a href="diagrams/rendered/37-global-identity.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/37-global-identity.dark.svg">
      <img src="diagrams/rendered/37-global-identity.light.svg" width="720" alt="Uma pessoa sintética, várias organizações: OWNER da Empresa A, MANAGER da B, MEMBER da C, removida da D, membro da E suspensa. A listagem usa a função de lookup restrita numa única consulta e devolve A, B, C e E; D não aparece. Cada requisição nomeia a organização na rota e o resolvedor de tenant a autoriza de novo: A, B e C entregam o papel, D responde 404, E responde 403.">
    </picture>
  </a>
</p>

Fonte e variantes: [índice dos diagramas](diagrams/README.md), visão 37.

## 1. O que o `ORG-03` exige

| Origem | Requisito |
|---|---|
| FR-ORG-04, UC-ORG-02 | Listar as organizações da identidade autenticada, com nome, slug, status e papel; só memberships ativas; organização suspensa continua na lista com o status (`GOV-15`); sem organização, lista vazia (leva ao onboarding) |
| FR-ORG-06, UC-ORG-03 | Só o OWNER altera configurações; a única configuração é o nome de exibição; slug e identificador são imutáveis; plano nunca muda por aqui |
| Checklist `ORG-03` | Listar, ler e alterar configurações permitidas; depende de `ACC-02` e `ISO-06` |

## 2. Contrato HTTP

Superfície do navegador (sessão do BFF; escrita com CSRF). Nada na API de integração (`/api/v1`),
que só lê projetos e tarefas ([API de integração](INTEGRATION_API.md)).

| Rota | Quem | Sucesso |
|---|---|---|
| `GET /app/api/v1/organizations` | Qualquer pessoa autenticada; a pessoa vem só da sessão | `200 {items: [{id, name, slug, status, role}]}`, em ordem de slug; vazio para quem não tem organização |
| `GET /app/api/v1/organizations/{tenantId}` | Membro ativo (`ORGANIZATION_READ`, os cinco papéis) | `200 {id, name, slug, status, role}` + `ETag: "<versão>.<papel>"` (o corpo mostra o papel, então a tag o nomeia) |
| `PATCH /app/api/v1/organizations/{tenantId}` com `{"name": "..."}` e `If-Match` | OWNER (`ORGANIZATION_UPDATE_SETTINGS`) | `200` com o corpo atualizado e o novo `ETag` |

| Erro | Quando | `code` |
|---|---|---|
| `400` | Identificador de organização malformado | `tenant.invalid_identifier` |
| `428` | `If-Match` ausente ou `*` | `request.precondition_required` |
| `400` | `If-Match` que não é `*` nem lista de tags de entidade, ou lista com mais de 16 elementos | `request.invalid_precondition` |
| `400` | Nome inválido; corpo sem `name` | `organization.invalid_name`, `request.validation_failed` |
| `401` / `403` | Sem sessão; sem token CSRF | `auth.authentication_required`, `auth.csrf_rejected` |
| `403` | Papel sem a ação; organização suspensa | `authorization.permission_denied`, `tenant.suspended` |
| `404` | Sem membership ativa (inexistente, de terceiros ou revogada) | `tenant.not_found` |
| `409` | O papel do próprio chamador mudou durante a requisição | `organization.membership_changed_concurrently` |
| `412` | Nenhuma tag do `If-Match` corresponde à atual (versão antiga, tag fraca, de outro papel, sem papel ou que não é versão) | `organization.version_mismatch` |
| `503` | Banco indisponível, ou a revalidação esperou demais por outra alteração | `platform.dependency_unavailable` |
| `500` | O banco não confirmou se o nome foi gravado; repetir com o mesmo `If-Match` é seguro | `platform.outcome_unknown` |

**`If-Match` ausente: `428` desde o `API-04`.** Até 2026-12-24 a ausência respondia `400
request.invalid_parameter`, contrato temporário registrado aqui. A decisão do responsável adotou
`428 Precondition Required` (RFC 6585) com o código `request.precondition_required`, também para
`If-Match: *`, que não nomeia versão. Em todos os casos nada é gravado sem a versão.

## 3. A listagem

`lookup.organizations_of_principal(issuer, subject)` é uma função nova, criada pela receita do
ADR-013 (dona `nexus_lookup`, `SECURITY DEFINER`, `STABLE`, `STRICT`, `search_path` fixo, `EXECUTE`
só para `nexus_app`). Ela junta identidade, memberships e organizações dentro do banco e devolve a
lista inteira numa instrução: nenhuma consulta por organização (sem N+1), um único snapshot.

- **Por que uma função nova** em vez de alargar `lookup.memberships_of_principal`: aquela alimenta
  toda resolução de tenant e não precisa de nome nem slug; mudar o resultado dela também quebraria a
  declaração fixada.
- **O que a role de lookup ganhou:** leitura de `name` e `slug` em `tenants`, e nada mais. A
  declaração `ApprovedLookupAccess` lista a função e as colunas; qualquer coluna ou função a mais
  reprova o build.
- **Quem é a pessoa:** emissor e sujeito validados no login, lidos da sessão. Nenhum parâmetro da
  requisição nomeia outra pessoa, e o identificador interno carregado na sessão não é usado como
  chave da consulta (mutação O11 reprovada).
- **Sem paginação, de propósito.** O contrato não pede, e a lista é limitada pelas memberships da
  própria pessoa. A ordem por slug é total (o slug é único) e não depende de collation.
  **Limites conhecidos:** a resposta cresce linearmente com as memberships ativas; só foi medida
  até 50 (0,32 ms no banco). **Critérios para paginar** (pelo cursor do `API-02`): a listagem
  passar a ser exposta a integrações, pessoas com centenas de memberships ativas, ou resposta acima
  de algumas dezenas de KB.

## 4. Leitura e alteração do nome

**Leitura.** O resolvedor de tenant estabelece o contexto (membership ativa em organização ativa);
o caso de uso pergunta à matriz (`ORGANIZATION_READ`) e lê a organização numa transação somente
leitura, sob RLS. O papel na resposta é o resolvido nesta requisição.

**`ORGANIZATION_READ`.** A matriz não tinha ação de leitura da organização. Em vez de reutilizar a
permissão administrativa (que barraria a leitura que a colaboração precisa) ou de liberar sem
passar pela matriz, foi criada uma ação explícita, concedida aos cinco papéis. Ela devolve
exatamente a projeção que o UC-ORG-02 já mostra a qualquer membro na listagem; nada administrativo
ou financeiro. Extensão do projeto, aprovada pelo responsável no aceite do `ORG-03` (2026-12-23).

**Alteração**, numa transação da organização, nesta ordem:

1. Antes de qualquer conexão: matriz (`ORGANIZATION_UPDATE_SETTINGS`, só OWNER) e regras do nome.
2. A membership do chamador é travada e relida pela mesma instrução da administração de membros: um
   OWNER rebaixado ou removido depois da resolução é recusado (`409`, `404`) e não pode ser rebaixado
   até o fim desta transação.
3. A organização é lida e só então a precondição é avaliada, depois da permissão e da associação
   (RFC 9110, seção 13.2.1): ausente ou `*` é `428`, sintaxe inválida é `400`, versão que o
   `If-Match` não aceita é `412`, inclusive quando o nome não mudaria (o chamador decidiu sobre um
   estado antigo). Nome igual ao atual termina aqui, sem gravar nem auditar.
4. `update ... set name, version = version + 1 where id and version = :lida and status =
   'ACTIVE' returning version`. Se outra alteração confirmou antes, zero linhas: `412`, nada gravado.
   **Esta instrução, não a leitura anterior, é a garantia contra atualização perdida.**
5. Auditoria `organization.renamed`, por último, com a organização como recurso. O nome não entra na
   trilha. Falha em qualquer passo desfaz tudo.

**Locks.** Primeiro as linhas de `memberships` (passo 2), depois a linha da própria organização pelo
`UPDATE` (passo 4). A ordem global do ADR-006 ganhou `tenants` no fim. A administração de membros
não trava `tenants` além do `KEY SHARE` da inserção de auditoria, que não conflita com a alteração
do nome.

## 5. Trocar de organização sem estado no servidor

Não existe endpoint de "trocar organização", e não deve existir:

- A organização de cada requisição é a da rota (`{tenantId}`), autorizada pelo resolvedor contra a
  membership como ela está naquele momento. Nada guarda uma "organização atual": nem sessão, nem
  `ThreadLocal`, nem cabeçalho `X-Tenant-ID` (ignorado, provado), nem armazenamento do navegador.
- Duas abas da mesma sessão em organizações diferentes fazem requisições independentes; uma não
  muda o contexto da outra (30 requisições simultâneas alternando A e B, cada resposta é da
  organização da sua rota).
- Uma revogação vale na requisição seguinte: a sessão continua válida, a organização some da lista e
  a rota responde `404`.

**Como a interface usa** ([interface web](WEB_FRONTEND.md), seções 3.2 e 3.9). Depois do login,
`GET /organizations`: a lista vazia leva à criação da primeira organização; com itens, o seletor mostra
nome, papel e situação, e a suspensa continua visível, rotulada e explicada. A organização escolhida fica
no endereço da página (`/overview?organization=<id>`), e cada chamada usa o `{tenantId}` da rota da API. O
papel exibido é informativo; o que vale é a resposta do servidor a cada ação. O nome é alterado na página
`/settings`: `GET` para obter o `ETag`, `PATCH` com `If-Match`; num `412`, o que foi digitado fica, o nome
atual é mostrado e só um segundo envio, decidido pela pessoa, o substitui. Quem deixou de ser proprietário
no intervalo recebe `403`, porque a permissão é julgada antes da versão, e a página acompanha o papel atual.

## 6. Desempenho (medido)

| Consulta | Volume | Plano medido |
|---|---|---|
| Listagem, pessoa típica | 1.000 organizações, 10.000 pessoas, 3 memberships cada | `identities_issuer_subject_key` → `memberships_identity_id_idx` → `tenants_pkey`; 3 linhas; 0,27 ms de execução |
| Listagem, consultor | Mesmo volume, uma pessoa em 50 organizações | Mesmos índices; 50 linhas; 0,32 ms |

Medido como a role de lookup, plano genérico, pelo `OrganizationsOfPrincipalQueryPlanIntegrationTest`
(Testcontainers, PostgreSQL 17). A leitura e a alteração atingem uma linha pela chave primária de
`tenants`. Os tempos são do ambiente de teste, não de produção.

## 7. Evidências

| Prova | Onde |
|---|---|
| Regra do nome, tag de entidade, casos de uso contra a matriz real | `OrganizationTest`, `VersionPreconditionTest` (compartilhado, `API-04`), `OrganizationWorkspaceUseCaseTest` |
| PostgreSQL: A (OWNER), B (MANAGER), C (MEMBER), D revogada, E suspensa; leituras por papel; recusas; versão vencida; rollback de auditoria; OWNER rebaixado ou removido depois da resolução; leituras simultâneas de organizações diferentes | `OrganizationWorkspaceIntegrationTest` |
| Concorrência: duas alterações da mesma versão, no repositório e de ponta a ponta, com intercalação forçada pelo `pg_stat_activity` | Idem |
| HTTP: lista, `ETag`/`If-Match`, tenant e cabeçalho manipulados, A → B → A na mesma sessão, duas abas ao mesmo tempo, revogação na próxima requisição, CSRF, anônimo, token de integração | `OrganizationWorkspaceHttpIntegrationTest` |
| Isolamento com os novos privilégios | `TenantRootRowLevelSecurityIntegrationTest`, `BusinessTablesIsolationIntegrationTest`, catálogos |
| Planos | `OrganizationsOfPrincipalQueryPlanIntegrationTest` |

Mutações controladas: **11 de 11 reprovadas** (revisão de 2026-12-23). A última sobrevivente,
`UPDATE` sem `status = 'ACTIVE'`, tinha sido registrada como equivalente porque o resolvedor e o
agregado recusam a organização suspensa antes do SQL. A reanálise mostrou que não é: entre a leitura
da organização e o `UPDATE`, um operador pode suspendê-la por runbook (`GOV-21`), e só a condição do
`UPDATE` impede o nome de mudar numa organização já suspensa. O teste
`anOrganizationSuspendedDuringTheRenameIsNotRenamed` força essa intercalação e reprova a mutação.
A resposta nesse caso é `412` (a precondição do cliente não descreve mais a organização); a leitura
seguinte mostra a suspensão (`403 tenant.suspended`). Nada é gravado nem auditado.

## 8. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Listar pelo lookup de memberships e ler cada organização numa transação própria | N+1, e um contexto de tenant aberto por organização só para ler o nome |
| Alargar `lookup.memberships_of_principal` | A função da resolução passaria a carregar colunas que nunca usa; a declaração fixada mudaria |
| Endpoint ou sessão com "organização atual" | Estado no servidor, abas que interferem entre si e autorização que sobrevive à escolha; a rota já resolve |
| Leitura da organização sem passar pela matriz | Exceção implícita ao "negar por padrão"; a ação explícita mantém a matriz como única autoridade |
| `428` para `If-Match` ausente já no `ORG-03` | Nova categoria de erro e mudança de contrato público; adotado no `API-04` |
| Comparar a versão só na leitura | Duas alterações simultâneas passariam pela comparação e uma sobrescreveria a outra (mutação O1 reprovada) |

## 9. O que quebra se alguém mudar

| Mudança | Consequência | Proteção |
|---|---|---|
| Tirar `and version = :expected` do `UPDATE` | Atualização perdida sob concorrência | `twoRenamesFromTheSameVersionStoreExactlyOne` (O1) |
| Aceitar `If-Match: *` | Qualquer cliente sobrescreve sem ler | `VersionPreconditionTest`, `OrganizationWorkspaceHttpIntegrationTest` (O7) |
| Filtrar suspensas na função ou devolver revogadas | Lista que esconde o motivo, ou que mostra o que não se pode abrir | `OrganizationWorkspaceIntegrationTest` (O5, O6) |
| Usar o identificador da sessão como chave do lookup | Lista desacoplada do principal validado | O11 |
| Pular a revalidação do OWNER | Ex-OWNER renomeia a organização | `anOwnerWhoLostTheRoleAfterResolutionCannotRename` (O4) |
| Guardar a organização escolhida na sessão | Abas interferem e a autorização sobrevive à revogação | Testes de duas abas e de revogação |
