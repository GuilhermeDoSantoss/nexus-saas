# Runbook: problemas de autorização (`403` e `404` numa organização)

> **Summary (EN):** A person says they cannot see or do something in an organization. Four answers
> cover every case:
> - `404 tenant.not_found`: no active membership, which also hides whether the organization exists;
> - `403 tenant.suspended`: the organization is suspended;
> - `403 authorization.permission_denied`: the role does not allow the action;
> - `403 tenant.service_principal_not_linked`: an integration token sent to a route for people.
>
> This runbook goes from the correlation id the person received to the log line, the membership and
> the organization status, and recovers through the product (role change, invitation, reactivation),
> never by editing tables. Validated on 2026-12-26 against the Compose environment with the
> observability profile.

Relacionados:

- [autorização por papel](../../architecture/AUTHORIZATION.md): matriz de permissões;
- [catálogo de erros](../../api/ERROR_CATALOG.md): os códigos abaixo;
- [suspensão de organização](organization-suspension.md);
- [diagnóstico de autenticação](authentication-diagnosis.md): quando a resposta é `401`;
- [vazamento de contexto de tenant](tenant-context-leak-investigation.md): quando alguém **vê** o que não devia.

## Sintoma

Uma pessoa, ou um sistema integrado, recebe uma destas respostas numa rota de organização:

| Resposta | Significado | Para quem |
|---|---|---|
| `404 tenant.not_found` | Sem membership ativa: nunca foi membro, foi removido, a organização não existe ou é de outra pessoa. Os quatro casos respondem igual de propósito, para não revelar quais organizações existem | Qualquer pessoa |
| `403 tenant.suspended` | É membro ativo, mas a organização está suspensa: toda operação de negócio é negada | Só membros ativos |
| `403 authorization.permission_denied` | É membro ativo de organização ativa, mas o papel não permite a ação, ou só a permite num recurso a que a pessoa não está ligada (um projeto de que não participa) | Membros |
| `403 tenant.service_principal_not_linked` | Um token de integração chegou a uma rota feita para pessoas | Integrações |

Sinal agregado no Grafana, painel **Nexus — Recusas e abuso**, "Autorização e tenant recusados",
ou no Prometheus:

```bash
curl -sS 'http://127.0.0.1:9090/api/v1/query' --data-urlencode \
  'query=sum by (code) (increase(nexus_http_problems_total{code=~"authorization\\..*|tenant\\..*"}[10m]))'
```

A métrica chega em cerca de 30 s: a aplicação envia a cada 15 s e o Prometheus coleta a cada 15 s.
Um pico isolado de `tenant.not_found` costuma ser um laboratório ou um link antigo; um aumento
contínuo para uma rota merece o diagnóstico abaixo.

## Impacto

Só quem recebe a recusa é afetado: a decisão é por pessoa e por organização. Nenhuma recusa altera
dados.

## Diagnóstico

### 1. A resposta e o correlation id

Peça à pessoa o `correlationId` do corpo da resposta (ou do cabeçalho `X-Correlation-Id`) e a ação
que tentou. A linha de log da recusa tem o código, o método e a rota, sem identificador nenhum:

```bash
docker compose logs app --since 1h | grep '<correlationId>' | grep -o '"message":"HTTP problem[^"]*"'
```

`403` é registrado em `WARN` e `404` em `INFO`. Um `401` não aparece aqui: fica em `DEBUG` e é
achado pelo trace ([observabilidade](../OBSERVABILITY.md)).

### 2. A membership de quem chama

O identificador da identidade aparece para a própria pessoa em `GET /app/api/v1/session`
(`identityId`). Com ele e o identificador da organização da rota, como administrador do banco e
**só leitura**:

```bash
docker compose exec -T postgres psql -U postgres -d nexus -At -c \
  "select role, status from memberships where tenant_id = '<tenantId>' and identity_id = '<identityId>'"
```

