# Runbooks operacionais

> **Summary (EN):** Index of the operational runbooks of Nexus SaaS. A runbook step is only
> presented as a procedure after it was executed against the running local stack; everything else
> sits in a section named "Não validado em runtime" inside each runbook. The runbooks cover the
> capabilities that exist today (local environment, PostgreSQL, Liquibase, Keycloak, health
> probes, token authentication, payments without an outcome, payments that a person has to settle).
> Runbooks for capabilities that do not exist yet are listed at the end, without procedures.

Regra de origem: `.junie/guidelines_observability.md`, seção 9
([arquivo](../../../.junie/guidelines_observability.md)). Um runbook só é considerado validado
depois de executado em ambiente de teste.

## Como ler

Todo runbook tem as mesmas seções, nesta ordem: Sintoma, Impacto, Diagnóstico, Causas prováveis,
Recuperação, Verificação, Prevenção, Validação em runtime e Não validado em runtime. A exceção é
a [investigação de vazamento de contexto de tenant](tenant-context-leak-investigation.md), que
segue um roteiro de investigação: a contenção e a preservação de evidências vêm antes do
diagnóstico.

- **Validação em runtime** diz a data, a falha injetada, como foi injetada, o que foi observado e
  o tempo de recuperação quando medido. Os tempos são medições de uma execução em um sandbox de
  nuvem; não são metas nem garantias.
- **Não validado em runtime** lista o que não foi exercitado. Nada dessa seção deve ser seguido
  como procedimento.
- Saídas de comando são reais e foram recortadas. Nenhum runbook contém senha, token, segredo ou
  valor do `.env`; variáveis são citadas pelo nome.
- Onde o texto mostra `docker compose up --detach --build --wait` (o comando documentado), a
  validação usou `--no-build` sobre uma imagem construída antes, porque o build no sandbox de
  validação exige argumentos de proxy que o `compose.yaml` não carrega.

Ferramentas usadas nos comandos, além de Docker e Compose: `curl`, `jq` e `python3` no host.

## Índice

| Runbook | Quando usar | Validado em |
|---|---|---|
| [Subida do ambiente local](environment-startup.md) | Subir PostgreSQL, Keycloak, o job de migrations e a aplicação e confirmar que estão saudáveis | 2026-12-20: subida a partir do zero (sem containers, sem volume e sem `.env`) e sobre volume existente; 2026-12-30: com o job de migrations e com a senha da role de runtime errada. O build da imagem pelo Compose (`--build`) não foi exercitado |
| [A aplicação não alcança o PostgreSQL](postgresql-connection-failure.md) | Readiness `503` ou aplicação em ciclo de reinício por banco parado, banco travado ou credencial errada | 2026-12-20 e, para as rotas de negócio, o job de migrations e a verificação do schema, 2026-12-30; saturação real do pool não reproduzida |
| [Falha de migration](migration-failure.md) | O job de migrations (`migrate`, Liquibase) termina com erro, ou a aplicação recusa iniciar sobre um schema atrasado (`GOV-36`) | 2026-12-20, com o Liquibase ainda dentro da aplicação: falha de conexão, credencial da role de migration, checksum divergente, precondição reprovada e lock preso. 2026-12-26, com o job: senha da role de migration errada, schema atrasado, changeset com falha no meio e três jobs concorrentes sobre banco vazio (registro no próprio runbook) |
| [Keycloak indisponível](keycloak-unavailable.md) | Provedor de identidade parado, travado ou reiniciado; `503` na API de integração | 2026-12-20; login de navegador e sessão aberta, 2026-12-30 |
| [Readiness não está `UP`](readiness-failure.md) | `/actuator/health/readiness` responde `503` e é preciso achar o componente | 2026-12-20; recusa por `readinessState` não observada |
| [Diagnóstico de autenticação](authentication-diagnosis.md) | Uma requisição recebe `401`, `403` ou `503` | 2026-12-20; `403 auth.access_denied` e `404 tenant.not_found`, 2026-12-30 |
| [Recuperação do ambiente de desenvolvimento](development-environment-recovery.md) | Ambiente local quebrado: containers, volume, `.env` | 2026-12-20: todos os níveis, inclusive apagar o volume, recriar o `.env` e porta ocupada; troca das portas no `.env` não foi exercitada |
| [Backup e recuperação do PostgreSQL](database-recovery.md) | Perda do banco; restaurar um backup num banco novo sem perder o isolamento | 2026-12-21: exercício completo em laboratório descartável, com 10 recusas, falha no meio desfeita e 3 restaurações adulteradas reprovadas; volume real e PITR não exercitados. Cobre os itens Backup e Restore da lista obrigatória. Reexecutado em 2026-12-26 com a imagem da `main` em `1ca7125`: 29 verificações aprovadas |
| [Suspensão de organização](organization-suspension.md) | Suspender ou reativar uma organização, com motivo e referência (`ORG-04`, `GOV-21`) | Blocos executados por `OrganizationSuspensionIntegrationTest`, pela suíte de autorização e pelo laboratório de recuperação |
| [Vínculo de service principal](service-principal-link.md) | Vincular, revogar ou revincular um client de integração a uma organização (`IAM-05`) | Ver a seção "Validação em runtime" do próprio runbook |
| [Problemas de autorização](authorization-problems.md) | `403` ou `404` numa organização: papel insuficiente, fora do projeto, removido, organização suspensa, integração na rota errada (`ACC-01`, `ISO-06`) | 2026-12-26: `403 authorization.permission_denied` e `404 tenant.not_found` provocados e diagnosticados pelo correlation id, pela membership e pelo estado; recuperação por troca de papel pela API |
| [Falha de quota](quota-failure.md) | `409 entitlements.quota_exceeded` na criação de projeto (`ENT-02`) | 2026-12-26: limite FREE atingido; contador, contagem e plano conferidos; verificação de deriva em todo o banco sem linhas |
| [Vizinho barulhento](noisy-neighbor.md) | Recusas `429` sustentadas, pool saturado ou p95 alto: um chamador acima da sua parte (`SEC-02`, `OBS-02`) | 2026-12-26: laboratório de abuso com o profile de observabilidade, recusas por limite conferidas com a métrica e alerta em `firing`; saturação do pool não reproduzida |
| [Falha da pilha de observabilidade](observability-stack-failure.md) | Um componente do profile parou ou o collector está perdendo telemetria (`OBS-07`) | 2026-12-26: Tempo parado, com o tempo de disparo e de limpeza dos dois alertas medido |
| [Pagamento sem desfecho](payment-without-outcome.md) | Um pagamento em aberto além do prazo, a rotina que consulta o provedor parada, o provedor falhando ou as notificações dele recusadas (`PAY-05`, `PAY-06`) | 2026-12-29: fila trancada por outra sessão, provedor sem responder, provedor de volta e resposta da criação perdida. 2026-12-31: provedor fora do ar em três compras e notificações com a prova de outra credencial. Tudo com o provedor simulado; o provedor real não foi exercitado |
| [Tratamento de pagamentos por um operador](payment-treatment.md) | Dinheiro que não confere, cartão cuja resposta se perdeu, devolução ou contestação de um pagamento confirmado (`PAY-06`) | 2026-12-29: cada bloco executado por `PaymentTreatmentIntegrationTest` no PostgreSQL real e, com login próprio do operador, no laboratório de alertas; o painel do provedor real não foi exercitado |
| [Investigação de vazamento de contexto de tenant](tenant-context-leak-investigation.md) | Suspeita de acesso entre tenants | 2026-12-20: diagnósticos executados no estado saudável e com defeitos provocados no banco; o que ele ainda não cobre está na seção 6 do próprio runbook |

