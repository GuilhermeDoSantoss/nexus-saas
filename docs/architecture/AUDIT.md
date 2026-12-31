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
A consulta paginada da trilha (`AUD-03`, aceita) está na seção 5; o catálogo de ações e a segurança da
trilha (`AUD-04`), na seção 6.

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
| `actor_identity_id` | A identidade do `TenantContext`, nunca um argumento separado; vazia quando ninguém agiu (`SYSTEM`) | Por valor, sem FK: a trilha sobrevive a mudanças de membership |
| `actor_kind` | `IDENTITY` para toda ação da aplicação (padrão; fora do `INSERT` da runtime) | `PLATFORM_OPERATOR` só pelos procedimentos do operador (`ORG-04`, `PAY-06`): então `actor_identity_id` é o operador, de outro espaço de identificadores, e a consulta não o expõe. `SYSTEM` é a plataforma agindo sozinha (`PAY-04`): quem o grava é um trigger, quando o evento não tem identidade; o `CHECK` `audit_events_only_the_system_has_no_identity` recusa os dois desencontros, inclusive um operador sem identificador |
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
`task.reopened`, `task.assigned`; uma alteração sem efeito ou desfeita não deixa evento. `organization.renamed`
(`ORG-03`), a alteração do nome da organização pelo OWNER, só com o identificador. Dos pagamentos, os
eventos `payment.*` (`PAY-03`, `PAY-04`), que a consulta não devolve, e `subscription.activated` (`PAY-04`), que
ela devolve. Na contratação, o autor é o OWNER que a pediu, inclusive quando o provedor recusa na hora; o que a
confirmação grava depois tem autor `SYSTEM`. O que o operador da plataforma registra sobre um pagamento
(`PAY-06`) também é `payment.*`, com o operador como autor; se o dinheiro saiu, `subscription.suspended` diz que
o período foi interrompido, e a consulta o devolve. O fim natural do período é `subscription.expired` (`PAY-06`), com
autor `SYSTEM`: gravado uma vez, por uma rotina ou pela compra seguinte, normalmente até um minuto depois do fim
([planos e limites](ENTITLEMENTS.md), seção 3.3). A lista completa,
com o tipo de recurso e o formato de cada identificador, é o catálogo da seção 6, verificado contra o
código.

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

**Estado:** **aceito em 2026-12-25**, com a `main` em `ece1ad5` (PR 75), CI 51863977030 e CodeQL
51863977020 verdes.

### 5.1 Contrato

`GET /app/api/v1/organizations/{tenantId}/audit?action=&resourceType=&resourceId=&from=&to=&limit=50&cursor=`

