# Runbook: pagamento sem desfecho (reconciliação parada, provedor falhando, notificações recusadas)

> **Summary (EN):** A payment has been open for longer than it should, or the routine that asks the
> provider about open payments has stopped (`PAY-06`). Both keep an organization from buying, and
> the second may leave paid money unnoticed. The same runbook covers a provider that fails most calls
> and a provider whose notifications are all refused. Start with the routine: while it is stopped, nothing
> else resolves by itself. Then list the open payments (read-only), tell the cause by whether the
> payment has a charge reference, and act on the cause. **A payment is never changed by SQL**, and a
> card is never given up because time passed: it may have been charged. A card without a charge
> reference, and money that did not fit, are settled by an operator of payments with the
> [treatment runbook](payment-treatment.md), never here.
> Validated on 2026-12-29 and 2026-12-31 against the Compose environment, with the simulated provider.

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
| `NexusPaymentProviderFailing` (crítico) | Mais da metade das chamadas ao provedor em 15 minutos, e três ou mais, terminou sem resposta útil. **Comece pelo [passo 3](#3-o-que-o-provedor-respondeu)** |
| `NexusPaymentNotificationsRefused` (atenção) | Três notificações ou mais recusadas em uma hora por não provarem quem as enviou, e nenhuma aceita. **Comece pelo [passo 4](#4-o-provedor-avisou-de-alguma-coisa)** |

`NexusPaymentDivergenceUntreated` e `NexusPaymentContradicted` são de outro runbook:
[tratar um pagamento](payment-treatment.md).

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
- **Com o provedor falhando, quem compra agora não recebe o PRO.** Se há certeza de que a cobrança não foi criada, a
  compra é encerrada sem custo e a pessoa pode tentar de novo. Se ninguém sabe, um Pix se resolve sozinho em cerca de
  32 minutos, e um cartão deixa a organização sem contratar até alguém agir.
- **Com todas as notificações recusadas, os pagamentos em aberto continuam sendo confirmados**, porque a rotina pergunta.
  O que só chega por notificação se perde: uma segunda cobrança, a negação de um pagamento já confirmado, e o cartão
  cuja criação ficou sem resposta.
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

No Grafana, **Nexus — Pagamentos**, painel "Perguntas ao provedor sobre pagamentos, pelo que mudaram". Ou no
Prometheus:

```bash
curl -sS 'http://127.0.0.1:9090/api/v1/query' \
  --data-urlencode 'query=sum by (outcome) (increase(nexus_payments_checks_total[30m]))'
```

`not_known` crescendo é provedor sem responder. `unchanged` é resposta sem novidade: ainda não há decisão, ou o
dinheiro que não confere já foi registrado (passo 2).
`failed` é erro nosso ao ler o pagamento ou aplicar a resposta, com o motivo no log.

Se o alerta é o `NexusPaymentProviderFailing`, olhe as chamadas em si, no painel "Chamadas ao provedor, pela resposta":

```bash
curl -sS 'http://127.0.0.1:9090/api/v1/query' --data-urlencode \
  'query=sum by (operation, outcome) (increase(nexus_payments_provider_requests_seconds_count[15m])) > 0'
```

| O que cresce | O que quer dizer |
|---|---|
| `not_created` | O provedor nem chegou a receber o pedido. Nada foi cobrado: fora do ar, rede ou endereço errado |
| `unknown` | O pedido saiu e a resposta não voltou. Em `request_charge`, ninguém sabe se há cobrança |
| `failed` | A chamada quebrou do nosso lado, com o motivo no log. Se começou depois de uma versão nova, é a primeira suspeita |
| `unknown` só em `find_card_key` | O provedor não entregou a chave que cifra cartões. Não acende este alerta. A última chave conhecida serve por um dia; sem nenhuma, o cartão some da tela de contratação, e o Pix continua. Se o log mostra um status `4xx` que não é de credencial, a chave provavelmente nunca foi criada na conta: [passo a passo](../PAGBANK_SANDBOX.md#21-criar-a-chave-dos-cartões) |
| `unknown` só em `open_card_authentication` | O provedor não abriu a autenticação de um cartão de débito. Não acende este alerta, e não há cobrança nenhuma. O débito para, e os outros meios continuam. O log diz se ele não respondeu, recusou ou mandou algo que não serve |

Um cartão recusado é uma resposta, e não conta aqui.

O histórico de um pagamento está no Loki, pelo identificador (Grafana, **Explore**), com o correlation id de cada
linha. Não use `docker compose logs` para isso: ele perde o que veio antes de o container ser recriado.

```text
{service_name="nexus-backend"} |= "<id do pagamento>"
```

| Linha | Significa |
|---|---|
| `The provider did not say what happened to charge …` | Consulta sem resposta. A linha traz a referência da cobrança, e não o pagamento |
| `Nobody knows whether the charge of payment … was made` | Criação sem resposta: é o caso `has_reference` = `f` |
| `No charge was made for payment …` | Certeza de que nada foi cobrado. A linha anterior diz o motivo, se o provedor deu um |
| `The provider refused the charge of payment …: [40002 customer.tax_id]` | Recusa do PagBank antes de cobrar: o código de erro dele, ou o nome do motivo quando o código não vem, e o campo que ele aponta |
| `The provider answered HTTP … for the charge of payment …: […]` | Uma resposta que não prova se houve cobrança, com os motivos que o PagBank deu. `?` no lugar do motivo é um texto que não tem a forma de um código. Conferir no painel do provedor |
| `Charge … was declined at the provider, reason 10002` | O banco recusou o cartão. O número é o motivo da [tabela do PagBank](https://developer.pagbank.com.br/reference/motivos-de-compra-negada); quem comprou não o vê, para não ajudar quem testa cartões roubados |
| `The provider answered HTTP … when asked for the key that protects cards` | A chave dos cartões não veio. Outra pergunta é feita um minuto depois. Se ninguém a conseguir por um dia, o cartão sai da tela |
| `The provider answered a key that cannot protect a card` | `ERROR`. O que veio não é uma chave RSA de pelo menos 2.048 bits, e não é usado. A última chave boa serve por um dia; sem nenhuma, o cartão não é oferecido |
| `The provider refused the credential of this installation: HTTP …` | `ERROR`. O token foi revogado, ou a conta perdeu a permissão. Nenhuma compra passa e nenhum pagamento é confirmado até corrigir ([credencial](../PAGBANK_SANDBOX.md)) |
| `The provider answered HTTP … when asked about charge …` | O motivo de uma consulta sem resposta. `404` não prova que a cobrança não existe: o PagBank também o usa quando está sem sincronia |
| `The provider answered the charge of payment … with order …, which does not prove to be of it` | `ERROR`. O pedido devolvido não é deste pagamento. Conferir no painel do provedor se há uma cobrança dele |
| `Order … has 2 charges` | `ERROR`. O pedido deveria ter uma cobrança só, e a rotina não decide entre duas. Conferir no painel do provedor |
| `The provider set another deadline for payment …` | O Pix vence na hora que o PagBank devolveu, e não na pedida. Uma diferença de horas inteiras indica fuso trocado |
| `Payment … reconciled: ACTIVATED` | Resolvido: pago, com o PRO ativo |
| `Payment … was asked about before a purchase by another method: …` | Alguém escolheu outro meio, e a cobrança aberta foi consultada na hora. O fim da linha diz o que mudou, com as mesmas palavras de `reconciled:`. Essa consulta não aparece em `nexus_payments_checks_total` |
| `Payment … reconciled: DIVERGENCE_RECORDED` | Chegou dinheiro que não confere. Só a primeira resposta escreve esta linha |
| `Payment … could not be reconciled` | Erro ao ler o pagamento ou ao aplicar a resposta |
| `The next check of payment … could not be brought forward` | Alguém consultou o pagamento e a pergunta não pôde ser antecipada, em geral pela fila trancada. Quem consultou recebeu a resposta |
| `The charge said to be of payment … belongs to another payment` | Um operador, ou uma notificação, apontou a cobrança errada. Nada mudou. Se foi o operador, informar a certa ([tratar um pagamento](payment-treatment.md#cartão-cuja-resposta-se-perdeu)) |
| `Payment … is confirmed here and the provider now shows it as DECLINED` (ou `CANCELED`) | O provedor nega um pagamento já confirmado. O PRO continua valendo, e `NexusPaymentContradicted` dispara: [apurar e registrar](payment-treatment.md#pagamento-confirmado-que-o-provedor-passou-a-negar) |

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

**Se o alerta é o `NexusPaymentNotificationsRefused`**, o endereço é público e a pergunta é uma só: foi um estranho, ou foi
o provedor com uma credencial que mudou? A linha do log responde pelo que chegou:

```bash
docker compose logs --no-log-prefix --since 1h app | grep '^{' \
  | jq -r 'select(.message | startswith("A payment notification was refused")) | [.["@timestamp"], .message] | @tsv'
```

| O que chegou | Provável |
|---|---|
| Qualquer coisa, com `proof in use: NONE` | Este ambiente não escolheu prova nenhuma, e recusa tudo. É o esperado até haver um endereço cadastrado no provedor (`EXT-04`); depois disso, falta `NEXUS_PAGBANK_NOTIFICATION_PROOF` |
| Nem `signature` nem `digest` | Um estranho: a documentação do provedor prevê uma das duas em toda notificação de cobrança |
| Sempre a outra prova, e não a que está em vigor | A configuração escolheu o mecanismo errado |
| A prova em vigor, e na mesma hora em que houve compras | A credencial mudou na conta, e não aqui |
| A prova em vigor, sem nenhuma compra em andamento | Um estranho imitando o formato. Confirme no painel do provedor se ele enviou algo nessa hora |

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
6. **Credencial da conta trocada no provedor**, ou mecanismo de prova errado na configuração: todas as notificações são
   recusadas.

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
   pergunta pode estar a até uma hora de distância. Para antecipar, **peça ao Proprietário que abra o
   acompanhamento da cobrança** (**Plano e consumo** → **Acompanhar cobrança**): isso faz a rotina perguntar na
   rodada seguinte. A página usa `GET /app/api/v1/organizations/{id}/payments/{paymentId}`.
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
7. **Provedor falhando.** Com `not_created` ou `unknown`, o caso é do provedor: acompanhe a situação dele. Quem comprou
   durante a falha fica no passo 2, e um cartão sem referência é o item 4. Com `failed` depois de uma versão nova, volte
   à anterior. O alerta apaga quando as chamadas que dão certo passam a ser maioria na janela de 15 minutos, ou quando
   as falhas saem dela.
8. **Notificações recusadas pela credencial.** Corrija no `.env` o `NEXUS_PAGBANK_TOKEN`, o
   `NEXUS_PAGBANK_WEBHOOK_PUBLIC_KEYS` ou o `NEXUS_PAGBANK_NOTIFICATION_PROOF`, e recrie a aplicação. Não cole o valor em
   chamado nem em conversa. **Nunca aceite notificação sem prova para apagar o alerta.** Depois, confira no painel do
   provedor o que ele anunciou enquanto era recusado: a aplicação não sabe o que perdeu.
9. **Notificações recusadas de um estranho.** Nada foi gravado e não há o que corrigir. Se o volume incomodar, o limite de
   requisições já o contém ([vizinho barulhento](noisy-neighbor.md)).

## Verificação

- A lista do passo 2 fica vazia.
- As rodadas voltam a `SUCCESS`, e `NexusPaymentReconciliationStopped` apaga em seguida (31 segundos, na medição abaixo).
- `NexusPaymentWithoutOutcome` apaga quando o último pagamento atrasado chega ao desfecho.
- `NexusPaymentProviderFailing` apaga depois de algumas chamadas certas, e `NexusPaymentNotificationsRefused`, com a primeira
  notificação aceita (30 e 15 segundos, na medição abaixo).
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

**2026-12-31**, mesmo ambiente, com `scripts/observability-alerts-demo.sh provider`:

| Falha provocada | O que se observou |
|---|---|
| Provedor fora do ar, com três compras | As três encerradas como `CANCELED`, sem cobrança, e a organização livre para comprar; `NexusPaymentProviderFailing` disparou em 137 s |
| Três notificações com a prova de outra credencial | `401` nas três, e `NexusPaymentNotificationsRefused` disparou em 15 s |
| Uma notificação com a prova certa | `204`, e o alerta apagou em 15 s |
| Provedor de volta, com três compras | As três confirmadas, e o alerta apagou em 30 s |

## Não validado em runtime

- **O provedor real.** Tudo acima foi observado com o provedor simulado; o comportamento do PagBank depende das provas em
  sandbox (`EXT-03`).
- **Procurar a cobrança no painel do provedor** pelo nosso identificador de pagamento, para o cartão sem referência.
- Dinheiro de **outro valor**: só nos testes automatizados, porque o provedor simulado nunca devolve um valor errado. O
  dinheiro que chega tarde e `failed` foram provocados no laboratório do [tratamento](payment-treatment.md).
- **Receber uma notificação do provedor.** Nenhuma chegou de verdade: isso exige uma URL pública (`EXT-04`) e a conta
  (`EXT-03`). As do laboratório foram enviadas pelo roteiro, com mensagens no formato da documentação oficial, e a tabela
  de quem as enviou vem do código e dos testes automatizados.
- **Trocar a credencial na conta do provedor** com a aplicação no ar.
- Entrega da notificação do alerta a uma pessoa: o ambiente não tem canal configurado (`OBS-07`).
