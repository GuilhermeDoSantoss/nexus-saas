# Criação de projetos com quota transacional (`PRJ-01`, `ENT-02`, `ENT-03`)

> **English summary.** OWNER, ADMIN and MANAGER create projects in their organization within the
> active project limit of the plan in force (FREE 5, PRO 50, read from the plan catalog). One tenant
> transaction locks the organization's usage counter, decides the plan in force, refuses at the
> limit with `409 entitlements.quota_exceeded`, re-checks the caller's membership under a share lock,
> inserts the project and the creator's assignment, advances the counter and records
> `project.created`. Any failure rolls all of it back, so no slot is ever left reserved. Twenty
> concurrent creations for five free slots create exactly five, proven on PostgreSQL with all twenty
> waiting on the same lock. Organizations never wait for each other.

**Estado:** **concluído** (aceito em 2026-12-25; integrado na `main` em `60beaa7`, CI e CodeQL
verdes). Listar, ler e alterar projetos (`PRJ-02`, `PRJ-03`) estão em
[consulta e alteração de projetos](PROJECT_ACCESS.md); arquivar (`PRJ-04`) está em
[arquivamento de projetos](PROJECT_ARCHIVING.md); administrar participantes (`PRJ-05`) em
[participantes de projetos](PROJECT_PARTICIPANTS.md).

## 1. O que o cliente ganha

Uma equipe cria seus projetos na organização em que trabalha, sem planilha. Cada organização tem seu
próprio limite de projetos ativos, conforme o plano, e esse limite nunca é ultrapassado, nem com
várias pessoas criando ao mesmo tempo. Ao atingir o limite, a resposta diz exatamente isso, com um
código estável que o frontend pode explicar. Nada fica pela metade: ou o projeto existe com sua vaga,
seu responsável e seu registro de auditoria, ou nada disso existe.

## 2. Contrato HTTP

`POST /app/api/v1/organizations/{tenantId}/projects`, com sessão e token CSRF.

```http
POST /app/api/v1/organizations/{tenantId}/projects
X-XSRF-TOKEN: …
Content-Type: application/json

{"name": "Site institucional", "description": "Novo site da agência"}
```

```http
201 Created
Location: /app/api/v1/organizations/{tenantId}/projects/{projectId}
ETag: "0"
Cache-Control: no-cache, no-store, max-age=0, must-revalidate

{"id": "…", "name": "Site institucional", "description": "Novo site da agência",
 "status": "ACTIVE", "createdAt": "2026-12-24T10:00:00.123456Z"}
```

| Situação | Resposta |
|---|---|
| Criado | `201`, com `Location`, `ETag` e o corpo acima |
| Nome vazio, longo demais ou com caracteres de controle ou de direção de texto | `400 project.invalid_name` |
| Descrição com mais de 2000 caracteres ou caracteres de controle, exceto quebra de linha | `400 project.invalid_description` |
| Corpo sem `name` | `400 request.validation_failed` |
| Sem sessão (com token CSRF) | `401 auth.authentication_required` |
| Sem token CSRF, ou com token falso (inclusive anônimo) | `403 auth.csrf_rejected` |
| MEMBER ou VIEWER, ou papel perdido durante a requisição | `403 authorization.permission_denied` |
| Organização suspensa | `403 tenant.suspended` |
| Organização inexistente, de outra pessoa, ou associação revogada (antes ou durante a requisição) | `404 tenant.not_found` |
| Limite de projetos ativos do plano atingido | `409 entitlements.quota_exceeded` |
| Contador da organização travado por mais de 5 s, ou banco indisponível | `503`; nada é criado e a requisição pode ser repetida |
| Token de integração (rota do navegador ou da API de integração) | Recusado (`4xx`); a API de integração só lê projetos, nunca cria (`GOV-34`, [API de integração](INTEGRATION_API.md)) |

**O que o corpo não decide.** A organização vem da rota e do resolvedor de tenant; o criador, da
sessão; identificador, status, versão, plano, quota e datas, do servidor. Campos como `tenantId`,
`id`, `status`, `version`, `createdBy` ou `activeProjectLimit` no corpo são ignorados, e um teste
HTTP prova isso.

**`Location` e `ETag`.** O `Location` é o endereço do projeto criado, onde a leitura (`PRJ-02`)
responde com o mesmo corpo e o mesmo `ETag`. O `ETag` é a versão (`"0"` na criação). O corpo de um
projeto é o mesmo para todos que podem lê-lo, então a versão sozinha é um validador forte correto
(`API-04`). Se um campo que varie por quem lê for acrescentado, a tag terá de incluí-lo.

**Idempotência.** A criação **não** é idempotente: dois pedidos iguais criam dois projetos e
consomem duas vagas. Nenhum contrato pede chave de idempotência aqui, e nomes iguais são permitidos.
As alternativas estão na seção 8.

## 3. Fluxo e transação

![Criação de projeto com quota](diagrams/rendered/45-project-creation-with-quota.light.svg)

