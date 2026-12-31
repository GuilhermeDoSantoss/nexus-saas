# Provisionamento de organizações: o primeiro fluxo de negócio (`ORG-02`)

> **English summary.** A signed-in person creates an organization with `POST
> /app/api/v1/organizations` (session, CSRF, `Idempotency-Key`). In one PostgreSQL transaction, bound
> to a new organization identifier generated on the server, the use case writes the idempotency
> record, the organization, the creator's OWNER membership, the FREE baseline and zero usage, and the
> audit event; any failure rolls everything back. The provisioning transaction is opened by `access`
> through an operation that takes no tenant identifier, so it can never enter an existing
> organization. A repeat with the same key and body returns the same `201` without opening the
> existing organization; the same key with another body is `409`. Concurrent duplicates serialize on
> the idempotency primary key. Proven on real PostgreSQL (atomicity at five failure points,
> concurrency, privacy of the idempotency records), over real HTTP, and in a laboratory run with
> Keycloak.

**Estado:** implementado, testado e **integrado na `main` em 2026-12-22 (`7adf83d`)**;
**aceito em 2026-12-23**, com a `main` em `5db4de7` e CI e CodeQL verdes. Demonstrado em laboratório (Compose, Keycloak real,
duas pessoas sintéticas). O `Location` da resposta é o endereço da organização criada, lido desde o
`ORG-03` ([espaço de trabalho](ORGANIZATION_WORKSPACE.md)).

<p align="center">
  <a href="diagrams/rendered/39-organization-onboarding.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/39-organization-onboarding.dark.svg">
      <img src="diagrams/rendered/39-organization-onboarding.light.svg" width="560" alt="Do login à organização criada: login no BFF, POST com CSRF e Idempotency-Key, caso de uso, transação de uma organização nova com identificador gerado no servidor e, dentro dela, registro de idempotência, organização, OWNER, plano FREE e consumo, auditoria por último; chave repetida devolve a mesma resposta; falha desfaz tudo; depois, o acesso passa pelo resolvedor de tenant.">
    </picture>
  </a>
</p>

## 1. Contrato HTTP

`POST /app/api/v1/organizations`, superfície do navegador (sessão do BFF e CSRF). Corpo
`{"name": "...", "slug": "..."}`; cabeçalho `Idempotency-Key` obrigatório.

| Resposta | Quando | `code` |
|---|---|---|
| `201` + `Location` + `{id, name, slug}` | Criada; ou repetição com a mesma chave e o mesmo corpo (mesma resposta) | — |
| `400` | Cabeçalho ausente | `request.invalid_parameter` |
| `400` | Chave fora do formato (16 a 128 letras, dígitos, `-`, `_`) | `provisioning.invalid_idempotency_key` |
| `400` | Corpo sem campo obrigatório ou grande demais; JSON inválido | `request.validation_failed`, `request.malformed_body` |
| `400` | Nome ou slug fora das regras do domínio | `organization.invalid_name`, `organization.invalid_slug` |
| `401` | Sem sessão (com token CSRF válido) | `auth.authentication_required` |
| `403` | Sem token CSRF (verificado antes da autenticação) | `auth.csrf_rejected` |
| `409` | Slug já usado por qualquer organização | `organization.slug_unavailable` |
| `409` | Mesma chave da mesma pessoa com outro nome ou slug | `provisioning.idempotency_key_reused` |
| `503` | Banco indisponível; nada criado | `platform.dependency_unavailable` |
| `500` | O banco não confirmou se a criação foi gravada; repetir com a mesma chave é seguro | `platform.outcome_unknown` |

Não há `422`: todas as recusas de entrada são de formato (`400`) ou de unicidade (`409`), sem regra
de negócio adicional. Identificador, dono e plano nunca vêm do cliente: campos extras no corpo são
ignorados, provado por teste. Não há rota equivalente na API de integração (`/api/v1`): nenhum
contrato máquina a máquina de provisionamento foi decidido, e um service principal não é uma pessoa.

**OpenAPI.** O contrato está nesta seção, no Javadoc de `OrganizationAPI` e no documento OpenAPI
3.1 versionado em `openapi/nexus-api.yaml`, gerado e conferido contra o código pelo `API-03`.
`/v3/api-docs` não é servido ([contrato OpenAPI](../api/OPENAPI.md)).

## 2. O contexto de provisionamento

O problema: só `access` cria `TenantContext`, e só depois de provar uma membership. Na criação, a
membership ainda não existe.

