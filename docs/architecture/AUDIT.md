# Trilha de auditoria de negócio (`AUD-01`, `AUD-03`)

> **English summary.** `audit_events` is the business record of who did what to which resource in
> which organization. It is append-only three times over: the runtime role may only insert, a
> trigger refuses `UPDATE`, `DELETE` and `TRUNCATE` even for the owner, and the event is written
> inside the tenant transaction of the change it describes, as its last write, so a rolled-back change
> leaves no success event. The recording use case never opens a transaction of its own. Values are a
> closed vocabulary of identifiers (checked by the domain and again by the database); no request
> body, token, e-mail, name or payment data, and no free-form metadata. The time is the database's,
> the correlation id comes from the request's logging context. Since `AUD-03`, OWNER and ADMIN read
the trail of their organization through a cursor-paginated, filtered query (`GET …/audit`); the
runtime role gained `SELECT` on the shown columns only (never `correlation_id`), still with no
`UPDATE`, `DELETE` or `TRUNCATE`. Authors appear by identifier plus their **current** display
name, looked up in one batch per page; the trail stores no name, so no historical name exists.

**Estado:** implementado, testado e **integrado na `main` em 2026-12-22 (`7adf83d`)**;
**aceito em 2026-12-23**, com a `main` em `5db4de7` e CI e CodeQL verdes. O primeiro evento de produção é o do provisionamento (`ORG-02`).
A consulta paginada da trilha (`AUD-03`) está na seção 5: implementada e testada, aguardando
integração.

## 1. Auditoria de negócio não é log técnico

| | Log técnico | Trilha de auditoria |
|---|---|---|
| Para quê | Diagnosticar o sistema | Responder "quem fez o quê, onde e quando" para o cliente e para a operação |
| Garantia | Melhor esforço: pode ser amostrado, rotacionado, perdido | Confirmado na mesma transação da mudança: existe se e somente se a mudança existe |
| Conteúdo | Mensagem, nível, código de erro, rota | Organização, ator, ação, tipo e identificador do recurso, instante, correlation id |
| Ligação | `correlationId` | O mesmo `correlationId`, para juntar os dois quando preciso |

## 2. Modelo

| Coluna | Origem | Regra |
|---|---|---|
| `tenant_id`, `id` | Contexto da transação; UUID gerado | PK `(tenant_id, id)`; FK para `tenants` |
| `actor_identity_id` | A identidade do `TenantContext`, nunca um argumento separado | Por valor, sem FK: a trilha sobrevive a mudanças de membership |
| `action` | Capacidade que registra | `organization.provisioned`: palavras minúsculas separadas por ponto, até 64 |
| `resource_type`, `resource_id` | Capacidade que registra | Uma palavra; identificador sem espaços, até 128 |
| `occurred_at` | `now()` do banco | A runtime não pode escolher (`42501`) |
| `correlation_id` | Contexto de log da requisição (`correlationId`) | Só o formato do filtro de correlação; ausente fora de HTTP |
| `previous_role`, `new_role` | Troca de papel de um membro (`ACC-02`, `membership.role_changed`) | Ambas ou nenhuma; papéis válidos e diferentes. Verificado por `AuditEvent` e pelo `CHECK` `audit_events_role_change_valid` (com `IS NOT NULL` explícito: um par pela metade não passa) |

