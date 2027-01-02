# Runbook: vizinho barulhento (um chamador consumindo mais que a sua parte)

> **Summary (EN):** One caller (an address, a person or an integration client) sends far more than
> its share. The application already contains it: every caller has its own rate limit (SEC-02),
> requests above it answer `429` before any database work, and the pool of 8 connections and the
> 8 s statement ceiling bound what is left. This runbook finds who is limited and by which limit
> (the per-limit refusal metric never names the caller), confirms that the other organizations are
> unaffected, and decides between doing nothing, waiting, and escalating. Validated on 2026-12-26
> against the Compose environment with the observability profile, by the HTTP abuse laboratory.

Relacionados: [limitação de taxa](../../security/RATE_LIMITING.md) (limites e justificativas),
[observabilidade](../OBSERVABILITY.md) (onde ver cada sinal), [a aplicação não alcança o
PostgreSQL](postgresql-connection-failure.md) (se o problema for o banco, e não a carga).

## Sintoma

Qualquer um destes, vindos dos alertas do profile `observability`:

- `NexusRateLimitRefusals`: recusas `429` sustentadas por um limite (rótulo `limit`);
- `NexusConnectionPoolSaturated`: requisições esperando conexão do banco por 2 minutos;
- `NexusReadLatencyHigh`: p95 das leituras acima de 200 ms por 10 minutos;
- clientes reclamando de `429 request.rate_limited`, com `Retry-After`.

## Impacto

Quem está acima do próprio orçamento recebe `429` e espera os segundos de `Retry-After`. Os demais
chamadores não são afetados: cada um tem o seu orçamento, e a chave nunca é a organização. Se o
pool saturar mesmo assim (muitos chamadores dentro dos limites ao mesmo tempo), todos sentem
latência, e requisições que esperam mais de 3 s por uma conexão respondem `503`.

## Diagnóstico

### 1. Qual limite está recusando

No Grafana, painel **Nexus — Recusas e abuso**, "Limitação de taxa por limite". Ou no Prometheus:

```bash
curl -sS 'http://127.0.0.1:9090/api/v1/query' \
  --data-urlencode 'query=sum by (limit) (rate(nexus_rate_limit_refused_total[5m]))'
```

| `limit` | O que significa | Chave contada |
|---|---|---|
| `client-address` | Um endereço passou de 100 req/s, antes de autenticar (inclui tokens forjados em massa) | Endereço |
| `anonymous` | Requisições sem chamador autenticado acima de 2/s | Endereço |
| `sign-in` | Inícios de login acima de 30/min | Endereço |
| `person` | Uma pessoa acima de 20 req/s | Issuer e subject |
| `service-principal` | Um cliente de integração acima de 50 req/s | Issuer e subject |
| `organization-creation`, `invitation-creation`, `invitation-acceptance`, `payment-creation`, `card-authentication` | Fluxo sensível acima do seu limite. Em `payment-creation`, desconfiar de teste de cartões: comparar com as recusas do provedor (`nexus_payments_provider_requests_seconds_count{outcome="declined"}`) | Pessoa |

### 2. Quem é o chamador

A métrica **não** identifica o chamador, de propósito (sem rótulo de alta cardinalidade). A recusa
fica no log com o correlation id, e o trace da requisição recusada mostra a rota:

```bash
docker compose logs app --since 10m | grep 'code=request.rate_limited' | tail -3
```

Para uma integração, o service principal aparece nos traces das requisições admitidas (rota
`/api/v1/...`). Para uma pessoa, o correlation id que ela informar leva ao trace no Tempo (busca
por `nexus.correlation_id`).

### 3. Os outros chamadores estão bem?

Painel **Nexus — Saúde e RED por rota**: taxa, erros 5xx e p95. Se o p95 e os 5xx estão normais,
a contenção funcionou e não há o que fazer além de entender o chamador. Painel **Nexus — Banco,
pool e JVM**: "Esperando conexão" deve estar em zero.

