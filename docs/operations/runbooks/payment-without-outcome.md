# Runbook: pagamento sem desfecho (e reconciliação parada)

> **Summary (EN):** A payment has been open for longer than it should, or the routine that asks the
> provider about open payments has stopped (`PAY-06`). Both keep an organization from buying, and
> the second may leave paid money unnoticed. Start with the routine: while it is stopped, nothing
> else resolves by itself. Then list the open payments (read-only), tell the cause by whether the
> payment has a charge reference, and act on the cause. **A payment is never changed by SQL**, and a
> card is never given up because time passed: it may have been charged. A card without a charge
> reference, and money that did not fit, are settled by an operator of payments with the
> [treatment runbook](payment-treatment.md), never here.
> Validated on 2026-12-29 against the Compose environment, with the simulated provider.

Relacionados: [tratar um pagamento](payment-treatment.md) (o que uma pessoa pode registrar),
[pagamentos](../../architecture/PAYMENTS.md) (seção 4, a reconciliação),
[ADR-007](../../adr/ADR-007-payment-integration-strategy.md) (seção 3, resposta perdida),
[observabilidade](../OBSERVABILITY.md) (onde ver cada sinal), [a aplicação não alcança o
PostgreSQL](postgresql-connection-failure.md) (se o problema for o banco inteiro).

## Sintoma

| Alerta | O que diz |
|---|---|
| `NexusPaymentReconciliationStopped` (crítico) | Nenhuma rodada da reconciliação terminou em 10 minutos, com a aplicação no ar há mais que isso |
| `NexusPaymentWithoutOutcome` (atenção) | Há pagamento sem desfecho 15 minutos depois da validade do Pix, ou da criação do cartão |
| `NexusPaymentChecksFailing` (atenção) | Duas consultas ou mais, em três horas, terminaram em erro nosso: a resposta do provedor não pôde ser lida ou aplicada |

`NexusPaymentDivergenceUntreated` é de outro runbook: [tratar um pagamento](payment-treatment.md).

Sem o profile `observability`, o sinal é o cliente: "paguei e o plano não mudou", ou "não consigo contratar,
diz que já existe uma contratação em andamento".

## Impacto

- **A organização não consegue contratar** enquanto o pagamento estiver em aberto: só existe uma contratação em
  aberto por organização.
- **O cliente pode ter pago sem receber o PRO.** O dinheiro não se perde: a confirmação só está atrasada.
- Com a rotina parada, isso vale para **todas** as organizações, e um Pix não pago também deixa de liberar a sua.
- **Com `payment_checks` trancada por outra sessão, nenhuma organização contrata:** o pagamento nasce junto com a sua
  consulta. A pessoa recebe `503` depois de 5 segundos, e nada é gravado nem cobrado. Consultar um pagamento em
  aberto responde certo, mas demora 8 segundos.
- Projetos, tarefas, membros e login não são afetados.

## Diagnóstico

### 1. A rotina está rodando?

Comece por aqui, mesmo que só o alerta do pagamento tenha disparado. No Prometheus:

```bash
curl -sS 'http://127.0.0.1:9090/api/v1/query' --data-urlencode \
  'query=sum by (outcome) (increase(tasks_scheduled_execution_seconds_count{code_namespace=~".*PaymentReconciliationJob"}[10m]))'
```

Uma rodada a cada 10 segundos são cerca de 60 `SUCCESS` nessa janela. Só `ERROR`, ou nada, é rotina parada. O motivo está no log:

```bash
docker compose logs --no-log-prefix --since 2m app | grep '^{' \
  | jq -r 'select(.log.level == "ERROR") | [.["@timestamp"], .message, .error.message] | @tsv'
```

Observado com a fila trancada por outra sessão, uma vez a cada 18 segundos:

```text
Unexpected error occurred in scheduled task
  SQL [select tenant_id, payment_id from lookup.payments_to_check(?)]; ERROR: canceling statement due to statement timeout
```