| Item | Regra |
|---|---|
| Quem lê | OWNER e ADMIN (`AUDIT_READ`). ADMIN vê também eventos sobre OWNERs (D7). MANAGER, MEMBER e VIEWER: `403 authorization.permission_denied` antes de qualquer conexão |
| Ordem | Mais recentes primeiro (`occurred_at desc`), desempate por `id desc`: determinística mesmo com vários eventos no mesmo instante (todos os eventos de uma transação compartilham o instante) |
| Paginação | Cursor opaco do `API-02` (tipo `audit`): instante em microssegundos, identificador e uma impressão digital da organização e de **todos** os filtros. Cursor de outros filtros ou de outra organização: `400 audit.invalid_cursor` |
| Filtros (D6) | Exatos e combinados por E: `action` e `resourceType` nos formatos fechados da trilha; `resourceId` como gravado; `from` inclusivo e `to` exclusivo, instantes ISO-8601 do ano 1 ao 9999. Formato inválido ou período invertido: `400 audit.invalid_filter`, sem ecoar o valor. Assim, um erro de digitação não se confunde com uma página vazia |
| Resposta | `{items: [{id, occurredAt, action, resourceType, resourceId, actor: {kind, identityId, currentDisplayName}, previousRole, newRole}], nextCursor}`; `previousRole` e `newRole` só em troca de papel; `kind` é `IDENTITY`, `PLATFORM_OPERATOR` (`ORG-04`) ou `SYSTEM` (`PAY-04`), e só uma pessoa vem com `identityId` e nome |
| O que é financeiro | **Nunca aparece, para nenhum papel:** os eventos `payment.*` são gravados e a consulta não os devolve, nem quando um filtro os pede pelo nome (a página vem vazia). A rota também é do ADMIN, que não vê nada financeiro (`GOV-25`; decisão do responsável, 2026-12-27). A exclusão está na instrução SQL, então uma página não fica curta por causa deles. O OWNER vê a situação de um pagamento no próprio pagamento, e o que um operador registrou sobre o dinheiro dele (`PAY-06`) no histórico de pagamentos (`PAY-10`), que só ele lê. `subscription.activated`, `subscription.expired` e `subscription.suspended` aparecem: dizem que o plano começou, acabou ou foi interrompido, com o identificador do período, e nada do pagamento nem do motivo |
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
| Privilégio mínimo | `grant select (tenant_id, id, actor_identity_id, actor_kind, action, resource_type, resource_id, occurred_at, previous_role, new_role)`: o `correlation_id`, referência interna da requisição, fica fora |
| Isolamento | A mesma policy `audit_events_tenant_isolation`; cada organização lê só os próprios eventos (teste e verificador de recuperação) |
| Imutabilidade | Nenhum `UPDATE`, `DELETE` ou `TRUNCATE` concedido; os triggers seguem recusando até o dono. O caso de uso de leitura não tem porta de escrita |
| Sem N+1 | Duas consultas de negócio por página, depois do vínculo do tenant, qualquer que seja o tamanho: a página filtrada e um lote de nomes dos autores distintos |
| Inventário | `EffectivePrivilegeInventoryIntegrationTest` lista as colunas exibidas, uma a uma, e prova a ausência de `correlation_id`, `UPDATE`, `DELETE` e `TRUNCATE` (`ISO-04`) |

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
| Cursor de ida e volta em microssegundos sem expor o identificador; de outra organização, de outros filtros ou sem uma posição válida, recusado | `AuditCursorCodecTest` (3) |
| PostgreSQL: sete eventos no mesmo instante paginados sem lacuna nem repetição; cada filtro restringe; B nunca aparece em A; período `[from, to)` na fronteira exata; nome atual, vazio para quem saiu; troca de papel com os dois papéis; runtime não altera, não apaga, não lê `correlation_id` | `AuditTrailQueryIntegrationTest` (6) |
| HTTP: três páginas pelo cursor; sem e-mail, `correlation_id` ou preço; `no-store`; nove filtros malformados com `audit.invalid_filter`; cursor de outro filtro com `audit.invalid_cursor`; `limit=101` com `request.validation_failed` | `AuditHttpIntegrationTest` (3) |
| A rota para os 12 chamadores | `AuthorizationBoundaryHttpIntegrationTest` ([evidência](../security/AUTHORIZATION_EVIDENCE.md)) |
| Privilégios efetivos por coluna | `EffectivePrivilegeInventoryIntegrationTest` |
| Runtime: trilha lida pelo OWNER, trocas de papel com os dois papéis, autor que saiu sem nome, filtro malformado recusado | `scripts/member-administration-demo.sh` |
| Recuperação: cada organização lê só os próprios eventos; runtime sem `correlation_id`, sem alteração e sem exclusão | `scripts/operations/verify-restored-database.sh` |
| Mutações: filtro de ação removido, desempate invertido, fim do período inclusivo, nomes não buscados, permissão removida, formato do recurso não validado, impressão digital do cursor ignorada, `correlation_id` concedido | 8 de 8 reprovadas (registro no checklist) |

### 5.6 Na interface (`WEB-10`)

A página `/audit` mostra esta consulta a proprietários e administradores, com os três filtros (recurso, ação
e período) e o histórico de um item ([interface web](WEB_FRONTEND.md), seção 3.8). Nada mudou na rota. Três
consequências do contrato aparecem na tela:

- os itens são identificados pelo tipo e pelo final do identificador, porque a trilha não guarda nomes; só
  as pessoas têm nome, o atual;
- não há filtro por autor, porque a rota não recebe um;
- o período é escolhido em dias, e a página o converte para os instantes `[from, to)` no fuso de quem
  consulta.

Os filtros da tela são comparados com o contrato OpenAPI, ação por ação
(`frontend/tests/unit/audit-catalog.test.js`): uma ação nova na consulta reprova o teste até ganhar um nome. O
mesmo teste recusa qualquer nome financeiro na tela.