## Por onde começar

| O que se observa | Runbook |
|---|---|
| A porta 8080 não responde | [PostgreSQL](postgresql-connection-failure.md), depois [migration](migration-failure.md) |
| `service "migrate" didn't complete successfully` ou a aplicação parada em `Created` | [Migration](migration-failure.md) |
| Liveness `200` e readiness `503` | [Readiness](readiness-failure.md) |
| `503` com `code` `platform.dependency_unavailable` em `/api/v1/**` | [Keycloak](keycloak-unavailable.md) |
| `401`, ou `403 auth.access_denied`, em `/api/v1/**` | [Autenticação](authentication-diagnosis.md) |
| `403 authorization.permission_denied`, `403 tenant.suspended` ou `404 tenant.not_found` | [Problemas de autorização](authorization-problems.md) |
| `409 entitlements.quota_exceeded` | [Falha de quota](quota-failure.md) |
| `429 request.rate_limited`, alerta `NexusRateLimitRefusals`, `NexusConnectionPoolSaturated` ou `NexusReadLatencyHigh` | [Vizinho barulhento](noisy-neighbor.md) |
| Alerta `NexusMigrationLockHeld` | [Migration](migration-failure.md) |
| Alerta `NexusPaymentDivergenceUntreated` ou `NexusPaymentContradicted`, "paguei duas vezes", ou o provedor mostra uma devolução ou contestação | [Tratamento de pagamentos](payment-treatment.md) |
| Alerta `NexusPaymentReconciliationStopped`, `NexusPaymentChecksFailing`, `NexusPaymentWithoutOutcome`, `NexusPaymentProviderFailing` ou `NexusPaymentNotificationsRefused`, "paguei e o plano não mudou", ou `409 payment.in_progress` que não passa | [Pagamento sem desfecho](payment-without-outcome.md) |
| Alerta `NexusObservabilityTargetDown` ou `NexusTelemetryDataLost`, ou painéis vazios | [Pilha de observabilidade](observability-stack-failure.md) |
| Nada funciona depois de mexer no `.env` | [Recuperação do ambiente](development-environment-recovery.md) |
| `docker compose` termina com `required variable ... is missing a value` ou `address already in use` | [Recuperação do ambiente](development-environment-recovery.md) |

## Runbooks ainda não escritos

Itens da lista obrigatória de `.junie/guidelines_observability.md`, seção 9, cuja capacidade ainda
não existe no sistema. Não há procedimento para eles: escrever um agora seria inventar operação
que não pode ser validada. Cada um entra junto com a capacidade de que depende; os
identificadores são do [checklist do projeto](../../PROJECT_CHECKLIST.md).

| Runbook pendente | Depende de |
|---|---|
| Webhook indisponível | Webhooks de integração (`WHK`, P1). As notificações do provedor de pagamento estão em [pagamento sem desfecho](payment-without-outcome.md), passo 4 |
| Redis indisponível | Cache Redis tenant-scoped (`CCH`, P1) |
| RabbitMQ indisponível | Transactional Outbox e mensageria (`MSG`, P1) |
| Backlog elevado | Transactional Outbox e mensageria (`MSG`, P1) |
| DLQ | Transactional Outbox e mensageria (`MSG`, P1) |
| Rollback e recuperação | Upgrade de migrations em CI e processo de release (`REL-04`) |

Da mesma lista, já cobertos: falha do PostgreSQL, falha de migration, pagamento não confirmado e
suspeita de vazamento cross-tenant (este último em runbook próprio, entregue com o contexto de tenant
por transação).