Visão 45 ([fonte](diagrams/source/45-project-creation-with-quota.mmd), [escuro](diagrams/rendered/45-project-creation-with-quota.dark.svg)).

1. **Antes de qualquer conexão:** matriz de permissões (`PROJECT_CREATE`, papel da resolução) e
   regras de nome e descrição. MEMBER, VIEWER e entrada inválida nunca chegam ao banco.
2. **Uma transação do tenant** (`READ COMMITTED`, `app.tenant_id` definido na mesma conexão):
   1. `entitlements` trava o contador da organização (`select … from usage … for update`, com
      `lock_timeout` de 5 s), lê os períodos de assinatura com os limites do catálogo, decide o plano
      vigente pelo relógio do banco e recusa no limite; havendo vaga, incrementa o contador.
   2. `organizations` trava a associação de quem cria (`for share`) e devolve o papel atual; a matriz
      decide de novo com esse papel (`decideForRole`). Revogada: `404`. Sem permissão: `403`.
   3. O projeto é inserido (`ACTIVE`, versão 0, horário do banco) e quem cria é atribuído a ele.
   4. `project.created` é gravado na auditoria, por último.
3. **Commit:** libera os locks. Qualquer falha antes disso desfaz tudo, inclusive o incremento.

**Por que cada módulo faz a sua parte.** `projects` não conhece limites, planos ou o contador: pede
uma vaga a `entitlements` por um caso de uso (`ReserveProjectSlotUseCase`). Também não lê
associações: pergunta o papel a `organizations` (`LockMembershipRoleUseCase`). Os dois casos de uso
**entram na transação de quem chama e nunca abrem uma**; chamados fora dela, falham antes de tocar o
banco (provado em teste). Assim, uma vaga nunca pode ser confirmada sem o projeto.

## 4. Concorrência

| Aspecto | Decisão |
|---|---|
| Isolamento | `READ COMMITTED`, o padrão do ADR-006, com locks de linha explícitos onde há invariante |
| Mutex da quota | A linha de `usage` da organização, travada com `FOR UPDATE`. Uma transação que esperou relê o valor confirmado pela anterior |
| Invariante protegida | Projetos ativos nunca passam do limite do plano vigente; contador e projetos ativos sempre iguais |
| Ordem de locks sobre linhas existentes | `usage` e depois `memberships`, coerente com a ordem global do ADR-006. Projeto e atribuição são linhas novas, pelas quais ninguém espera |
| Interação com a administração de membros | Ela trava associações com `FOR UPDATE` e nunca o contador, então não forma ciclo com a criação. Um rebaixamento durante a criação espera o commit (provado em teste) |
| Espera | Limitada a 5 s (`lock_timeout` local à transação). Passou disso: `503`, nunca `409` |
| Rollback | Libera o lock e desfaz o incremento; a próxima criação vê o contador anterior |
| Contenção | Por organização. Organizações diferentes travam linhas diferentes e nunca esperam umas pelas outras |
| Sem | Lock global, `synchronized`, contador em memória, Redis, `SERIALIZABLE`, compensação assíncrona |

**Alternativas consideradas.**

| Alternativa | Por que não |
|---|---|
| `UPDATE usage … where active_projects < limite` sem `SELECT … FOR UPDATE` | Correto e uma instrução a menos, mas a decisão sairia do domínio para o SQL e um contador ausente se confundiria com quota esgotada. O ADR-006 descreve o lock explícito |
| `SELECT count(*)` dos projetos ativos em cada criação | Precisa de lock de qualquer forma e lê mais linhas conforme a organização cresce |
| `SERIALIZABLE` | Recusas por conflito de serialização exigiriam repetição pela aplicação, sem ganho sobre um lock numa linha |
| Lock consultivo (`pg_advisory_xact_lock`) | Funciona, mas a linha de `usage` já existe por organização e é o lugar que o ADR-006 nomeia |

**Consequências de mudar.** Tirar o `FOR UPDATE` permite ultrapassar o limite sob concorrência (a
prova dos 20 contra 5 falha). Tirar o `FOR SHARE` da associação deixa um rebaixamento passar entre a
decisão e a escrita (a prova do rebaixamento em voo falha). Inverter a ordem `usage` →
`memberships`, ou travar o contador em outra operação depois de travar associações, abre espaço
para deadlock com a criação.

**Suspensão (`ORG-04`).** A suspensão da organização é verificada na resolução da requisição, não de
novo na transação. O procedimento de suspensão trava só a linha de `tenants`, a última da ordem, e
nenhuma outra, então não forma ciclo com a criação; uma criação que já passou pela resolução pode
terminar, e o contador continua igual aos projetos ativos ([suspensão](ORGANIZATION_SUSPENSION.md),
seção 4).

## 5. Plano vigente e quota

- Os limites vêm só da tabela `plans` (FREE 5, PRO 50, `ENT-01`). Nenhum número está no código.
- Plano vigente (`GOV-15`): um período PRO não suspenso que cubra o instante; senão, a linha FREE
  permanente. Com períodos PRO sobrepostos, vale o que começou por último. O instante é o relógio do
  banco lido depois da trava do contador (`clock_timestamp()`, `ENT-04`), nunca o da aplicação.