| Exigência | Como foi atendida |
|---|---|
| Restrito à criação de uma organização nova | `TenantProvisioning.inNewTenant(creator, work)`: **não recebe identificador**; gera um UUID v4 no servidor |
| Não alcança tenant existente | A transação fica ligada ao UUID novo; RLS só mostra e aceita linhas dele; um id escolhido pelo cliente não existe no caminho |
| Não serve para operações arbitrárias | Uma transação, com o `work` dado; não devolve o contexto |
| Não reutilizável depois | Depois do commit a organização só é alcançada pelo `TenantAccessResolver` e pela membership OWNER |
| Garantias do `ISO-01` | Usa o `TenantTransactionRunner`: `set_config` local é o primeiro comando; aninhar numa transação de outra organização é recusado (teste) |
| Separação de `access` e `organizations` | Contrato no `shared`, implementação em `access`, chamador em `organizations`; nenhum módulo importa `access` (ArchUnit) |
| Criador comprovado | `AuthenticatedIdentity` da sessão, entregue ao controller por um resolvedor de argumento de `access`; só `access` cria esse tipo (ArchUnit) |

Não foi necessário ADR novo: é a estratégia recomendada e documentada na seção 4.1 de
[organização](ORGANIZATION.md), implementada como descrita.

## 3. Transação e ordem

| # | Escrita | Por que nesta posição |
|---|---|---|
| 1 | `provisioning_requests` (`INSERT ... ON CONFLICT DO NOTHING`) | Primeira, para que requisições simultâneas com a mesma chave se serializem na chave primária antes de qualquer outro trabalho |
| 2 | `tenants` | Slug único é a barreira, inclusive sob concorrência; ocupado → rollback de tudo e `409` |
| 3 | `memberships` OWNER do criador | O dono nasce com a organização |
| 4 | `subscriptions` FREE e `usage` zero (`StartFreePlanUseCase`, `entitlements`) | Use case publicado do módulo dono, na mesma transação |
| 5 | `audit_events` (`RecordAuditEventUseCase`, `audit`) | Por último: o evento só existe se todo o resto existe |

`organizations` não lê nem escreve tabelas de `entitlements` ou `audit`: chama os casos de uso
publicados, que entram na transação já aberta (o executor recusa transação de outra organização).

**Chave estrangeira adiada.** O registro (1) aponta para a organização (2), inserida depois na
mesma transação; por isso a FK `organization_id → tenants` é `DEFERRABLE INITIALLY DEFERRED`: é
verificada no commit.

## 4. Idempotência

| Situação | Resultado | Prova |
|---|---|---|
| Mesma pessoa, chave e conteúdo | `201` com a mesma organização; nada novo | Banco e HTTP |
| Mesma pessoa e chave, conteúdo diferente | `409 provisioning.idempotency_key_reused`; nada muda | Banco e HTTP |
| Outra pessoa com a mesma chave | Registro independente; nunca vê o da outra | Banco |
| Duplo clique, 8 requisições simultâneas | Uma organização, uma execução, sete respostas iguais | Banco |
| Resposta perdida depois do commit | O reenvio recebe a mesma resposta | Banco e laboratório |
| Falha antes do commit | Rollback inclusive do registro; a mesma chave funciona depois | Banco, 5 pontos de falha |

**Impressão digital.** SHA-256 da forma canônica `organization.create:v1`, slug normalizado e nome
normalizado: pedidos que criariam a mesma organização (espaços, maiúsculas no slug) coincidem; a
tabela guarda só o hash, nunca nome ou slug.

**Replay sem abrir a organização existente.** A resposta do replay é montada com o identificador
devolvido pela função de lookup e com nome e slug normalizados do próprio pedido, iguais aos
originais porque a impressão digital é igual. A sequência proposta antes previa reabrir a
organização existente numa transação ligada a ela, o que seria entrar num tenant sem o resolvedor;
foi substituída por esta forma.

**Privacidade (ADR-014).** A runtime só insere em `provisioning_requests`, com policy que exige
`organization_id` igual ao tenant da transação; não tem `SELECT`. O resultado anterior vem de
`lookup.provisioning_result(identidade, operação, chave)`, `SECURITY DEFINER`, `STRICT`, dono
`nexus_lookup`, coberta pelas 17 regras do verificador de funções restritas.

**Dois ajustes descobertos nos testes.** `ON CONFLICT (colunas) DO NOTHING` exige `SELECT` nas
colunas do alvo: o registro usa `ON CONFLICT DO NOTHING` sem alvo, e os árbitros são os dois índices
únicos (chave primária e `organization_id`, sempre um UUID novo). A coluna da organização criada
chama-se `organization_id`, não `tenant_id` como no modelo planejado: não é chave de isolamento, e
toda tabela com `tenant_id` é verificada como tenant-scoped.

**Retenção das chaves: pendente de decisão (`GOV-26`).** O ADR-014 diz que as chaves expiram e
deixou o prazo para o `ORG-02`; nenhum prazo foi aprovado e nenhuma rotina apaga as chaves. As linhas são
mantidas; a expiração será um changeset e um expurgo, depois da decisão.

