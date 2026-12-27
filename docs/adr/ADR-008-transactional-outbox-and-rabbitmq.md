# ADR-008 — Transactional Outbox e RabbitMQ

- **Status:** Aceito em 2026-12-27 pelo responsável como direção do processamento assíncrono.
  A implementação só começa depois de o P0 ser validado e aceito
- **Data:** 2026-12-20
- **Capacidades afetadas:** Transactional Outbox, Workers assíncronos, Webhooks de integração,
  Importação CSV
- **Prioridade:** P1

## Contexto

Capacidades P1 (webhooks de saída, importação CSV, notificações) precisam reagir a fatos de
negócio sem alongar a transação original e sem perder eventos quando o broker estiver fora. Gravar
no banco e publicar no broker em dois passos independentes (dual write) perde ou inventa eventos
em caso de falha entre eles.

## Decisão

`PostgreSQL Outbox → Relay → RabbitMQ → Worker`, com entrega **at-least-once** e consumidores
idempotentes. Não se promete exactly-once.

1. **Outbox** — o evento é inserido em `outbox_events` **na mesma transação** da operação de
   negócio. Campos: `event_id` (único), `event_type`, `schema_version`, `tenant_id`,
   `correlation_id`, `causation_id`, `occurred_at`, `payload`, status de publicação, tentativas,
   próxima tentativa.
2. **Relay** — lê pendentes com `FOR UPDATE SKIP LOCKED`, publica com publisher confirms e marca
   como publicado somente após a confirmação do broker. Falha → nova tentativa com backoff.
   Publicação duplicada é possível e esperada.
3. **Consumers** — validam envelope e versão do schema, estabelecem o contexto do tenant a partir
   do envelope **e** o revalidam contra o banco, deduplicam por `event_id` em `processed_events`
   na mesma transação do efeito, e só então confirmam (ack manual).
4. **Falhas** — retries limitados com backoff; esgotados, a mensagem vai para a Dead Letter
   Queue. Replay é uma operação autorizada, auditada e idempotente.
5. **Worker** — mesmo artefato, executado com profile próprio. Relay e consumers não rodam no
   processo web por padrão.
6. **Payload mínimo** — identificadores e dados necessários; nada de secrets, tokens ou dados de
   cartão.

O relay precisa ler a outbox de todos os tenants. Esse acesso segue o mesmo padrão do ADR-002:
caminho restrito e dedicado, sem `BYPASSRLS`, limitado à tabela de outbox.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Publicar direto no broker dentro do use case | Simples | Dual write: evento perdido ou fantasma | Inconsistência inaceitável |
| Kafka | Log durável, replay nativo | Proibido pela stack; operação pesada para o porte | Fora da stack |
| Change Data Capture (Debezium) | Sem polling | Mais um componente e mais memória | Desproporcional |
| `LISTEN/NOTIFY` do PostgreSQL | Sem broker | Sem durabilidade nem DLQ | Não atende retry e replay |
| `@Async` / eventos em memória | Sem infraestrutura | Perde eventos em restart | Sem garantia de entrega |

## Consequências

- Positivas: nenhum evento perdido em falha do broker; efeitos assíncronos desacoplados da
  latência da requisição; replay controlado.
- Negativas: latência de entrega igual ao intervalo de polling; tabela de outbox exige limpeza;
  todo consumidor precisa ser idempotente; mais dois serviços no ambiente (profile `integration` do Compose).
- Ordenação global não é garantida. Consumidores que dependam de ordem devem tratá-la por
  agregado (versão) ou tolerar reordenação.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Inserir na outbox em transação separada | Evento sem operação, ou operação sem evento | Teste com falha injetada após a operação |
| Marcar como publicado antes do confirm | Evento perdido se o broker cair | Teste com broker indisponível |
| Ack antes de persistir o efeito | Evento perdido em falha do consumer | Teste de falha antes da confirmação |
| Remover a deduplicação | Efeito duplicado em redelivery | Teste de evento duplicado |
| Confiar no `tenant_id` do envelope sem revalidar | Evento forjado ou corrompido atinge outro tenant | Teste de isolamento tenant-scoped |

## Itens não verificados

- Tipo de fila (quorum × classic) e topologia de exchanges no RabbitMQ 4.4: definir na
  implementação, com a documentação da versão.
- Intervalo de polling e tamanho de lote: a medir.