- Falha fechada: organização sem contador ou sem a linha FREE é erro interno, nunca criação sem
  limite.
- Acima do limite (PRO vencido com 12 projetos ativos), a criação é recusada e nada existente é
  tocado (FR-ENT-07). Arquivar (`PRJ-04`) libera a vaga na mesma transação, pela mesma linha de
  `usage` e na mesma ordem de locks ([arquivamento](PROJECT_ARCHIVING.md)).
- Downgrade de PRO para FREE: só documentado. As regras de nova contratação e de reativação de
  projeto arquivado dependem do `GOV-14`.
- Nenhuma rota ativa o PRO diretamente: só um pagamento confirmado cria esse período (`PAY-04`,
  [pagamentos](PAYMENTS.md), seção 3), até a homologação do PagBank, apenas com o provedor simulado. Os testes da criação de
  projetos usam períodos PRO gravados pelo superusuário do banco de teste.

## 6. Dados e permissões

| Tabela | Linha | Permissões novas da aplicação (`nexus_app`) |
|---|---|---|
| `projects` | Um projeto; PK `(tenant_id, id)`; FK `(tenant_id, created_by)` → `memberships`; RLS forçado | `INSERT` de `tenant_id`, `id`, `name`, `description`, `created_by`; `SELECT` só das colunas lidas pelo `RETURNING` |
| `project_members` | Uma atribuição; PK `(tenant_id, project_id, identity_id)`; FKs compostas para `projects` e `memberships`; RLS forçado | `INSERT` de `tenant_id`, `project_id`, `identity_id` |
| `usage` | Contador da organização (`ENT-01`) | `SELECT` de `tenant_id`, `active_projects`; `UPDATE` de `active_projects`, `updated_at` |
| `subscriptions` | Períodos de plano (`ENT-01`) | `SELECT` de `tenant_id`, `plan_code`, `status`, `starts_at`, `ends_at` |

Status, versão e datas do projeto são padrões das colunas: a aplicação não pode escolhê-los. Esta
tabela mostra as permissões que a criação trouxe; ler, listar e alterar trouxeram as suas com o
`PRJ-02` e o `PRJ-03` ([consulta e alteração](PROJECT_ACCESS.md), seção 6). Não há `DELETE` em
projetos; o `DELETE` em atribuições veio com o `PRJ-05` ([participantes](PROJECT_PARTICIPANTS.md)). A revogação de uma
associação é uma mudança de status, então o criador de um projeto continua referenciável depois de
sair. Nomes de projeto não são únicos.

**Atribuição do criador.** FR-PRJ-02 pede que um MANAGER que cria um projeto continue a vê-lo; a
leitura (`PRJ-02`) decide a visibilidade por atribuição. Por isso a criação grava a atribuição de
quem cria, de qualquer papel, na mesma transação. Atribuir também OWNER e ADMIN não muda o que eles
veem (veem tudo) e mantém o acesso se o papel deles mudar depois. É uma escolha técnica dentro do
`PRJ-01`, registrada no checklist para confirmação. Administrar participantes é o
[`PRJ-05`](PROJECT_PARTICIPANTS.md).

## 7. Evidências

| Prova | Onde | Resultado |
|---|---|---|
| Regras de nome, descrição, identificador e status inicial | `ProjectRulesTest` | 20 casos |
| Plano vigente e quota | `ProjectQuotaRulesTest` | 8 casos, inclusive PRO vencido, futuro, suspenso e sobreposto |
| Ordem dos passos e recusas antes da transação | `DefaultCreateProjectUseCaseTest`, `DefaultReserveProjectSlotUseCaseTest` | 15 casos, com a matriz real |
| PostgreSQL real, papel de runtime | `ProjectCreationIntegrationTest` | 16 cenários (seção 4 do relatório da entrega) |
| 20 criações para 5 vagas | `ProjectQuotaConcurrencyIntegrationTest` | 5 criadas, 15 recusadas por quota, nenhum outro desfecho; repetido 3 vezes |
| Isolamento entre organizações | `BusinessTablesIsolationIntegrationTest` | Cenário de projetos com RLS, privilégios e FKs compostas |
| HTTP real | `ProjectCreationHttpIntegrationTest` | 7 cenários |
| Medições | Seção 9 | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app` |

## 8. Decisões em aberto

| Tema | Alternativas | Recomendação |
|---|---|---|
| Idempotência da criação | (A) sem chave, como hoje; (B) `Idempotency-Key` opcional, reaproveitando o padrão do provisionamento; (C) obrigatória | (A) agora e (B) quando houver frontend ou integração que repita requisições: protege o duplo clique sem obrigar quem não precisa |
| Atribuição de OWNER e ADMIN criadores | Atribuir todos (implementado) ou só MANAGER | Manter todos: regra única e acesso preservado se o papel mudar |

## 9. Medições

Ver o registro de testes do checklist (`PRJ-01`, `ENT-02`, `ENT-03`). São números de laboratório,
não SLA de produção.