Que os eventos de pagamento são gravados e não aparecem está provado com o PostgreSQL
(`AuditTrailQueryIntegrationTest`) e por HTTP, para o OWNER e para o ADMIN (`PaymentHttpIntegrationTest`).

### 5.7 O histórico de um projeto lê a mesma trilha (`PRJ-06`)

O módulo `projects` tem um segundo leitor da trilha: o [histórico de um projeto](PROJECT_HISTORY.md), por um
caso de uso próprio de `audit`, `ReadProjectTrailUseCase`. Ele devolve só os eventos `project.*` de um projeto,
em ordem crescente, e também serve ao MANAGER, que não lê esta consulta. A seleção está na instrução SQL, com
os dois tipos de item escritos nela: nenhum evento `payment.*` ou de outra organização pode sair por ali. Quem
autoriza é `projects`, antes de chamar. Nenhum privilégio, índice ou coluna mudou.

## 6. Catálogo de ações e segurança da trilha (`AUD-04`)

**Estado:** **aceito em 2026-12-26**, com a `main` em `11dffec` (PR 76), CI 51884274656 e CodeQL
51884274648 verdes.

### 6.1 Catálogo

As ações formam um catálogo fechado no código, `AuditAction` (DTO público do módulo `audit`). Cada
entrada define a ação, o tipo de recurso e o formato do identificador. Uma capacidade só grava um
evento citando uma constante do catálogo: `AuditRecord` não aceita texto livre. Ação nova, erro de
digitação ou tipo de recurso trocado não compilam, e uma ação nova exige também uma linha nesta
tabela. `AuditActionCatalogDocumentTest` compara a tabela com o código nos dois sentidos, e o build
reexecuta esse teste sempre que este documento muda.