## 5. Concorrência e locks

- Mesma chave: a segunda transação espera na chave primária de `provisioning_requests` e, quando a
  primeira confirma, cai no replay (leitura comprometida: a função vê a linha nova).
- Mesmo slug, chaves diferentes: a segunda espera no índice único de `tenants` e recebe `409`; o
  rollback leva o registro dela, sem resíduo (teste com 6 pessoas simultâneas).
- Ordem de escrita fixa em todas as transações; nenhum lock explícito; sem ciclo de espera possível
  entre provisionamentos.

## 6. Desempenho e observabilidade

| Caminho | Comandos SQL | Laboratório (Compose local, 30 requisições, HTTP ponta a ponta) |
|---|---|---|
| Criação | `set_config` + 1 inserção de registro + 4 inserções + 1 leitura do catálogo + 1 inserção de auditoria = 8, uma transação, uma conexão | p50 4,7 ms · p95 7,5 ms · máx. 11,2 ms |
| Replay | `set_config` + inserção sem efeito + lookup = 3 | p50 3,5 ms · p95 4,5 ms · máx. 6,0 ms |

Números de laboratório, não de produção. Nenhuma consulta repetida, nenhum N+1, nenhuma chamada
externa com a transação aberta. Logs: o replay é registrado em `INFO` só com o identificador da
organização; recusas pelo registro existente de problemas HTTP, com `code` e rota. Nunca chave,
nome ou slug (verificado nos logs do laboratório: 0 ocorrências).

## 7. Evidências

| Evidência | Onde |
|---|---|
| Seis tabelas conferidas linha a linha; resolvedor encontra o criador como OWNER e mais ninguém; replay; conflito; outra pessoa com a mesma chave; várias organizações por pessoa; 8 concorrentes com a mesma chave; 6 concorrentes com o mesmo slug; falha em 5 pontos sem resíduo e retry; aninhamento recusado; privacidade do registro | `OrganizationProvisioningIntegrationTest` (15) |
| `201`, replay idêntico, `409` (2), `400` (6 casos), `401`, `403` CSRF, campos extras ignorados | `OrganizationProvisioningHttpIntegrationTest` (8) |
| Ordem e ramos sem banco; chave e impressão digital; contexto de provisionamento | `DefaultCreateOrganizationUseCaseTest` (5), `IdempotencyValuesTest`, `ProvisioningFingerprintTest`, `DefaultTenantProvisioningTest` (3) |
| Catálogo: tabela global declarada, função restrita, leituras do papel de lookup | Verificadores de catálogo existentes |
| Mutações: conflito ignorado; impressão digital ignorada; OWNER omitido | Reprovadas |
| Laboratório: Ana e Bruno pelo Keycloak real, criação, replay, conflito, slug alheio, estado gravado e isolamento pela role de runtime | `scripts/onboarding-demo.sh` (24 verificações) |

## 8. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Resolvedor com exceção "sem membership permitido" | Abriria um caminho genérico para entrar em organizações; o contexto sem identificador fecha isso por construção |
| Cliente envia o UUID da organização | Um id escolhido pode mirar uma organização existente |
| Verificar "slug existe?" antes de inserir | Duas requisições passam juntas na verificação; só o índice único resolve |
| Idempotência em memória ou Redis | Não sobrevive a reinício nem a duas instâncias; Redis não é autoridade (stack) |
| Registrar a chave depois da organização | Duas requisições com a mesma chave disputariam o slug e uma receberia `409` em vez do replay |
| `SELECT` da runtime em `provisioning_requests` para o `ON CONFLICT` com alvo | Contraria o ADR-014; o `ON CONFLICT` sem alvo dá o mesmo resultado |
| Auditoria em transação própria ou assíncrona | Um evento de sucesso poderia sobreviver ao rollback |

## 9. O que quebra se alguém mudar

| Mudança | Consequência | O que detecta |
|---|---|---|
| Registro deixar de ser a primeira escrita | Duplicados concorrentes viram `409` de slug ou duas organizações | Teste de concorrência com a mesma chave |
| Ignorar o resultado do `ON CONFLICT` | Replay cria segunda organização | Mutação reprovada (3 testes) |
| Comparação de impressão digital removida | Chave reaproveitada devolve organização errada | Mutação reprovada |
| Auditoria fora da transação | Evento de sucesso sem organização | `AuditTrailIntegrationTest`, falha injetada |
| FK deixar de ser adiada | Toda criação falha | Todos os testes de provisionamento |
| Dar `SELECT` à runtime | Leitura de quem criou qual organização | Verificador de tabelas globais |