Nesse caso, veja quem segura a tabela:

```bash
docker compose exec -T postgres psql -U postgres -d nexus -P pager=off -c "
select a.pid, a.application_name, a.usename, l.mode, date_trunc('second', now() - a.xact_start) as open_for,
       left(a.query, 60) as last_command
  from pg_locks l
  join pg_stat_activity a on a.pid = l.pid
 where l.relation in ('public.payment_checks'::regclass, 'public.payments'::regclass)
   and l.granted and a.pid <> pg_backend_pid()
 order by a.xact_start"
```

A aplicação aparece aí por instantes, com locks de linha. O que interessa é uma sessão com `AccessExclusiveLock`,
ou com a transação aberta há minutos.

### 2. Quais pagamentos estão sem desfecho

Somente leitura. Com a fila trancada esta consulta não termina: resolva a rotina primeiro.

```bash
docker compose exec -T postgres psql -U postgres -d nexus -P pager=off -c "
select p.id, p.method, p.status, p.provider, p.provider_reference is not null as has_reference,
       date_trunc('second', now() - coalesce(p.expires_at, p.created_at)) as late,
       date_trunc('second', now() - c.checked_at) as asked_ago,
       date_trunc('second', c.next_check_at - now()) as asks_again_in
  from public.payments p
  join public.payment_checks c on c.tenant_id = p.tenant_id and c.payment_id = p.id
 where p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
   and coalesce(p.expires_at, p.created_at) < now() - interval '15 minutes'
 order by late desc"
```

A coluna que separa os casos é `has_reference`: se a aplicação sabe **qual** cobrança consultar.

| O que se vê | Causa provável |
|---|---|
| `has_reference` = `t`, `asked_ago` recente | A rotina pergunta e o provedor não responde, ou responde que ainda não decidiu |
| `has_reference` = `t`, `asked_ago` antigo e `asks_again_in` negativo | A rotina não está dando conta: volte ao passo 1 |
| `has_reference` = `f` | A resposta da criação da cobrança se perdeu. Ninguém sabe se o cartão foi cobrado. Num Pix, com uma linha na consulta das notificações (passo 4), a aplicação espera até um dia por uma resposta sobre a cobrança que o provedor anunciou |
| Qualquer um deles, com uma linha na consulta abaixo | **O dinheiro chegou e não confere** com o que foi cobrado. O pagamento fica em aberto, e a rotina só repete `unchanged` |

Confira sempre a segunda consulta: sem ela, dinheiro recebido se confunde com provedor que ainda não decidiu. Ela mostra
só as divergências que ninguém tratou:

```bash
docker compose exec -T postgres psql -U postgres -d nexus -P pager=off -c "
select d.payment_id, d.reason, d.detected_at, p.status
  from public.payment_divergences d
  join public.payments p on p.tenant_id = d.tenant_id and p.id = d.payment_id
 where not exists (select 1 from public.payment_treatments t
                    where t.tenant_id = d.tenant_id and t.divergence_id = d.id)
 order by d.detected_at desc"
```