| Resultado | Explica |
|---|---|
| Nenhuma linha | `404 tenant.not_found`: nunca foi membro |
| `...|REVOKED` | `404 tenant.not_found`: foi removido |
| `MANAGER`, `MEMBER` ou `VIEWER` com `ACTIVE` | `403 authorization.permission_denied` se a ação pede papel maior. Conferir a [matriz](../../architecture/AUTHORIZATION.md) |
| Os mesmos papéis numa ação de projeto | Também conferir se participa do projeto, porque esses papéis só valem nos projetos de que participam: `select 1 from project_members where tenant_id = '<tenantId>' and project_id = '<projectId>' and identity_id = '<identityId>'` |

### 3. O estado da organização

```bash
docker compose exec -T postgres psql -U postgres -d nexus -At -c \
  "select status, suspended_at from tenants where id = '<tenantId>'"
```

`SUSPENDED` explica o `403 tenant.suspended`. Motivo e histórico ficam com o operador, no
[runbook de suspensão](organization-suspension.md).

## Causas prováveis

1. **O papel não permite a ação.** É o comportamento correto. Exemplo: VIEWER criando projeto.
2. **A pessoa foi removida, ou nunca aceitou o convite.** Membership `REVOKED` ou ausente.
3. **Fora do projeto.** A ação é permitida ao papel (MANAGER, MEMBER ou VIEWER), mas só nos projetos
   de que a pessoa participa.
4. **Organização suspensa.**
5. **Integração na rota errada.** Um token de integração só vale nas rotas `/api/v1/...` do catálogo
   de integração ([API de integração](../../architecture/INTEGRATION_API.md)).

## Recuperação

Sempre pelo produto, nunca editando `memberships`, `project_members` ou `tenants` à mão: a mudança
direta pula a auditoria, as regras de concessão (ADMIN nunca concede OWNER) e os locks.

| Causa | Quem resolve | Como |
|---|---|---|
| Papel insuficiente, e a pessoa deveria ter mais | OWNER ou ADMIN da organização | `PATCH /app/api/v1/organizations/{tenantId}/members/{identityId}` com o novo papel ([administração de membros](../../architecture/MEMBER_ADMINISTRATION.md)) |
| Removida ou nunca entrou | OWNER ou ADMIN | Novo convite ([convites](../../architecture/INVITATIONS.md)) |
| Fora do projeto | OWNER, ADMIN ou MANAGER participante do projeto | `PUT .../projects/{projectId}/members/{identityId}` |
| Organização suspensa | Operador da plataforma | [Reativação](organization-suspension.md), com motivo registrado |
| Integração na rota errada | Quem integra | Usar a rota de integração com o escopo certo |

## Verificação

A mesma ação, repetida pela pessoa, responde `2xx`. O evento de auditoria da mudança aparece no
histórico da organização (`GET /app/api/v1/organizations/{tenantId}/audit`, OWNER e ADMIN).

## Prevenção

- A recusa certa é o produto funcionando: não "abra" papéis para silenciar reclamações.
- Ao remover alguém, confira os convites pendentes que essa pessoa enviou: eles são revogados junto
  quando ela perde a autoridade de convidar (`GOV-33`).

## Validação em runtime

2026-12-26, Compose com o profile `observability`, `main` em `1ca7125`:

1. Ana criou uma organização e convidou Bruno como VIEWER; Bruno aceitou (`200`).
2. Bruno tentou criar um projeto: `403 authorization.permission_denied`. Carla, de fora, leu a
   organização: `404 tenant.not_found`.
3. Passo 1: as duas linhas de log achadas pelo correlation id, com código e rota (`route=.../projects`
   e `route=.../organizations/{tenantId}`).
4. Passo 2: `VIEWER|ACTIVE` para Bruno. Passo 3: `ACTIVE`.
5. Métrica: `authorization.permission_denied` e `tenant.not_found` no `nexus_http_problems_total`.
6. Recuperação: Ana promoveu Bruno a MEMBER pela API (`200`).

## Não validado em runtime

- `403 tenant.service_principal_not_linked` e `403 tenant.suspended` não foram reproduzidos neste
  exercício. Os dois estão provados pelos testes de integração e pelos laboratórios de vínculo de
  service principal e de suspensão.
