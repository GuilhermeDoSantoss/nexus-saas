# Runbook: falha de quota (`409 entitlements.quota_exceeded`)

> **Summary (EN):** Creating a project answers `409 entitlements.quota_exceeded`: the organization
> already has as many active projects as its effective plan allows (FREE 5, PRO 50). That is
> almost always the product working. This runbook confirms it by comparing three facts from the
> database:
> - the usage counter;
> - the active projects actually counted;
> - the limit of the effective plan.
>
> A counter that drifted from the projects would be a defect, and the database-wide check below
> finds it. Recovery is archiving projects or a paid plan, never editing the counter. Validated on
> 2026-12-26 against the Compose environment with the observability profile.

Relacionados:

- [criação de projetos e quota](../../architecture/PROJECTS.md);
- [catálogo de erros](../../api/ERROR_CATALOG.md);
- [problemas de autorização](authorization-problems.md): se a resposta for `403`;
- [vizinho barulhento](noisy-neighbor.md): se a resposta for `503`, por espera de lock.

## Sintoma

- `POST /app/api/v1/organizations/{tenantId}/projects` responde `409 entitlements.quota_exceeded`.
  O `detail` é constante, sem plano nem preço, e nada foi criado.
- No Grafana, painel **Nexus — Recusas e abuso**, "Quota esgotada". Ou no Prometheus:

  ```bash
  curl -sS 'http://127.0.0.1:9090/api/v1/query' --data-urlencode \
    'query=sum(increase(nexus_http_problems_total{code="entitlements.quota_exceeded"}[1h]))'
  ```

  A métrica chega em cerca de 30 s (envio a cada 15 s, coleta a cada 15 s).

Não é quota:

- `503 platform.dependency_unavailable` na criação: espera de lock além do limite ou banco
  indisponível;
- `403`: papel.

## Impacto

Só a organização no limite deixa de criar projetos. Projetos existentes, tarefas e as demais
organizações seguem normais.

## Diagnóstico

Como administrador do banco e **só leitura**, com o identificador da organização da rota.

### 1. Contador e projetos ativos

```bash
docker compose exec -T postgres psql -U postgres -d nexus -At -c \
  "select u.active_projects, (select count(*) from projects p where p.tenant_id = u.tenant_id and p.status = 'ACTIVE')
     from usage u where u.tenant_id = '<tenantId>'"
```

Os dois números precisam ser iguais. O contador é atualizado na mesma transação que cria ou arquiva
o projeto, sob lock (ADR-006).

### 2. Plano vigente e limite

```bash
docker compose exec -T postgres psql -U postgres -d nexus -At -c \
  "select s.plan_code, pl.active_project_limit from subscriptions s join plans pl on pl.code = s.plan_code
    where s.tenant_id = '<tenantId>' and s.status = 'ACTIVE' and s.starts_at <= now()
      and (s.ends_at is null or s.ends_at > now())
    order by (s.plan_code = 'PRO') desc limit 1"
```

Um PRO ativo e dentro da vigência prevalece; senão vale o FREE, que toda organização tem. O mesmo
resultado aparece para qualquer membro em `GET /app/api/v1/organizations/{tenantId}/usage`.

### 3. Deriva do contador em todo o banco

```bash
docker compose exec -T postgres psql -U postgres -d nexus -At -c \
  "select u.tenant_id from usage u
    where u.active_projects <> (select count(*) from projects p where p.tenant_id = u.tenant_id and p.status = 'ACTIVE')"
```

Precisa devolver **nenhuma linha**.

## Causas prováveis

1. **Limite atingido de verdade.** Contador igual à contagem e igual ao limite do plano. É o caso
   normal.
2. **PRO venceu.** O plano vigente voltou a ser FREE, e a organização tem mais de 5 projetos
   ativos: nada é arquivado sozinho, mas novos projetos são recusados.
3. **Deriva do contador.** Um número diferente da contagem é defeito, nunca uso normal.

## Recuperação

| Causa | Quem resolve | Como |
|---|---|---|
| Limite atingido | OWNER, ADMIN ou MANAGER participante do projeto | Arquivar projetos concluídos (`DELETE .../projects/{projectId}` com `If-Match`, `PRJ-04`): o arquivamento libera a vaga na mesma transação |
| Precisa de mais projetos | OWNER | Plano PRO, que só um pagamento confirmado ativa, de propósito. Hoje a contratação existe só pela API (`POST .../payments`), com o provedor simulado ou com o Pix no sandbox do PagBank, e nenhum dos dois move dinheiro; a página de checkout ainda não existe ([pagamentos](../../architecture/PAYMENTS.md)) |
| Deriva do contador | Engenharia | Tratar como incidente: preservar o estado (backup, [recuperação do banco](database-recovery.md)), abrir um item no checklist, corrigir por changeset revisado. **Nunca** `update usage` à mão: o contador é a autoridade da quota, e uma correção sem causa conhecida esconde o defeito |

## Verificação

Depois de arquivar, os passos 1 e 2 mostram o contador abaixo do limite, e a criação responde `201`.
O passo 3 continua sem linhas.

## Prevenção

O contador nunca é escrito fora das transações de criação e arquivamento, e a quota concorrente é
provada por teste (20 criações simultâneas sobre 5 vagas, `ENT-02`). O passo 3 pode ser repetido
depois de cada restauração de backup.

## Validação em runtime

2026-12-26, Compose com o profile `observability`, `main` em `1ca7125`:

1. Ana criou uma organização FREE e 5 projetos.
2. O sexto respondeu `409 entitlements.quota_exceeded`, e a linha de log foi achada pelo correlation
   id (`route=.../projects`).
3. Passo 1: `5|5`. Passo 2: `FREE|5`. Passo 3: nenhuma linha em todo o banco, depois de todos os
   laboratórios e de três execuções de carga.
4. Contador no Prometheus: `nexus_http_problems_total{code="entitlements.quota_exceeded"}`
   presente. A primeira consulta, feita antes da coleta, ainda não mostrava o evento; por isso o
   aviso dos 30 s.

## Não validado em runtime

- **Vencimento do PRO com projetos acima do FREE:** não foi provocado neste exercício. A volta ao limite de 5 no
  instante em que o período acaba é provada em PostgreSQL real (`PlanValidityIntegrationTest`). Para saber quando foi,
  a auditoria da organização mostra `subscription.expired`, normalmente até um minuto depois do fim.
- **Deriva do contador:** não foi provocada. Exigiria escrever no contador fora do produto, que é
  exatamente o que o runbook proíbe.