<!-- audit-action-catalog:start -->
| Ação | Tipo de recurso | Identificador | Origem | Quando |
|---|---|---|---|---|
| `organization.provisioned` | `organization` | UUID | `ORG-02` | Organização criada; identificador da organização |
| `organization.renamed` | `organization` | UUID | `ORG-03` | Nome da organização alterado pelo OWNER; nunca o nome em si |
| `organization.suspended` | `organization` | UUID | `ORG-04` | Organização suspensa pelo operador da plataforma (runbook); ator é o identificador do operador; `correlation_id` é a referência da mudança |
| `organization.reactivated` | `organization` | UUID | `ORG-04` | Organização reativada pelo operador da plataforma (runbook); mesmo formato da suspensão |
| `membership.role_changed` | `membership` | UUID | `ACC-02` | Papel de um membro trocado; identificador da identidade e os dois papéis |
| `membership.removed` | `membership` | UUID | `ACC-02` | Membro removido; identificador da identidade |
| `invitation.created` | `invitation` | UUID | `ACC-03` | Convite emitido; identificador do convite, nunca o e-mail nem o token |
| `invitation.revoked` | `invitation` | UUID | `ACC-03` | Convite revogado por quem pode emiti-lo |
| `invitation.revoked_on_authority_loss` | `invitation` | UUID | `GOV-33` | Convite pendente revogado porque o emissor perdeu a autoridade; em lote |
| `invitation.accepted` | `invitation` | UUID | `ACC-04` | Convite aceito; o autor é quem aceitou |
| `project.created` | `project` | UUID | `PRJ-01` | Projeto criado dentro da quota; nunca o nome nem a descrição |
| `project.updated` | `project` | UUID | `PRJ-03` | Nome ou descrição alterados; edição sem efeito não grava |
| `project.archived` | `project` | UUID | `PRJ-04` | Projeto arquivado, na transação da vaga devolvida |
| `project.member_assigned` | `project_member` | UUID:UUID | `PRJ-05` | Participante atribuído; par `<projeto>:<identidade>` |
| `project.member_unassigned` | `project_member` | UUID:UUID | `PRJ-05` | Participante removido, também pela saída da organização |
| `task.created` | `task` | UUID | `TSK-02` | Tarefa criada; nunca o título |
| `task.updated` | `task` | UUID | `TSK-03` | Título, descrição ou prazo alterados |
| `task.status_changed` | `task` | UUID | `TSK-03` | Estado alterado, exceto conclusão, cancelamento e reabertura |
| `task.completed` | `task` | UUID | `TSK-03` | Tarefa concluída |
| `task.canceled` | `task` | UUID | `TSK-03` | Tarefa cancelada |
| `task.reopened` | `task` | UUID | `TSK-03` | Tarefa concluída reaberta |
| `task.assigned` | `task` | UUID | `TSK-03` | Responsável definido ou trocado |
| `task.unassigned` | `task` | UUID | `TSK-01`, `TSK-03` | Tarefa sem responsável: saída do projeto ou da organização, rebaixamento a VIEWER ou `PATCH` |
| `payment.created` | `payment` | UUID | `PAY-03` | Contratação iniciada por um OWNER; nunca o valor, o método nem a referência do provedor |
| `payment.declined` | `payment` | UUID | `PAY-03`, `PAY-04` | Cobrança recusada pelo provedor ou pelo banco |
| `payment.canceled` | `payment` | UUID | `PAY-03`, `PAY-04`, `PAY-06` | Cobrança encerrada sem pagamento: está provado que o provedor não a criou, o provedor a encerrou, ou um operador da plataforma verificou no provedor que não foi cobrada ou tratou o único dinheiro que a mantinha em aberto |
| `payment.expired` | `payment` | UUID | `PAY-04` | Cobrança encerrada pelo provedor depois do prazo do Pix |
| `payment.confirmed` | `payment` | UUID | `PAY-04` | Pagamento confirmado depois de o provedor ser consultado; autor `SYSTEM` |
| `payment.divergence_detected` | `payment` | UUID | `PAY-04` | Dinheiro recebido que não corresponde ao que se esperava; uma vez por divergência, autor `SYSTEM` |
| `payment.contradiction_detected` | `payment` | UUID | `PAY-06` | O provedor passou a mostrar recusado ou cancelado um pagamento confirmado aqui; uma vez por contradição que espera por alguém, autor `SYSTEM`; nem o pagamento nem o plano mudam por causa dela |
| `payment.divergence_treated` | `payment` | UUID | `PAY-06` | O operador da plataforma registrou o que foi feito do dinheiro de uma divergência; ator é o identificador do operador; `correlation_id` é a referência da mudança |
| `payment.refund_recorded` | `payment` | UUID | `PAY-06` | O operador registrou a devolução de um pagamento confirmado; mesmo formato |
| `payment.chargeback_recorded` | `payment` | UUID | `PAY-06` | O operador registrou a contestação de um pagamento confirmado; mesmo formato |
| `payment.charge_located` | `payment` | UUID | `PAY-06` | O operador informou qual é a cobrança de um pagamento cuja resposta se perdeu, ou que há algo novo na que ele já conhece; nunca a referência dela; mesmo formato |
| `payment.contradiction_dismissed` | `payment` | UUID | `PAY-06` | O operador conferiu no provedor que o pagamento contradito continua pago; mesmo formato |
| `subscription.activated` | `subscription` | UUID | `PAY-04` | Período do plano PRO iniciado; identificador do período, nunca o do pagamento; autor `SYSTEM` |
| `subscription.expired` | `subscription` | UUID | `PAY-06` | Período do plano PRO encerrado no fim do prazo; identificador do período, nunca o do pagamento; autor `SYSTEM`; gravado uma vez, normalmente até um minuto depois do fim |
| `subscription.suspended` | `subscription` | UUID | `PAY-06` | Período do plano PRO interrompido porque o dinheiro dele saiu; identificador do período, nunca o do pagamento nem o motivo; ator é o identificador do operador |
<!-- audit-action-catalog:end -->

Uma ação gravada nunca é removida nem renomeada: os eventos já armazenados ficariam órfãos.

As ações do tipo `payment` são gravadas e não aparecem na consulta geral (seção 5.1). O que decide é o tipo do
recurso, e não uma lista de ações: um evento de pagamento novo fica de fora sem que alguém precise se lembrar.

### 6.2 Por que só UUIDs

A trilha é imutável: um dado pessoal que entre nela não sai mais. Por isso todo identificador é um
UUID gerado, em minúsculas e na forma canônica, ou um par de UUIDs para a atribuição a um
projeto, que não tem identificador próprio. Nome, e-mail, token, JWT, número de cartão ou documento
e qualquer texto livre ficam de fora pela forma do identificador, não por revisão.