## Causas prováveis

1. Integração com laço sem espera, ou repetindo sem respeitar `Retry-After`.
2. Script ou teste de carga apontado para o ambiente.
3. Ataque de força bruta ou enxurrada de tokens forjados (`client-address`).
4. Muitas pessoas atrás do mesmo endereço (NAT) no limite por endereço (`client-address`, `sign-in`).
5. Carga legítima acima das hipóteses dos limites (recalibrar com o `VAL-02`).

## Recuperação

1. **Mitigação imediata:** nenhuma ação é necessária para conter. O limite já recusa o excesso
   antes do banco. Não aumente limites durante o incidente sem entender a causa.
2. Integração mal comportada: avise o cliente que trate `429` esperando `Retry-After`, com espera
   exponencial e jitter. Se necessário, desative o vínculo do service principal
   ([vínculo de service principal](service-principal-link.md)).
3. Enxurrada de um endereço: bloqueie-o na borda de rede (proxy ou firewall), fora da aplicação.
4. NAT legítimo: configure os cabeçalhos encaminhados com o proxy confiável, para que o endereço
   real do cliente seja a chave ([limitação de taxa](../../security/RATE_LIMITING.md), seção 1).
5. Carga legítima acima do limite: ajuste o valor em `application.yaml` (`nexus.rate-limit.*`),
   com justificativa e PR, e reinicie a aplicação.

## Verificação

- A taxa de recusas do limite volta a zero depois que o chamador para ou se ajusta.
- `NexusRateLimitRefusals` deixa de disparar (sem recusas por 1 minuto acima de 1/s).
- p95, 5xx e conexões pendentes normais nos painéis de saúde e de banco.

## Prevenção

- Revisar, depois do incidente, se o limite atingido é adequado ao uso real (painéis e `VAL-02`).
- Garantir que todo integrador tem no guia de integração o tratamento de `429`
  ([guia de integração](../../fde/SOLUTION_DESIGN.md)).
- Contadores ficam em memória da instância e zeram no reinício: um reinício não é mitigação, e
  com várias instâncias o limite efetivo se multiplica (ADR-019).

## Validação em runtime

**2026-12-26**, Compose com o profile `observability`, limites de produção, laboratório
`scripts/http-abuse-protection-demo.sh` (taxa controlada, para que só o limite testado possa
recusar). Recusas por limite lidas no Prometheus antes e depois da execução:

| Cenário do laboratório | Recusas no laboratório | Aumento de `nexus_rate_limit_refused_total` |
|---|---|---|
| Pessoa, 600 requisições a 60/s | 103 | `person` +103 |
| Service principal, 1.200 a 90/s | 215 | `service-principal` +215 |
| Probes anônimos, 150 a 50/s | 84 | `anonymous` +84 |
| 40 inícios de login seguidos | 1 | `sign-in` +1 |
| 1.500 tokens forjados em paralelo | 1.082 | `client-address` +1.082 |

O alerta `NexusRateLimitRefusals` passou a `firing` com `limit="client-address"`. Durante toda a
execução, outra pessoa foi atendida normalmente (verificação do laboratório) e a aplicação
continuou saudável.

**Achado da validação:** numa primeira versão do laboratório, sem controle de taxa, todas as
recusas vinham do limite por endereço, cobrado antes da autenticação. A verificação "a pessoa é
limitada pela própria identidade" passava pelo motivo errado. Só a métrica por limite revelou isso;
o laboratório passou a controlar a taxa de cada enxurrada.

## Não validado em runtime

- Saturação do pool provocada por muitos chamadores dentro dos limites. O alerta
  `NexusConnectionPoolSaturated` foi validado com outra causa, uma tabela trancada por outra sessão
  (`scripts/observability-alerts-demo.sh`); no `VAL-02`, a 50 req/s, o pool não saturou.
- Bloqueio na borda de rede e configuração de proxy confiável: não existe proxy no ambiente do P0.