Um **operador de pagamentos** não precisa de nenhuma das duas, nem do login `postgres`: a lista, o pagamento e o valor do
que não conferiu estão no [runbook dele](payment-treatment.md#1-ver-o-que-está-esperando).

### 3. O que o provedor respondeu

No Grafana, **Nexus — Eventos de negócio**, painel "Perguntas ao provedor sobre pagamentos, pelo que mudaram". Ou no
Prometheus:

```bash
curl -sS 'http://127.0.0.1:9090/api/v1/query' \
  --data-urlencode 'query=sum by (outcome) (increase(nexus_payments_checks_total[30m]))'
```

`not_known` crescendo é provedor sem responder. `unchanged` é resposta sem novidade: ainda não há decisão, ou o
dinheiro que não confere já foi registrado (passo 2).
`failed` é erro nosso ao ler o pagamento ou aplicar a resposta, com o motivo no log.

O histórico de um pagamento está no Loki, pelo identificador (Grafana, **Explore**), com o correlation id de cada
linha. Não use `docker compose logs` para isso: ele perde o que veio antes de o container ser recriado.

```text
{service_name="nexus-backend"} |= "<id do pagamento>"
```

| Linha | Significa |
|---|---|
| `The provider did not say what happened to charge …` | Consulta sem resposta. A linha traz a referência da cobrança, e não o pagamento |
| `Nobody knows whether the charge of payment … was made` | Criação sem resposta: é o caso `has_reference` = `f` |
| `Payment … reconciled: ACTIVATED` | Resolvido: pago, com o PRO ativo |
| `Payment … was asked about before a purchase by another method: …` | Alguém escolheu outro meio, e a cobrança aberta foi consultada na hora. O fim da linha diz o que mudou, com as mesmas palavras de `reconciled:`. Essa consulta não aparece em `nexus_payments_checks_total` |
| `Payment … reconciled: DIVERGENCE_RECORDED` | Chegou dinheiro que não confere. Só a primeira resposta escreve esta linha |
| `Payment … could not be reconciled` | Erro ao ler o pagamento ou ao aplicar a resposta |
| `The next check of payment … could not be brought forward` | Alguém consultou o pagamento e a pergunta não pôde ser antecipada, em geral pela fila trancada. Quem consultou recebeu a resposta |
| `The charge said to be of payment … belongs to another payment` | Um operador, ou uma notificação, apontou a cobrança errada. Nada mudou. Se foi o operador, informar a certa ([tratar um pagamento](payment-treatment.md#cartão-cuja-resposta-se-perdeu)) |
| `Payment … is confirmed here and refused or canceled at the provider` | Pode ser estorno ou contestação: conferir no painel do provedor e [registrar](payment-treatment.md#devolução-ou-contestação-de-um-pagamento-confirmado) |

### 4. O provedor avisou de alguma coisa?

As notificações aceleram a pergunta, e para um cartão cuja criação ficou sem resposta são o único caminho automático.
O que foi feito de cada uma está em `nexus_payments_notifications_total`, por resultado:

```bash
curl -sS 'http://127.0.0.1:9090/api/v1/query' \
  --data-urlencode 'query=sum by (result) (increase(nexus_payments_notifications_total[24h]))'
```

**Tudo em zero logo depois de a aplicação subir não prova que nada chegou.** A métrica sai a cada 15 segundos, e o que foi
contado antes da primeira amostra não tem com que ser comparado. Nesse caso, consulte `nexus_payments_notifications_total`,
que traz o total desde que a aplicação subiu. Vale também para a consulta do passo 3.

| Resultado ou linha no log | Significa |
|---|---|
| `recorded`: `The payment provider announced something about charge …` | Anotada. A rotina pergunta em segundos, ou 15 segundos depois da última pergunta |
| `refused`: `A payment notification was refused: nothing proves who sent it (proof in use: …, signature sent: …, digest sent: …)` | Um estranho, ou **a configuração não é a da conta**. Compare o mecanismo em vigor com o que chegou. `X_AUTHENTICITY_TOKEN` espera o `digest`; `X_PAYLOAD_SIGNATURE`, a `signature`. Se chega sempre o outro, corrija `NEXUS_PAGBANK_NOTIFICATION_PROOF`. Se chega o esperado e é recusado, a credencial é que está errada: `NEXUS_PAGBANK_TOKEN` ou `NEXUS_PAGBANK_WEBHOOK_PUBLIC_KEYS`. `NONE` recusa todas |
| `unknown_charge`: `The payment provider announced charge …, which no payment here has` | Cobrança de outro ambiente ou de outro sistema com a mesma conta |
| `too_many_charges`: `Charge … was announced for a payment with too many charges waiting already` | Já há cinco cobranças do mesmo pagamento à espera de resposta: o provedor não está respondendo, ou alguém com a credencial está abusando dela |
| `unrecognized`: `A notification of the payment provider names no charge that can be asked about` | Provada, mas sem o pedido (`ORDE_…`). Se virar rotina, o contrato do provedor mudou |
| `post_transactional`: `Something after a sale was announced (sender proven: …). See it in the panel of the payment provider` | Devolução, contestação ou saldo. A mensagem não diz de qual cobrança: conferir no painel do provedor. Com `false`, ninguém provou que veio do PagBank e a resposta foi `401`; vale conferir do mesmo jeito, porque o provedor não documenta prova para esse formato. Uma contestação tem prazo |
| `failed` | Provada e não gravada, com o motivo no log. Se o provedor não reenviar, um operador informa a cobrança |

Nada disso aparece se a recusa foi pelo limite de requisições: essas contam em `nexus_http_problems_total`, com
`429`. O que o provedor anunciou e ainda não teve resposta está no banco (somente leitura):

```bash
docker compose exec -T postgres psql -U postgres -d nexus -P pager=off -c "
select payment_id, provider_reference, received_at
  from public.payment_notifications
 where answered_at is null
 order by received_at"
```

## Causas prováveis

1. **Provedor indisponível ou sem decidir.** A rotina continua perguntando; o alerta só diz que está demorando.
2. **Rotina parada**: tabela trancada por outra sessão, banco indisponível, ou a rotina desligada por configuração
   (`NEXUS_PAYMENTS_RECONCILIATION_ENABLED=false`).
3. **Resposta da criação perdida, em cartão, e nenhuma notificação do provedor.** Não há referência para consultar, e o
   provedor não oferece busca pelo nosso identificador ([ADR-007](../../adr/ADR-007-payment-integration-strategy.md),
   seção 3).
4. **Dinheiro que não confere** com a cobrança, em valor, moeda ou número da cobrança (`payment_divergences`).
5. **Defeito ao ler o pagamento ou aplicar a resposta** (`failed`).

## Recuperação

> **Nunca altere um pagamento por SQL.** O banco recusa as transições inválidas, e o que ele aceitasse deixaria o
> período, a auditoria e o dinheiro em desacordo. **Nunca encerre um cartão porque demorou:** ele pode ter sido
> cobrado, e liberar a organização permitiria cobrar duas vezes.

1. **Rotina parada por uma sessão que segura a tabela.** Confirme de quem é a sessão. Se puder ser encerrada:

   ```bash
   docker compose exec -T postgres psql -U postgres -d nexus -c "select pg_terminate_backend(<pid>)"
   ```

   A rotina volta sozinha na rodada seguinte, sem reiniciar a aplicação, e nenhuma pergunta se perde.
2. **Rotina desligada por configuração.** Remova a variável e recrie a aplicação.
3. **Provedor sem responder.** Não há o que fazer na aplicação. Acompanhe o provedor. Quando ele voltar, a próxima
   pergunta pode estar a até uma hora de distância. Para antecipar, **peça ao Proprietário que consulte o
   pagamento**: isso faz a rotina perguntar na rodada seguinte. Hoje a consulta é
   `GET /app/api/v1/organizations/{id}/payments/{paymentId}`; a página é do `WEB-09`.
4. **Cartão sem referência.** Um operador de pagamentos procura a cobrança no painel do provedor e registra o que
   achou: [cartão cuja resposta se perdeu](payment-treatment.md#cartão-cuja-resposta-se-perdeu). Com mais de um caso,
   um novo se distingue pela **quantidade** no painel "Pagamentos sem resultado", porque o alerta já
   está aceso.
5. **Dinheiro que não confere.** Um operador de pagamentos devolve o dinheiro no painel do provedor e registra:
   [tratar uma divergência](payment-treatment.md#tratar-uma-divergência). **Não peça à organização que pague de novo**
   antes disso: ela já pagou alguma coisa.
6. **Defeito ao ler ou ao aplicar.** Abra um incidente com a linha do log. O pagamento é tentado de novo na hora dele,
   ou um minuto depois se nem pôde ser lido, e não impede os outros. Uma falha só costuma ser uma conexão perdida, e a
   consulta seguinte resolve; por isso o alerta espera a segunda. Ele olha três horas para trás: **continua aceso até
   três horas depois da última falha**, então confirme a correção pelo painel, e não pelo alerta.

## Verificação

- A lista do passo 2 fica vazia.
- As rodadas voltam a `SUCCESS`, e `NexusPaymentReconciliationStopped` apaga em seguida (31 segundos, na medição abaixo).
- `NexusPaymentWithoutOutcome` apaga quando o último pagamento atrasado chega ao desfecho.
- No pagamento resolvido, a linha `reconciled:` no log (ou `was asked about before a purchase`, se foi uma compra por
  outro meio que o resolveu), e o plano da organização na página **Plano**.

## Prevenção

- Não abrir transação longa, nem `LOCK TABLE`, sobre `payments` e `payment_checks` com a aplicação no ar.
- Migration sobre essas tabelas começa com `set local lock_timeout = '5s'` (`.junie/guidelines_database.md`).
- Não desligar a reconciliação fora do laboratório de recuperação.

## Validação em runtime

**2026-12-29**, Compose com o profile `observability` e o provedor simulado. Só no laboratório, o pagamento foi
envelhecido 16 minutos no banco, em vez de esperar.

| Falha provocada | O que se observou |
|---|---|
| Outra sessão com `LOCK TABLE payment_checks` | `ERROR` a cada 18 s; a sessão identificada pela consulta do passo 1; `NexusPaymentReconciliationStopped` disparou em 622 s e apagou 31 s depois de a sessão ser encerrada |
| Provedor sem responder a um cartão já cobrado | `has_reference` = `t`; `The provider did not say what happened to charge …`; `not_known` crescendo; `NexusPaymentWithoutOutcome` disparou em 340 s e apagou 39 s depois de o provedor voltar |
| A mesma tabela trancada, com o Proprietário usando a aplicação | Consultar o pagamento: `200` em 8,0 s, com o `WARN` da antecipação. Contratar: `503` em 5,0 s, sem pagamento gravado. Liberada a tabela, os dois voltam a milissegundos |
| Provedor de volta, sem ninguém consultar | A próxima pergunta estava a 15 min 48 s de distância |
| Provedor de volta, e o Proprietário consulta | Pagamento confirmado **5 segundos** depois, com o PRO de 30 dias ativo |
| Resposta da criação de um cartão perdida | HTTP `202`, `has_reference` = `f`, `Nobody knows whether the charge … was made`, achado no Loki depois de o container ter sido recriado. Consultar o pagamento faz a rotina tentar e nada muda |
| Provedor fora do ar na criação | HTTP `201` com o pagamento `CANCELED`: há certeza de que nada foi cobrado, e a organização fica livre. Não aparece na lista |

Roteiro que repete as duas primeiras linhas e a quarta: `scripts/observability-alerts-demo.sh payments`.

## Não validado em runtime

- **O provedor real.** Tudo acima foi observado com o provedor simulado; o comportamento do PagBank depende das provas em
  sandbox (`EXT-03`).
- **Procurar a cobrança no painel do provedor** pelo nosso identificador de pagamento, para o cartão sem referência.
- Dinheiro de **outro valor**: só nos testes automatizados, porque o provedor simulado nunca devolve um valor errado. O
  dinheiro que chega tarde e `failed` foram provocados no laboratório do [tratamento](payment-treatment.md).
- **Receber uma notificação do provedor.** Nenhuma chegou de verdade: isso exige uma URL pública (`EXT-04`) e a conta
  (`EXT-03`). O passo 4 vem do código e dos testes automatizados, com mensagens no formato da documentação oficial.
- Entrega da notificação do alerta a uma pessoa: o ambiente não tem canal configurado (`OBS-07`).