| Barreira | Onde | Recusa |
|---|---|---|
| Catálogo | `AuditAction.requireIdentifier` e os construtores de `AuditRecord` e `AuditRecords` | Formato diferente do da ação; troca de papel sem os dois papéis; papéis em outra ação; troca de papel em lote. A mensagem de erro não repete o valor recusado, que pode ser exatamente o dado sensível, e mensagens chegam aos logs |
| Domínio | `AuditEvent`, com os formatos de `AuditShapes` | Ação, tipo e identificador fora dos formatos fechados |
| Banco | `audit_events_resource_id_identifier` (changeset `audit/audit-events-identifier-shape.sql`) e as constraints do `AUD-01` | Identificador que não seja UUID ou par de UUIDs, mesmo de um caminho que ignore o catálogo. A constraint anterior limitava só os caracteres e ainda aceitava tokens curtos e números de cartão |

### 6.3 Garantias verificadas

| Garantia | Prova |
|---|---|
| Nenhum dado sensível nos eventos | Fluxo HTTP completo com nome de organização, e-mails, token de convite, nome e descrição de projeto e título de tarefa contendo dados pessoais: nenhum desses valores aparece em nenhuma coluna da trilha nem na resposta da consulta (`AuditTrailSecurityIntegrationTest`) |
| Banco recusa identificador sensível | E-mail, token, JWT, número de cartão, nome e UUID em maiúsculas recusados pela constraint, como `nexus_app` (`23514`) |
| Toda trilha gravada segue o catálogo | Varredura de todos os eventos do banco de testes: ação do catálogo, tipo da ação, identificador no formato |
| Imutabilidade | Runtime sem `UPDATE`, `DELETE` e `TRUNCATE`; dono recusado pelo trigger (`AuditTrailIntegrationTest`); verificador de recuperação |
| Isolamento | Runtime não grava para outra organização (`AuditTrailIntegrationTest`), não lê de outra (`AuditTrailQueryIntegrationTest`, verificador de recuperação) |
| Privilégios mínimos | `EffectivePrivilegeInventoryIntegrationTest`: `INSERT` das colunas gravadas, `SELECT` só das exibidas, nunca `correlation_id` |
| Código e documento | `AuditActionCatalogDocumentTest` |

### 6.4 Confirmação dos índices do `AUD-03`

Medição repetida no `AUD-04`, com antes e depois reproduzíveis no mesmo banco: em cada caso, uma
transação do administrador remove os dois índices seletivos, assume `nexus_app` com o tenant
fixado, executa `EXPLAIN (ANALYZE, BUFFERS)` e termina em `ROLLBACK`, que devolve os índices. Mesmos
200 mil eventos do `AUD-03`, melhor de três execuções por caso.

| Caso | Sem os índices seletivos | Com eles | Índice escolhido |
|---|---|---|---|
| Primeira página, sem filtro | 0,16 ms · 54 buffers | 0,15 ms · 54 | `tenant_occurred` nos dois |
| Ação frequente (30 %) | 0,25 ms · 179 | 0,18 ms · 55 | `tenant_occurred` → `tenant_action` |
| Ação rara (10 %) | 0,44 ms · 544 | 0,20 ms · 56 | `tenant_occurred` → `tenant_action` |
| Período de 30 dias + ação rara | 0,42 ms · 481 | 0,26 ms · 53 | `tenant_occurred` → `tenant_action` |
| Um recurso (histórico de um projeto) | 2,68 ms · 546 | 0,11 ms · 5 | `pkey` → `tenant_resource` |
| Ação sem nenhum evento | 2,42 ms · 546 | 0,10 ms · 3 | `pkey` → `tenant_action` |
| Recurso inexistente | 2,76 ms · 546 | 0,11 ms · 3 | `pkey` → `tenant_resource` |

O resultado do `AUD-03` se confirma: sem os índices, um filtro seletivo lê a trilha inteira da
organização (546 buffers); com eles, lê só as linhas que devolve. Custo na escrita, medido da mesma
forma com 10 mil inserções por transação (mediana de seis execuções): 21,0 µs por evento sem os
índices e 27,3 µs com eles, ou seja, +6,3 µs. Uma transação de negócio grava um ou dois eventos.
Ao ser aplicada sobre os 201.149 eventos do banco de laboratório, a constraint nova não recusou
nenhum.