Ficou fora a coluna `metadata jsonb` do modelo planejado: nada precisa dela, e uma coluna livre é
por onde dado pessoal entra por acidente. Se um evento precisar de mais contexto, entra como coluna
tipada com a capacidade que precisar; foi o que a administração de membros fez com `previous_role`
e `new_role` (changeset `audit/audit-role-change.sql`). Eventos gravados hoje:
`organization.provisioned` (`ORG-02`); `membership.role_changed` e `membership.removed`
(`ACC-02`); `invitation.created` e `invitation.revoked`, a revogação manual (`ACC-03`);
`invitation.accepted` (`ACC-04`); `invitation.revoked_on_authority_loss`, a revogação automática de
um convite cujo emissor perdeu a autoridade de concedê-lo (`GOV-33`); `project.created`, recurso
`project`, com o identificador do projeto e nunca o nome ou a descrição (`PRJ-01`). Uma criação
recusada por quota ou desfeita por falha não deixa evento. `project.updated`, a alteração do nome ou
da descrição de um projeto (`PRJ-03`), também só com o identificador; uma edição que não muda nada,
uma recusa ou um rollback não deixam evento. `project.archived`, o arquivamento (`PRJ-04`), na mesma
transação do status e da vaga devolvida; arquivar de novo um projeto arquivado não deixa evento, e
uma falha da trilha desfaz o arquivamento e a devolução da vaga. `project.member_assigned` e
`project.member_unassigned` (`PRJ-05`), recurso `project_member` com o par
`<projeto>:<identidade>`, gravados só quando a atribuição muda; a saída de um membro da organização
grava um `project.member_unassigned` por projeto, com o administrador como autor.
`task.created` (`TSK-02`), recurso `task`, com o identificador e nunca o título; uma criação
recusada ou desfeita não deixa evento. `task.unassigned` (`TSK-01`), recurso `task`: a tarefa ficou sem responsável porque ele deixou o
projeto ou a organização, foi rebaixado a VIEWER (só tarefas abertas de projetos ativos, `TSK-03`)
ou foi removido por um `PATCH`; um evento por tarefa, na mesma transação, com quem causou a remoção
como autor. Do `PATCH` de tarefas (`TSK-03`), um evento por tipo de mudança: `task.updated`
(título, descrição ou prazo), `task.status_changed`, `task.completed`, `task.canceled`,
`task.reopened`, `task.assigned`; uma alteração sem efeito ou desfeita não deixa evento.

**Por que uma ação própria para a revogação automática.** O motivo fica no vocabulário fechado, sem
coluna livre: quem lê a trilha distingue a decisão de alguém revogar um convite da consequência de
um membro ter sido rebaixado ou removido. O ator é quem fez a mudança de membership; o
`correlation_id` da requisição liga a revogação ao `membership.role_changed` ou ao
`membership.removed` que a causou. Não há evento quando nenhum convite mudou.

## 3. Garantias

| Garantia | Como |
|---|---|
| Atomicidade com a mudança | `RecordAuditEventUseCase` não tem executor de transação; `JdbcAuditTrail` exige a transação ativa da mesma organização (`TenantTransactionGuard`) antes do `INSERT` |
| Lote sem N inserts | `RecordAuditEventsUseCase` (`GOV-33`): um evento por recurso, cada um validado como um registro avulso, gravados por um único `INSERT … SELECT … FROM unnest(...)` parametrizado; mesmo ator, ação, transação e correlação; lote vazio não grava nada |
| Isolamento | Policy canônica `FOR ALL` em `tenant_id`; a runtime não grava evento de outra organização (`42501`) |
| Append-only | Runtime com `INSERT` das colunas gravadas e, desde o `AUD-03`, `SELECT` só das colunas exibidas; nunca `UPDATE`, `DELETE`, `TRUNCATE`; trigger `BEFORE UPDATE OR DELETE` e `BEFORE TRUNCATE` recusa até o dono |
| Vocabulário fechado | `AuditEvent` valida; `CHECK` no banco valida de novo |
| Índices da consulta | `(tenant_id, occurred_at, id)` para a trilha e os períodos; `(tenant_id, resource_type, resource_id, occurred_at, id)` e `(tenant_id, action, occurred_at, id)` para os filtros seletivos (`AUD-03`, seção 5.4) |

Limite honesto: o superusuário do PostgreSQL pode desabilitar o trigger. Isso é operação de
plataforma, fora do alcance da aplicação, e fica para a trilha de acesso administrativo do
ambiente.

## 4. Evidências

| Evidência | Onde |
|---|---|
| Evento gravado com ator do contexto, hora do banco e correlation id; rollback não deixa evento; fora da transação ou em transação de outra organização, recusado; runtime só acrescenta na própria organização; dono não altera nem apaga (trigger); texto livre recusado pelo banco; correlation id malformado não é gravado | `AuditTrailIntegrationTest` (7) |
| Vocabulário e formatos | `AuditEventTest` (19) |
| Ator e organização sempre do contexto | `DefaultRecordAuditEventUseCaseTest` (2) |
| Mutações: ator fora do contexto; guarda de transação removida | Reprovadas (registro no checklist) |

## 5. Consulta da trilha (`AUD-03`)

