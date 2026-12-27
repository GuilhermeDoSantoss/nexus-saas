# ADR-009 — Cache Redis tenant-scoped

- **Status:** Aceito em 2026-12-27 pelo responsável, com condição: o Redis só entra depois do P0 e
  com necessidade demonstrada por medição, e nunca como autoridade de autorização, quota ou
  confirmação financeira
- **Data:** 2026-12-20
- **Capacidades afetadas:** otimização de leitura
- **Prioridade:** P1

## Contexto

Cache em sistema multi-tenant é uma fonte clássica de vazamento (chave sem tenant) e de decisão
errada (dado obsoleto usado para autorizar). Ao mesmo tempo, algumas leituras repetidas podem se
beneficiar de cache. Não há, hoje, nenhuma medição que comprove a necessidade.

## Decisão

1. **Cache só entra com evidência.** Cada entrada de cache é precedida de medição que mostre o
   problema e seguida de medição que mostre o ganho. Sem número, sem cache.
2. **Redis nunca é autoridade.** Autorização, membership vigente, confirmação financeira e quota
   efetiva são sempre lidas do PostgreSQL.
3. **Chaves sempre tenant-scoped**, construídas por um único componente:
   `nexus:{env}:t:{tenantId}:{domínio}:{id}:v{n}`. Nenhuma chave é montada manualmente.
4. **TTL obrigatório** em toda chave; invalidação explícita após o commit da transação que altera
   o dado.
5. **Falha aberta para leitura, nunca para decisão.** Redis indisponível → leitura direta do
   banco, com métrica e log. Nenhuma requisição falha por causa do cache.
6. **Serialização segura**: JSON com tipos explícitos; desserialização polimórfica e
   serialização nativa de Java são proibidas.
7. **Memória limitada** (`maxmemory` + política de evicção) e métricas de hit/miss sem label de
   tenant.
8. Cliente Lettuce, conforme a stack.

Candidatos iniciais (a validar com medição): catálogo de planos (global, imutável em runtime) e
dados agregados do dashboard.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Cache em memória do processo (Caffeine) | Sem serviço extra; ótimo em 4 GB | Invalidação entre instâncias inexistente | Válida para dados imutáveis; avaliar antes de Redis em cada caso |
| Cachear decisão de autorização | Menos consultas por requisição | Acesso após revogação | Proibido |
| Otimizar consulta e índice, sem cache | Sem dado obsoleto | Limite de ganho | **Primeira opção sempre**: cache só depois |

## Consequências

- Positivas: nenhuma decisão de segurança depende de dado obsoleto; indisponibilidade do Redis
  degrada latência, não correção.
- Negativas: o ganho é limitado a leituras não críticas; cada entrada de cache adiciona caminho
  de invalidação a testar.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Chave sem `tenantId` | Tenant A lê dado de B | Teste de isolamento de cache A/B; construtor único de chaves |
| Invalidar antes do commit | Cache repovoado com valor antigo | Teste de invalidação com leitura concorrente |
| Usar cache para membership | Acesso após revogação | Teste de revogação de acesso |
| Falhar a requisição quando o Redis cai | Indisponibilidade por componente opcional | Teste com Redis indisponível |

## Itens não verificados

- Benefício real de qualquer cache: inexistente até haver medição.