**Estado:** implementado e testado; aguarda integração e aceite.

### 5.1 Contrato

`GET /app/api/v1/organizations/{tenantId}/audit?action=&resourceType=&resourceId=&from=&to=&limit=50&cursor=`

| Item | Regra |
|---|---|
| Quem lê | OWNER e ADMIN (`AUDIT_READ`). ADMIN vê também eventos sobre OWNERs (D7). MANAGER, MEMBER e VIEWER: `403 authorization.permission_denied` antes de qualquer conexão |
| Ordem | Mais recentes primeiro (`occurred_at desc`), desempate por `id desc`: determinística mesmo com vários eventos no mesmo instante (todos os eventos de uma transação compartilham o instante) |
| Paginação | Cursor opaco do `API-02` (tipo `audit`): instante em microssegundos, identificador e uma impressão digital da organização e de **todos** os filtros. Cursor de outros filtros ou de outra organização: `400 audit.invalid_cursor` |
| Filtros (D6) | Exatos e combinados por E: `action` e `resourceType` nos formatos fechados da trilha; `resourceId` como gravado; `from` inclusivo e `to` exclusivo, instantes ISO-8601. Formato inválido ou período invertido: `400 audit.invalid_filter`, sem ecoar o valor. Assim, um erro de digitação não se confunde com uma página vazia |
| Resposta | `{items: [{id, occurredAt, action, resourceType, resourceId, actor: {identityId, currentDisplayName}, previousRole, newRole}], nextCursor}`; `previousRole` e `newRole` só em troca de papel |
| Cache | `Cache-Control: no-store` |
| API de integração | Não exposta |
| Ordem das verificações | Formato dos filtros e do cursor é conferido na borda HTTP, antes da permissão: um pedido malformado recebe `400` mesmo de quem não lê a trilha. Isso não revela dado (só o formato é julgado), e é o mesmo comportamento das listas de tarefas e projetos |

### 5.2 Autor: nome atual, não histórico (D5)

A trilha guarda identificadores, nunca nomes (seção 1: minimização de dados). A resposta traz
sempre o `identityId` e, quando o autor ainda é membro ativo com nome, o nome **atual**
(`currentDisplayName`). Quem saiu da organização, ou nunca definiu nome, aparece com
`currentDisplayName: null` e o identificador, nunca com erro. Não existe nome histórico: guardá-lo
exigiria gravar dado pessoal em uma tabela imutável, o que só pode ser feito por decisão
explícita. Sem e-mail em nenhum caso.

Os nomes vêm de `organizations`, que é dono das identidades, pelo contrato `MemberDisplayNames`
em `shared`. O contrato fica em `shared` porque `organizations` já depende de `audit` para
registrar eventos, e a dependência inversa formaria um ciclo; o ArchUnit cobra isso. Por baixo
está a mesma função restrita `lookup.display_names` das listas de membros (`GOV-27`), que só
responde por membros ativos da organização da transação.

### 5.3 Banco: leitura por coluna, imutabilidade intacta (D4)

| Garantia | Como |
|---|---|
| Privilégio mínimo | `grant select (tenant_id, id, actor_identity_id, action, resource_type, resource_id, occurred_at, previous_role, new_role)`: o `correlation_id`, referência interna da requisição, fica fora |
| Isolamento | A mesma policy `audit_events_tenant_isolation`; cada organização lê só os próprios eventos (teste e verificador de recuperação) |
| Imutabilidade | Nenhum `UPDATE`, `DELETE` ou `TRUNCATE` concedido; os triggers seguem recusando até o dono. O caso de uso de leitura não tem porta de escrita |
| Sem N+1 | Duas consultas de negócio por página, depois do vínculo do tenant, qualquer que seja o tamanho: a página filtrada e um lote de nomes dos autores distintos |
| Inventário | `EffectivePrivilegeInventoryIntegrationTest` lista as nove colunas e prova a ausência de `correlation_id`, `UPDATE`, `DELETE` e `TRUNCATE` (`ISO-04`) |

Política de retenção (D6): **decisão pendente antes da produção**. Hoje nenhum evento é apagado, e
a trilha imutável não tem mecanismo de expurgo. A decisão precisa definir o prazo, o mecanismo
(partição por período, que o superusuário remove sem desabilitar o trigger, ou exportação para
armazenamento frio) e o tratamento de pedidos de titulares de dados.

### 5.4 Desempenho medido

200.000 eventos sintéticos em 10 organizações (20.000 por organização, 365 dias, mistura realista
de ações). Medição com `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, sob RLS, página de 50, duas
execuções com resultados iguais.

| Caso | Antes dos índices seletivos | Com os índices seletivos | Índice usado |
|---|---|---|---|
| Primeira página, sem filtro | 0,29 ms · 54 buffers | 0,29 ms · 54 | `audit_events_tenant_occurred_idx` |
| Página 200 (cursor após 10.000 eventos) | 0,31 ms · 56 | 0,32 ms · 56 | `audit_events_tenant_occurred_idx` |
| Últimos 7 dias | 0,27 ms · 54 | 0,30 ms · 54 | `audit_events_tenant_occurred_idx` |
| Ação frequente (30 %) | 0,42 ms · 179 | 0,35 ms · 55 | `audit_events_tenant_action_idx` |
| Ação rara (10 %) | 0,67 ms · 544 | 0,30 ms · 56 | `audit_events_tenant_action_idx` |
| Período de 30 dias + ação rara | 0,65 ms · 491 | 0,31 ms · 53 | `audit_events_tenant_action_idx` |
| Um recurso (histórico de um projeto) | 3,01 ms · 546 | 0,14 ms · 5 | `audit_events_tenant_resource_idx` |
| Ação sem nenhum evento (pior caso) | 2,62 ms · 546 | 0,14 ms · 3 | `audit_events_tenant_action_idx` |
| Recurso inexistente (pior caso) | 2,88 ms · 546 | 0,12 ms · 3 | `audit_events_tenant_resource_idx` |

Sem os índices seletivos, um filtro que encontra pouco percorria toda a trilha da organização:
custo linear no tamanho dela, cerca de 135 ms estimados para 1 milhão de eventos. Com eles, todo
caso custa as linhas que devolve. O preço são duas entradas de índice a mais por evento gravado
(22 MB e 15 MB para os 200 mil eventos, contra 14 MB do índice base). A trilha é só de inserção,
então esses índices nunca sofrem atualização.

### 5.5 Evidências

| Evidência | Onde |
|---|---|
| OWNER e ADMIN leem; MANAGER, MEMBER e VIEWER recusados antes da transação; duas consultas de negócio por página; nome atual ou vazio | `DefaultListAuditEventsUseCaseTest` (6) |
| Cursor de ida e volta em microssegundos sem expor o identificador; de outra organização, de outros filtros ou editado, recusado | `AuditCursorCodecTest` (2) |
| PostgreSQL: sete eventos no mesmo instante paginados sem lacuna nem repetição; cada filtro restringe; B nunca aparece em A; período `[from, to)` na fronteira exata; nome atual, vazio para quem saiu; troca de papel com os dois papéis; runtime não altera, não apaga, não lê `correlation_id` | `AuditTrailQueryIntegrationTest` (5) |
| HTTP: três páginas pelo cursor; sem e-mail, `correlation_id` ou preço; `no-store`; seis filtros malformados com `audit.invalid_filter`; cursor de outro filtro com `audit.invalid_cursor`; `limit=101` com `request.validation_failed` | `AuditHttpIntegrationTest` (2) |
| A rota para os 12 chamadores | `AuthorizationBoundaryHttpIntegrationTest` ([evidência](../security/AUTHORIZATION_EVIDENCE.md)) |
| Privilégios efetivos por coluna | `EffectivePrivilegeInventoryIntegrationTest` |
| Runtime: trilha lida pelo OWNER, trocas de papel com os dois papéis, autor que saiu sem nome, filtro malformado recusado | `scripts/member-administration-demo.sh` |
| Recuperação: cada organização lê só os próprios eventos; runtime sem `correlation_id`, sem alteração e sem exclusão | `scripts/operations/verify-restored-database.sh` |
| Mutações: filtro de ação removido, desempate invertido, fim do período inclusivo, nomes não buscados, permissão removida, formato do recurso não validado, impressão digital do cursor ignorada, `correlation_id` concedido | 8 de 8 reprovadas (registro no checklist) |
