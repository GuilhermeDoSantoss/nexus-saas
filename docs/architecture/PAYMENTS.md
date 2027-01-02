# Pagamentos: contratar, confirmar, reconciliar e o que fica gravado

> **English summary.** A payment is one attempt of an organization to buy the PRO plan. It is stored
> before the provider is called, so a failure never leaves a charge there that nobody knows here.
> Seven tables, all isolated by organization with forced Row-Level Security: `payments`,
> `payment_status_changes` (append-only history, written by the database itself),
> `payment_divergences` (money that arrived and does not fit its payment, recorded once),
> `payment_checks` (when each payment is to be asked about again), `payment_treatments` (what an
> operator did about a payment, append-only), `payment_notifications` (the charges that the provider
> announced and has not been asked about yet) and `payment_contradictions` (a confirmed payment that
> the provider now denies: it stays confirmed, the plan stays, and a person is called). What only
> the database can guarantee, because it sees every concurrent request, is a constraint: the same
> `Idempotency-Key` never creates two payments, an organization has one charge without an outcome at
> a time, and a charge of the provider belongs to at most one payment. An outcome is final, a
> transition that does not exist is refused, the runtime role deletes nothing and cannot change what
> was bought. No column is meant for data of the payer or of a card: the document that PagBank demands
> exists only in memory, while the request that carries it lasts. An OWNER buys through
> `POST /payments` in three steps, with no database transaction open while the provider is asked; an
> answer that never came blocks another charge until it is known. A payment is confirmed only by
> asking the provider, and then the payment, the PRO period and the audit events are one transaction:
> however many confirmations arrive together, one period begins. Money that does not settle its payment
> is recorded and activates nothing. There are two providers: a simulated one, which the application
> refuses to run at any public address, and PagBank, which charges by Pix alone and may only be called at
> its sandbox. An installation has no provider until somebody chooses one.
> A routine inside the application asks the provider about every payment without an outcome until it has
> one, releases an organization whose Pix was not paid, and keeps looking for late money for a day. The
> next question is written down before the provider is called, so two instances never take the same one
> and a crash only delays it. What the platform cannot settle by itself is settled by a registered
> operator with a PostgreSQL login of their own, through functions that record the act, the change and
> the audit event together: they never move money, confirm a payment or start a plan. The OWNER, and
> nobody else, lists the payments of the organization, newest first, each with the money that did not fit
> it and with what went back, because an outcome is final and would mislead by itself. A notification of
> the provider is believed only about who sent it, by one of the two proofs that the provider documents:
> it writes down that a charge is to be asked about, and the same routine asks. It never confirms
> anything, and it finds a payment whose charge was lost with the answer to its creation. Everything about
> PagBank was proven only against a local server that answers as its documentation shows and with keys of
> our own: no call has ever reached it, because no sandbox account exists yet.

**Estado:** o domínio (`PAY-01`) e a persistência (`PAY-02`) estão na `main` desde 2026-12-29. A contratação
(`PAY-03`, seção 2) funciona com o provedor simulado, que não move dinheiro, e, só para o Pix, com o adaptador do
sandbox do PagBank (`PAY-07`, seção 2.7), **que ainda não fez nenhuma chamada ao PagBank**. A confirmação ativa o PRO
(`PAY-04`, seção 3), e quem a dispara é a reconciliação (`PAY-06`, seção 4). O que ela não resolve sozinha é
tratado por uma pessoa, com registro e auditoria (seção 4.6). O Proprietário consulta o histórico das contratações
(`PAY-10`, seção 2.6). As notificações do PagBank são recebidas e provocam a consulta (`PAY-05`, seção 4.8);
sem uma credencial configurada, todas são recusadas, e nenhuma foi recebida do provedor de verdade.

## 1. O que o cliente ganha

- **Clicar duas vezes não cobra duas vezes.** A mesma tentativa sempre encontra o mesmo pagamento, e
  uma organização não tem duas cobranças em aberto, nem com dois Proprietários comprando ao mesmo tempo.
- **Dinheiro recebido nunca some.** Se o valor não confere, ou chega tarde, o fato fica gravado para uma
  pessoa tratar, e ninguém pode apagá-lo.
- **O registro das situações responde o que aconteceu com uma cobrança e em que ordem**, sem depender de a
  aplicação ter se lembrado de escrever.
- **O Proprietário vê tudo o que a organização contratou**, e o que aconteceu com o dinheiro de cada contratação:
  um Pix pago tarde demais não aparece só como vencido, nem um pagamento devolvido só como confirmado.
- **Fechar a página não perde o Pix.** Pedir de novo, ou consultar o pagamento, devolve o mesmo código
  enquanto a cobrança não tiver desfecho, com o prazo para comparar.
- **Quem paga recebe o que comprou, uma vez.** Os 30 dias começam na confirmação, inteiros. Pagamento e período
  são gravados juntos ou nenhum dos dois é, nem se a aplicação cair no meio. A única confirmação sem período é a de
  um segundo pagamento com o PRO já em vigor, e ela deixa registrado que há dinheiro a devolver.

## 2. Contratar (`PAY-03`)

`POST /app/api/v1/organizations/{tenantId}/payments` com `Idempotency-Key`, o plano, o meio e o CPF ou CNPJ de quem
paga (`{"plan": "PRO", "method": "PIX", "payerDocument": "…"}`), que o provedor exige e que não fica guardado (seção 8).
Num cartão, vai também o `card`, já cifrado pela página (seção 2.8). `GET …/payment-options` diz por quais meios se pode
comprar agora, `GET …/payments/{paymentId}` devolve a situação atual, e `GET …/payments`, o histórico (seção 2.6). Só o
Proprietário, em todas. O preço, a moeda e os dias vêm do catálogo: um valor enviado pelo navegador é ignorado, e qualquer
outro campo, como o número de um cartão, é recusado sem ser repetido na resposta nem no log.

### 2.1 Os três passos

1. **Gravar a intenção**, numa transação curta, e confirmar. Se a aplicação cair depois disso, o pagamento
   está aqui: não existe cobrança no provedor sem um pagamento que a explique.
2. **Pedir a cobrança ao provedor, sem nenhuma transação aberta.** Um provedor lento não segura conexão nem
   lock: um teste faz mais contratações simultâneas do que há conexões no pool, com o provedor parado.
3. **Gravar a resposta**, em outra transação. Se uma notificação já tiver mudado o pagamento, a resposta é
   aplicada sobre o que ele é agora, e só a referência e o código do Pix ainda podem ser novidade.

Dentro da primeira transação, a ordem é obrigatória: lock do plano da organização e leitura do preço; a chave;
a cobrança em aberto; a gravação do pagamento novo; **só então** a pergunta se há PRO em vigor, quando já ficou
para trás toda espera que uma confirmação poderia encerrar; não havendo, o registro do fim do período anterior, se a
rotina ainda não o fez ([planos](ENTITLEMENTS.md)); e, por último, o papel de quem pede, relido sob lock.
Quem perdeu o papel enquanto a requisição viajava não contrata.

**Com uma cobrança em aberto por outro meio, há um passo antes** (`R-20`; ADR-007, seção 5). A primeira transação
termina sem mudar nada, o provedor é consultado sobre essa cobrança sem transação aberta, pelo mesmo caso de uso que
confirma qualquer pagamento, e a primeira transação roda de novo, uma única vez. O que decide é o que ficou gravado, e
não o que a consulta respondeu: entre uma coisa e outra, uma notificação pode ter chegado. O prazo do Pix sozinho não
encerra nada por este caminho quando a referência da cobrança se perdeu: isso é da reconciliação, que sabe se o
provedor anunciou alguma.

**Uma cobrança anunciada e ainda sem resposta também impede a nova, por qualquer meio.** Um pagamento pode ter mais de
uma cobrança no provedor. Se a que conhecemos foi recusada e ele já avisou de outra (seção 4.8), a outra pode ter sido
paga: a compra espera, em geral segundos, até a rotina perguntar por ela. Sem resposta, a espera termina em 24 horas,
a mesma do dinheiro atrasado. Não seguram ninguém a própria cobrança de um pagamento que o provedor encerrou, como a
notificação de um cartão recusado, e as divergências que já têm registro e esperam a devolução.

### 2.2 O que a organização recebe

| Situação | Resposta |
|---|---|
| Pix criado, à espera de pagamento | `201`, com o código Copia e Cola e o prazo que o provedor devolveu |
| Cobrança recusada, ou que o provedor certamente não criou | `201`, com `DECLINED` ou `CANCELED`: a organização pode tentar de novo na hora, com outra chave |
| Cartão em processamento, ou resposta que nunca chegou | `202`, com `PROCESSING`: acompanhar pelo `GET` do endereço em `Location` |
| Mesma chave, mesmo pedido | O pagamento original como está agora; o provedor não é chamado |
| Mesma chave, outro pedido | `409 payment.idempotency_key_reused` |
| Já há cobrança em aberto do mesmo meio | A cobrança que existe |
| Já há cobrança em aberto de outro meio, e o provedor a mostra encerrada sem dinheiro | Ela é encerrada e a nova cobrança é criada |
| Já há cobrança em aberto de outro meio, e o provedor a mostra paga | Ela ativa o plano; o pedido recebe `409 payment.plan_already_in_force` e nada mais é cobrado |
| Já há cobrança em aberto de outro meio que ainda espera, ou sobre a qual não há resposta | `409 payment.in_progress`: ela ainda pode ser paga. Nada é cobrado |
| O provedor anunciou uma cobrança da organização e ainda não respondeu por ela | `409 payment.in_progress`, mesmo sem nada em aberto: ela pode ter sido paga |
| A cobrança em aberto foi consultada e, em seguida, o banco não respondeu | `503 payment.purchase_not_decided`: nada foi cobrado, mas aquela cobrança pode ter mudado, e a compra nova pode ter ficado guardada sem cobrança. Repetir com a mesma chave é seguro |
| PRO em vigor, sem cobrança em aberto | `409 payment.plan_already_in_force`; o provedor não é chamado e nada fica gravado |
| Ambiente sem provedor | `503 payment.purchases_unavailable`; nada fica gravado |
| Compra nova por cartão sem o `card`, quando o provedor em uso o exige | `400 payment.card_required`; nada fica gravado. Uma que já está em aberto é respondida sem ele |
| Compra nova por débito sem a autenticação do portador, ou com um texto que não é o identificador de uma | `400 payment.card_authentication_required`; nada fica gravado, e a resposta não repete o que veio |
| `card` que não tem a forma de um cartão cifrado, ou nome do portador que não é um nome | `400 payment.invalid_card`; nada fica gravado, e a resposta não repete nada |
| Documento de quem paga que não é um CPF nem um CNPJ | `400 payment.invalid_payer_document`; nada fica gravado, e a resposta não o repete |
| Meio que o provedor em uso não cobra, sem cobrança em aberto por ele | `422 payment.method_unavailable`; nada fica gravado nem cobrado. Com o PagBank, o débito enquanto estiver desligado (seção 2.9) |
| O provedor respondeu e a resposta não pôde ser gravada | `503 payment.result_not_stored`: a cobrança pode existir, e a resposta diz isso em vez de "nada foi alterado". O pagamento continua `CREATED` e bloqueia outra cobrança |
| O banco não confirmou se a intenção de compra foi gravada | `500 platform.outcome_unknown`: nenhuma cobrança foi pedida ao provedor, mas o pagamento pode existir. Repetir com a mesma chave é seguro |

**Uma compra guardada sem resposta nunca é cobrada.** Quem repete com a mesma chave recebe o pagamento `CREATED`, sem
cobrança: a segunda requisição não sabe se a primeira chegou a falar com o provedor, e na dúvida ninguém cobra (`R-19`).
Enquanto ele estiver aberto, a organização não compra por outro meio. Um Pix se encerra sozinho, cerca de 32 minutos
depois. Um cartão não, porque o tempo não prova que ele não foi cobrado: depois de 15 minutos o alerta
`NexusPaymentWithoutOutcome` chama um operador, que confere no provedor e o
[encerra](../operations/runbooks/payment-treatment.md#cartão-cuja-resposta-se-perdeu).

### 2.3 A porta e o provedor simulado

`PaymentGateway` pede uma cobrança e a consulta. Diz também por quais meios cobra, quais deles exigem um cartão cifrado e com
qual chave pública a página o cifra. Fala só a língua do produto: nenhum nome, campo ou estado do provedor a atravessa. A
resposta é um tipo fechado de cinco casos (à espera do pagador, em processamento, recusada, **certamente não criada** e
**desconhecida**), então o compilador cobra o tratamento de cada um. A diferença entre os dois últimos é a que evita cobrar
duas vezes: o primeiro libera a organização, o segundo a bloqueia.

O provedor simulado é determinístico, não guarda nada e atende a desenvolvimento e testes
(`NEXUS_PAYMENTS_SIMULATED_SCENARIO`): aprova, recusa, deixa pendente, cancela, responde algo desconhecido, não
responde a tempo ou está fora do ar. O código do Pix dele começa com "PIX SIMULADO - SEM VALOR".

**Ele não chega a um ambiente público por engano**, por quatro barreiras independentes:

| Barreira | Efeito |
|---|---|
| O pacote sai sem provedor (`NEXUS_PAYMENTS_PROVIDER=none`) | Esquecer de configurar resulta em recusa, não em simulação |
| A aplicação **não sobe** com o provedor simulado se o endereço público dela não for desta máquina (`localhost`, `127.0.0.0/8`, `::1`) ou de um nome que nunca existe na rede pública (`.localhost`, `.test`, `.invalid`) | Uma variável copiada do laboratório para um servidor derruba a subida |
| `WARN` a cada subida: "Payments are SIMULATED in this environment: no money moves" | Fica no log de quem opera |
| A cobrança grava o provedor que a criou (`SIMULATED`) | Um pagamento simulado nunca é confundido com um real |

### 2.4 Quem fica sabendo

- **O Proprietário**, pelo próprio pagamento.
- **A trilha de auditoria** registra, na transação da mudança, quem pediu a contratação e a cobrança que terminou
  sem pagamento (`payment.created`, `payment.declined`, `payment.canceled`), só com o identificador. **A consulta
  geral da trilha nunca mostra esses eventos**, para nenhum papel: ela também é do Administrador, que não vê nada
  financeiro (`GOV-25`; [auditoria](AUDIT.md), seção 5.1).
- **A operação**, pela métrica `nexus_payments_provider_requests_seconds` (provedor, operação e resultado; nunca a
  organização) e pelo log: um `WARN` com o identificador do pagamento quando ninguém sabe se a cobrança existe, e
  a referência de cada cobrança que o provedor criou, **antes de o banco gravá-la**. O provedor só responde por essa
  referência; se a gravação falhar, o log é o único lugar que a tem. O código do Pix nunca vai para o log.

### 2.5 Limites desta entrega

- **Uma cobrança de cartão cuja resposta se perdeu fica bloqueada até uma pessoa resolver** (seção 4.6): o tempo
  sozinho não prova que um cartão não foi cobrado.
- **Um Pix vencido e não pago continua em aberto por mais alguns minutos**, até o provedor confirmar que não foi
  pago (seção 4.1). Nesse intervalo, pedir outro Pix devolve o mesmo, com o prazo já passado.
- **Quem gerou um Pix e quer outro meio espera ele vencer**, até cerca de 32 minutos: o provedor não documenta como
  invalidar um Pix não pago, e cancelar só deste lado deixaria pagar duas vezes (`R-20`; ADR-007, seção 5).
- **Suspender a organização durante a consulta não impede a compra que já estava em andamento.** O papel de quem pede é
  relido no fim, a suspensão não. Foi aceito por escrito: a janela é a de uma chamada ao provedor, e um pagamento
  confirmado de organização suspensa já ativa o período sem desbloqueá-la.
- **Falha de conexão no instante exato do `COMMIT`** da primeira transação responde `500 platform.outcome_unknown`
  (`R-19`): a aplicação não sabe se o pagamento foi gravado, e diz isso. Nenhuma cobrança foi pedida ao provedor. Repetir
  com a mesma `Idempotency-Key` encontra o pagamento, se ele existir, e nunca cria um segundo.
- **Nada foi provado no PagBank.** O provedor simulado e o servidor local dos testes provam o nosso lado do contrato,
  não o dele (seção 2.7).

### 2.6 O histórico (`PAY-10`)

`GET /app/api/v1/organizations/{tenantId}/payments?limit=50&cursor=` devolve as contratações da organização, da mais
recente para a mais antiga, com desempate pelo identificador, em páginas de 1 a 100
([paginação](../api/PAGINATION.md)). Só o Proprietário: os outros quatro papéis recebem
`403 authorization.permission_denied`.

| O que aparece | O que fica de fora, e por quê |
|---|---|
| Identificador, plano, meio, situação, valor, moeda, dias comprados, criação, prazo do Pix e confirmação | O código Copia e Cola, que paga: para retomar uma cobrança, lê-se aquele pagamento |
| `divergences`: dinheiro que chegou e não comprou nada, com motivo, valor, moeda, quando foi percebido e, depois de tratado, o resultado e a hora | A cobrança no provedor, o operador que tratou e o número do chamado, que são da operação da plataforma |
| `reversals`: dinheiro de um pagamento que comprou um período e que voltou, por devolução (`REFUND`) ou contestação (`CHARGEBACK`), e quando isso foi registrado | Os atos de um operador que não movem dinheiro: localizar uma cobrança, declarar que nada foi cobrado |

**Por que a situação não basta.** O desfecho de um pagamento é definitivo, e o dinheiro nem sempre o respeita. Um Pix
pago depois do prazo continua `EXPIRED` ou `CANCELED`; um pagamento devolvido continua `CONFIRMED`. Sem as duas
listas, o Proprietário leria que nada foi pago, ou que tudo foi. Uma divergência sem o seu tratamento, por sua vez,
pareceria pendente para sempre. As duas costumam vir vazias.

**Cuidado com o pagamento em duplicidade.** Ele fica `CONFIRMED`, porque foi pago, com a divergência
`DUPLICATE_PAYMENT`, e **não iniciou período nenhum**: o PRO já estava em vigor. A devolução dele aparece no resultado
da própria divergência, e nunca em `reversals`. A tela não pode apresentá-lo como uma compra de 30 dias.

**Extensão proposta, pendente de aprovação.** O pedido do responsável lista situação, meio, valor, data e
identificadores permitidos. As divergências já estavam previstas para esta entrega; o tratamento delas, as devoluções e
as contestações são acréscimo, pelos motivos acima. O acréscimo custa à role da aplicação a leitura de seis colunas de
`payment_treatments` (seção 7).

**Abrir o histórico não pergunta nada ao provedor.** Ler um pagamento em aberto antecipa a próxima consulta (seção
4.3), porque alguém está esperando por aquele; uma lista não diz isso, e antecipar a partir dela gravaria a cada
página lida.

**Limites:** não há filtro por situação ou período, nem total de pagamentos. A hora de uma devolução é a do registro
aqui, que pode ser depois da devolução no provedor.

### 2.7 O Pix pelo PagBank (`PAY-07`)

`PagBankPaymentGateway` implementa a mesma porta, com a API de Pedidos. Só entra em uso com
`NEXUS_PAYMENTS_PROVIDER=pagbank`. Esta seção trata do Pix e do que vale para todo meio; o cartão de crédito está na 2.8, o
de débito na 2.9, e o boleto tem entrega própria. O contrato vem da
documentação oficial ([ADR-007](../adr/ADR-007-payment-integration-strategy.md)); a conta, o token e os endereços a
liberar, do [passo a passo do sandbox](../operations/PAGBANK_SANDBOX.md).

**O que vai no pedido:** o valor em centavos e a moeda do catálogo, a validade do Pix, o documento de quem paga, o nosso
identificador e, havendo um endereço público, para onde avisar. **O que se lê da resposta:** o número do pedido, o nosso
identificador, a situação, os valores, o Copia e Cola e o prazo. Nome e documento de quem pagou vêm na mesma resposta, e
nenhum código os lê.

**Uma recusa precisa ser provada.** Dizer que nada foi cobrado libera a organização para comprar de novo. Por isso, o
que não se reconhece é uma dúvida, e não uma recusa:

| O que aconteceu na criação | O que se conclui |
|---|---|
| Pedido criado, com o código, o prazo e o preço certos | À espera do pagador |
| Pedido criado, sem código, com outro valor ou com uma situação desconhecida | A cobrança existe: em processamento, com o número do pedido guardado, e a rotina pergunta por ela |
| Pedido que não prova ser deste pagamento | Ninguém sabe. O número dele só vai para o log, como `ERROR` |
| A conexão não se abriu, ou a credencial foi recusada (`401`, `403`) | Nada foi cobrado |
| `400` ou `429` só com erros que o PagBank documenta como anteriores à cobrança, pelo código ou, quando ele não vem, pelo nome do motivo | Nada foi cobrado |
| `409`, `5xx`, outro erro, corpo ilegível, corpo acima de 256 KB, conexão segura recusada, resposta que não chegou a tempo | Ninguém sabe: a compra fica bloqueada até haver resposta |

**Um pedido também precisa provar de quem é.** O nosso identificador vai no pedido e na cobrança, e basta um dos dois
devolvê-lo, desde que o outro não diga outra coisa. O número gravado num pagamento é definitivo: guardar o de um pedido
alheio deixaria a organização presa a uma cobrança que nunca vai decidi-la.

**Na consulta, só o pedido que foi perguntado responde**, e o pagamento é o que ele diz ser, não o que se esperava. O
dinheiro contado é o pago menos o já devolvido: uma devolução parcial mantém a cobrança como paga no PagBank, e o valor
menor vira a divergência `AMOUNT_MISMATCH`. De um pagamento já confirmado, isso só aparece se o PagBank avisar, porque a
rotina não pergunta por ele.

**O pedido não é repetido.** A chave de idempotência vai nele, derivada do nosso identificador, mas a página do endpoint
não a declara. Repetir só passa a ser seguro depois de provado no sandbox: até lá, a resposta que se perde é uma dúvida, e
um Pix se encerra sozinho em cerca de 32 minutos.

**Uma segunda cobrança não é esquecida.** Se uma notificação já trouxe o número de uma cobrança e a resposta da criação
traz outro, o pagamento fica com a primeira, e a segunda é anotada e perguntada como as que o provedor anuncia (seção
4.8). Enquanto não houver resposta por ela, ninguém contrata de novo. Um `WARN` registra o caso.

**Nenhuma cobrança real pode sair daqui,** por três barreiras:

| Barreira | Efeito |
|---|---|
| O único endereço aceito é o do sandbox, ou um de laboratório nesta máquina | Com o endereço da produção, a aplicação **não sobe** |
| Sem o token, com um caractere invisível nele, ou com um endereço de aviso sem mecanismo que o prove, a aplicação não sobe | O erro aparece na instalação, sem citar o token, e não para quem compra |
| Redirecionamentos não são seguidos | O token e o documento só chegam ao endereço configurado |

**Cada chamada dura no máximo 10 segundos** ao todo, inclusive com o provedor mandando um byte por vez.

### 2.8 O cartão de crédito pelo PagBank (`PAY-08`)

À vista, cobrado na hora e sem guardar o cartão no provedor: não há parcelamento nem renovação automática que precise dele.

**O número do cartão nunca chega aqui.** A página cifra o cartão com a biblioteca oficial do PagBank e a chave pública da
conta, e só o PagBank tem a metade que abre. O Nexus repassa o resultado:

```json
{"plan": "PRO", "method": "CREDIT_CARD", "payerDocument": "…", "card": {"encrypted": "…", "holderName": "…"}}
```

| O que chega no lugar do cartão cifrado | O que acontece |
|---|---|
| `number`, `securityCode`, validade ou qualquer outro campo | `400 payment.unexpected_field` |
| Um número em claro dentro de `encrypted`, ou no nome do portador | `400 payment.invalid_card`: o primeiro é curto demais para a saída de uma chave RSA, e o segundo não aceita dígitos |
| Um `card` numa compra por Pix | `400 payment.unexpected_field`: a página se enganou de meio |
| Nenhum `card` | `400 payment.card_required`, se a compra for nova |
| `encrypted` ou `holderName` acima do tamanho do contrato (1.368 e 30 caracteres) | `400 request.validation_failed`, com o campo e sem o valor |

Nenhuma dessas respostas repete o que chegou, e nada é gravado nem pedido ao provedor.

**Quais meios oferecer** (`GET …/payment-options`, só o Proprietário). A resposta traz os meios que funcionam agora, na ordem
de apresentação, e a chave pública junto do cartão. A regra para a página é uma: **com `cardPublicKey`, a compra exige
`card`; com `null`, não pede**. O provedor simulado não cifra nada e responde `null`.

**Retomar não exige digitar o cartão de novo.** Com uma compra por cartão em aberto, a resposta é ela, venha o pedido com
`card` ou sem. Um cartão mandado junto é descartado: a cobrança já foi pedida com o primeiro.

**O nome do portador** aceita letras de qualquer idioma, espaço, apóstrofo, ponto, hífen e `&`. O apóstrofo que o teclado do
celular escreve é trocado pelo comum. Dígitos nunca são aceitos, para que um número de cartão no campo errado não passe; o
cartão de uma empresa com número no nome precisa ser digitado sem ele.

| Situação | O que a lista mostra |
|---|---|
| Provedor simulado | Pix, débito e crédito, sem chave |
| PagBank | Pix e, com a chave, crédito; também débito, onde ele foi ligado (seção 2.9) |
| PagBank sem a chave dos cartões, porque ela nunca foi criada ou ele não respondeu | Só o Pix. Oferecer o cartão faria alguém digitar um que a página não tem como cifrar |
| Ambiente sem provedor | Lista vazia |

A chave fica em memória por uma hora, e uma falha por um minuto, para uma tela aberta por muita gente não virar uma chamada
por pessoa. Se o provedor parar de entregá-la, a última serve por **um dia**: depois de uma troca, o PagBank mantém a anterior
válida por sete. Passado o dia, o cartão sai da lista. A documentação não diz o que ele responde a um cartão que já não abre, e
uma resposta que não prova a recusa prenderia a organização.

**Uma aprovação na criação ainda não ativa o PRO.** Ela só diz que a cobrança existe: o pagamento fica em `PROCESSING`, e quem
confirma é a consulta autenticada, com o valor na mão, como em qualquer outro meio. A rotina pergunta cerca de um minuto depois,
e a tela que lê o pagamento antecipa a pergunta para segundos.

| O que o PagBank responde | O pagamento |
|---|---|
| `PAID` ou `IN_ANALYSIS` | `PROCESSING`, até a consulta decidir |
| `DECLINED` | `DECLINED` na mesma resposta; a organização pode tentar de novo na hora |
| `WAITING`, ou uma situação desconhecida | `PROCESSING`: a cobrança existe, e a rotina pergunta por ela |
| Nada, ou algo que não prova o que houve | `PROCESSING` sem referência. **O tempo não encerra um cartão:** a compra espera a notificação ou um operador (seção 4.6) |

**O motivo da recusa fica no log, e não na resposta.** Ele diz se o cartão está vencido, sem limite ou com o código errado, e é
exatamente o que um programa que testa cartões roubados precisa ler. Só entra no log o código de cinco dígitos; o texto do
banco que o acompanha, não.

**O que só o sandbox responde** (`EXT-03`): onde vai o nome do portador, que a referência da API põe dentro do cartão e o guia de
cartões um nível acima; e se a validade em claro, marcada como obrigatória no esquema e ausente nos exemplos com cartão
cifrado, faz falta. Seguimos a referência para o nome e os exemplos para a validade.

**Limites:**

- **Não é homologação.** Nenhuma chamada chegou ao PagBank: as provas usam um servidor local que responde como a
  documentação dele. Só o sandbox confirma os campos exigidos, a idempotência e o formato do prazo.
- **Quem compra não sabe por que o PagBank recusou.** Um documento com dígitos certos que ele não aceite, como um CNPJ com
  letras, que a documentação dele não menciona, termina como `CANCELED`, igual a um provedor fora do ar. O código do
  erro fica no log.
- **Uma conexão que o PagBank fecha no instante do envio é uma dúvida,** mesmo que nada tenha chegado. É seguro, e só
  inconveniente.
- **Um pedido nosso com duas cobranças não se resolve sozinho.** Nada indica que o PagBank faça isso; se fizer, um `ERROR`
  chama quem opera, e a compra fica bloqueada até lá.
- **O prazo que vale é o que o PagBank devolve.** Se ele diferir em mais de um minuto do pedido, um `WARN` registra os dois.

### 2.9 O cartão de débito pelo PagBank (`PAY-09`)

**Vem desligado.** No débito, o banco do cliente autentica quem está com o cartão (3DS), e o desafio abre endereços que o
PagBank não lista e que a política de conteúdo da página bloquearia. O que fazer com isso é a decisão `GOV-22`, a tomar com o
que o sandbox mostrar. Até lá, `NEXUS_PAGBANK_DEBIT_CARD=true` só serve para observar o desafio, no sandbox ou num
laboratório: com ele, a política da página de contratação deixa de ser imposta e passa a só relatar o que recusaria
([ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 11). Desligado, o meio não aparece entre as opções, e
comprar por ele ou abrir uma autenticação responde `422 payment.method_unavailable` sem chamar o provedor.

```mermaid
sequenceDiagram
    autonumber
    participant P as Página
    participant N as Nexus
    participant B as PagBank e banco do cliente
    P->>N: POST …/card-authentications
    N->>B: Abre a sessão, com o token da conta
    N-->>P: session e expiresAt
    P->>B: Cartão e dados de quem paga, pela biblioteca oficial
    B-->>P: Identificador da autenticação
    P->>N: POST …/payments, com card.authenticationId
    N->>B: Cria a cobrança com a autenticação
```

**O Nexus não vê o desafio.** Ele abre a sessão, que o token da conta exige, e recebe de volta só o identificador. Nome,
e-mail, telefone e endereço, que o banco pede para autenticar, vão da página para a biblioteca e não passam por aqui
(`GOV-19`): mandá-los na compra responde `400 payment.unexpected_field`.

**Abrir uma autenticação não é comprar.** Nada é gravado, nada é cobrado, e nenhum pagamento fica em aberto: quem desiste no
meio do desafio não prende a organização. Por isso a rota não pede `Idempotency-Key`, e a sessão que venceu, depois de 30
minutos, é trocada por outra. Cada sessão é uma chamada ao provedor em nome da conta, então só o Proprietário a abre, dez
de uma vez e 40 por hora ([limites](../security/RATE_LIMITING.md)).

**A sessão é uma credencial,** e a autenticação também: nenhuma das duas é gravada nem aparece em log, trace, métrica ou
auditoria, e a resposta proíbe o navegador de guardá-la.

| O que chega na compra por débito | O que acontece |
|---|---|
| Nenhum `card` | `400 payment.card_required` |
| `card` sem `authenticationId`, ou com um texto que não tem a forma de um | `400 payment.card_authentication_required`, antes de existir um pagamento |
| `authenticationId` acima de 40 caracteres | `400 request.validation_failed`, com o campo e sem o valor |
| `authenticationId` numa compra por crédito | `400 payment.unexpected_field`: cobrar sem usá-lo faria quem comprou achar que o banco a garantiu |

**Só a forma é conferida aqui.** Se a autenticação foi aprovada, e por quem, só o PagBank sabe, e ele decide ao receber a
cobrança. Daí em diante o débito segue as regras do crédito (seção 2.8): a aprovação só ativa o PRO depois da consulta, a
recusa libera a organização na hora, e uma resposta que se perde a mantém bloqueada.

**Na página,** a confirmação toma o lugar do formulário, com a desistência sempre à mão, e nenhum dos finais ruins dela vira
pagamento: banco que não atende, cartão sem débito pela internet, tempo esgotado. Em todos, a escolha do meio volta
([interface](WEB_FRONTEND.md), seção 3.11).

**No pedido,** o débito leva a autenticação e não leva parcelamento nem captura, que a documentação diz não existirem nele.

**O que só o sandbox responde** (`EXT-03`), além do que vale para o crédito: se o cartão cifrado é aceito junto com a
autenticação do próprio PagBank, que nenhum exemplo mostra; se faz falta o `eci`, obrigatório no esquema e ausente do exemplo; se
o pedido precisa repetir nome, e-mail ou telefone; e quais endereços o desafio abre.

## 3. Confirmar e ativar o PRO (`PAY-04`)

`ConfirmPaymentUseCase` recebe um pagamento e uma organização, e mais nada: **quem chama não diz que foi
pago**. Só o provedor diz, consultado naquele momento. Por isso a mesma rotina pode ser disparada por uma
notificação, por uma varredura ou por alguém olhando a página, quantas vezes for, sem que nenhum deles
precise ser confiável.

### 3.1 A ordem

1. **Ler o pagamento**, em transação curta e só de leitura. De outra organização, ele não existe.
2. **Perguntar ao provedor sem nenhuma transação aberta.** Um pagamento já confirmado só é perguntado quando o
   próprio provedor anunciou algo sobre ele (seção 4.8): o que poderia mudá-lo, um estorno, é procedimento e não
   automação (`GOV-39`). Um que terminou sem pagamento é sempre: é assim que se descobre um dinheiro que chegou
   tarde.
3. **Aplicar a resposta numa única transação**, nesta ordem obrigatória (ADR-006): lock do plano da organização
   (`usage`), lock do pagamento, leitura da hora do banco, decisão sobre o pagamento **como ele está agora**,
   gravação do pagamento, criação do período e eventos de auditoria. Uma falha em qualquer passo desfaz todos,
   e o pagamento volta a poder ser confirmado.

A consulta com uma transação aberta não é só proibida por escrito: a porta do provedor recusa a chamada antes de
sair daqui, para que um chamador futuro que esqueça disso falhe no primeiro teste em vez de segurar locks em
operação.

O lock do plano é o mesmo da contratação e da criação de projetos. É ele que impede que alguém compre de novo
enquanto o período está nascendo, e que faz o sexto projeto ser aceito no instante seguinte à confirmação.

### 3.2 O que cada resposta faz

| O provedor mostra | Aqui | Resultado |
|---|---|---|
| Pago, com valor e moeda exatos | `CONFIRMED`, período PRO de 30 dias a partir da hora da confirmação | `ACTIVATED` |
| O mesmo, com um PRO já em vigor | `CONFIRMED`, **sem segundo período**, e a divergência `DUPLICATE_PAYMENT` para devolver | `CONFIRMED_WITHOUT_PERIOD` |
| Pago, com outro valor, outra moeda ou outra cobrança; ou pago depois de encerrado aqui | O estado não muda, nada é ativado, a divergência fica gravada uma vez | `DIVERGENCE_RECORDED` |
| Recusado ou cancelado | `DECLINED`, `CANCELED`, ou `EXPIRED` se o prazo do Pix já passou | `CLOSED_UNPAID` |
| Ainda à espera, e a validade do Pix acabou há mais de dois minutos quando a pergunta foi feita | `EXPIRED`: a organização pode comprar de novo | `CLOSED_UNPAID` |
| Ainda à espera, ou já aplicado | Nada | `UNCHANGED` |
| Ainda à espera, sobre uma cobrança que o provedor acabou de anunciar e que ninguém mais consultaria: a de um pagamento encerrado sem dinheiro, ou uma segunda cobrança | Nada, e continua a ser perguntado (seção 4.8) | `NOT_KNOWN` |
| Nada: fora do ar, resposta desconhecida, ou pagamento sem referência para perguntar | Nada. A exceção é o Pix sem referência já vencido, que expira pelo relógio (seção 4.1) | `NOT_KNOWN` |
| Recusado ou cancelado, e aqui está confirmado | O pagamento continua `CONFIRMED` e o PRO continua valendo: um desfecho não volta atrás. A contradição fica gravada e chama uma pessoa (seção 4.6) | `CONTRADICTED` |
| O mesmo, com a contradição já esperando por uma pessoa, ou com a saída do dinheiro já registrada: devolução, contestação ou, num pagamento em duplicidade, o tratamento da divergência dele | Nada: não é novidade | `UNCHANGED` |

**Toda resposta diz de qual pagamento é a cobrança**, e é isso que vale. Se o provedor mostrar a cobrança que o
pagamento conhece como sendo de **outro**, a confirmação falha e nada é gravado: ninguém sabe de quem é aquele
dinheiro, e gravá-lo aqui seria inventar um dono. Se a cobrança foi só indicada, por um operador ou por uma
notificação, ela é ignorada, com um `WARN`: quem indicou se enganou.

**Um pagamento que não conhecia a própria cobrança passa a conhecê-la** quando o provedor responde sobre ela,
qualquer que seja a resposta. Um cartão que se perdeu e foi recusado se encerra sozinho e libera a organização.
**Uma segunda cobrança do mesmo pagamento nunca toma o lugar da primeira:** se foi paga, vira a divergência
`ANOTHER_CHARGE`; se foi recusada, não diz nada sobre o pagamento.

**Organização suspensa** recebe o período que pagou e continua suspensa (`GOV-39`): são assuntos diferentes.

### 3.3 Uma ativação, por três barreiras

| Barreira | O que faz |
|---|---|
| Lock do plano e do pagamento | As confirmações andam em fila; a segunda encontra `CONFIRMED` e não faz nada |
| `CONFIRMED` é final | No domínio e no trigger do banco |
| Um período por pagamento | Índice único `subscriptions_one_period_per_payment`: mesmo com um defeito nos locks, o segundo período é recusado |

O banco também recusa um período PRO sem pagamento, um pagamento de outra organização e um PRO sem fim. Ele **não**
confere se o pagamento está `CONFIRMED`: isso é do caso de uso, e o verificador de recuperação procura os dois
desencontros (pago sem período, período sem pagamento) depois de cada restauração.

### 3.4 Quem fica sabendo

- **A trilha de auditoria**, com autor `SYSTEM`: ninguém da organização confirmou o pagamento, foi a plataforma.
  O banco marca esse autor sozinho, pela ausência de uma pessoa; a aplicação não tem permissão para escolhê-lo.
- **Proprietário e Administrador veem que o plano foi ativado** (`subscription.activated`) e, no fim dos 30 dias, que
  acabou (`subscription.expired`, [planos e limites](ENTITLEMENTS.md), seção 3.3), com o identificador do
  período. O evento não leva ao pagamento, e os `payment.*` continuam fora da consulta geral
  ([auditoria](AUDIT.md), seção 5.1).
- **A operação**, por um `WARN` com o identificador do pagamento a cada divergência ou contradição nova, depois do
  commit, pela contagem dos eventos em `nexus_audit_events_total` e pelos indicadores da seção 4.5.

### 3.5 Limites desta entrega

- **Não há rota que confirme um pagamento**, de propósito: o navegador nunca o faz. Quem pergunta ao provedor é a
  reconciliação (seção 4) ou uma compra por outro meio, sobre a cobrança que estava em aberto (seção 2.1).
- **Uma contradição só é conhecida quando o provedor anuncia algo.** Um pagamento confirmado não volta a ser perguntado
  por conta própria (seção 4.1), então a negativa só chega depois de uma notificação sobre aquela cobrança, e receber
  notificações de verdade depende do `EXT-04`.
- **Uma devolução parcial não é uma contradição.** No contrato do PagBank ela deixa a cobrança `PAID`, e só a total a leva
  a `CANCELED` (ADR-007). O adaptador do PagBank desconta o que foi devolvido, e a diferença aparece como
  `AMOUNT_MISMATCH` (seção 2.7), mas só quando o provedor anuncia algo sobre a cobrança.
- **A hora é a do relógio do banco, e nada trata um recuo dele.** Se o relógio do servidor for atrasado logo depois de
  uma ativação, o período recém-criado fica no futuro até a hora alcançá-lo: nesse intervalo a organização é vista
  como FREE, e um segundo pagamento confirmado então ganharia outro período. É improvável, porque exige um ajuste
  brusco do relógio e dois pagamentos da mesma organização, e fica registrado como limite conhecido.
- **Devolver dinheiro é procedimento**, feito por uma pessoa no painel do provedor. O sistema registra que há o que
  devolver e, depois, que foi devolvido (seção 4.6).
- **Voltar a aplicação para antes do `PAY-04` depois da primeira ativação** quebraria a consulta da trilha: aquelas
  versões não conhecem o autor `SYSTEM`. Desde a reconciliação, a primeira ativação pode acontecer a qualquer momento.
- **A migration falha se existir um período PRO inserido à mão**, sem pagamento. É o comportamento desejado: nenhum
  caminho da aplicação cria um.

## 4. Reconciliar (`PAY-06`)

Uma rotina dentro da aplicação pergunta ao provedor, por conta própria, sobre os pagamentos que ainda podem
mudar, e aplica cada resposta pela confirmação da seção 3. Com ela, uma contratação chega ao desfecho sem
depender de notificação, de alguém com a página aberta ou de a aplicação ter ficado no ar o tempo todo.

A cada dez segundos ela busca até vinte pagamentos com a consulta vencida, o mais atrasado primeiro, e os
trata um a um. Uma falha num deles é contada, vai para o log com o identificador e não impede os outros.

### 4.1 Quando perguntar de novo

| Situação do pagamento | Próxima pergunta |
|---|---|
| Recém-criado | Um minuto depois |
| Sem desfecho | Depois de tanto tempo quanto ele já tem de vida: 1, 2, 4, 8 minutos, até o máximo de uma hora. Não há limite de tentativas: desistir deixaria a organização sem poder comprar e ninguém mais perguntando |
| Pix prestes a vencer | No instante em que pode ser dado como não pago: a validade mais dois minutos. A espera crescente não passa por cima dele |
| Pix que terminou sem pagamento | Continua, no mesmo ritmo de no máximo uma hora, até uma última pergunta 24 horas depois da validade: é assim que um dinheiro tardio aparece |
| Cartão recusado ou cancelado, pagamento confirmado, Pix sem referência já encerrado | Nenhuma: não há mais o que descobrir, ou não há a quem perguntar |
| Um operador informou a cobrança (seção 4.6) | Na hora, e a espera recomeça de um minuto. Um pagamento já encerrado é acompanhado por 24 horas a partir daí; um confirmado, não |
| O provedor anunciou algo sobre uma cobrança dele (seção 4.8) | Na hora, respeitada a pausa de quinze segundos, qualquer que seja a situação do pagamento. Encerrado ou confirmado, uma resposta basta. Enquanto ela não vem, a espera dobra |
| A última pergunta não teve resposta | Outra depois de tanto tempo quanto já se passou: um dia, dois, quatro. O provedor pode ter ficado fora do ar, e uma cobrança digitada errado quase não custa nada |

A regra é do domínio (`PaymentCheck`). O **Pix vencido e não pago libera a organização**: passados os dois
minutos de margem, se o provedor ainda o mostra à espera, ele vira `EXPIRED`. Se o provedor não responde, ele
continua em aberto. Um Pix cuja criação ficou sem resposta expira só pelo relógio, porque o código se perdeu com
a resposta e ninguém o recebeu. Se o provedor anunciou uma cobrança dele e não responde sobre ela, o relógio espera um
dia, porque o dinheiro pode estar ali; mais do que isso deixaria a organização sem poder comprar e sem ninguém que
pudesse encerrar o Pix. **Um cartão nunca é encerrado pelo tempo:** ele pode ter sido cobrado.

### 4.2 Duas instâncias, e uma queda no meio

Cada pagamento tem uma linha em `payment_checks`, com a hora da próxima pergunta. Quem vai perguntar **remarca a
próxima antes de chamar o provedor**, numa transação curta. Daí saem as três garantias:

- **Duas instâncias não pegam a mesma pergunta.** A segunda encontra a linha travada, ou já remarcada, e passa ao
  próximo pagamento sem esperar.
- **Uma queda só adia.** Nada fica reservado para alguém liberar: a pergunta seguinte já está marcada.
- **Um pagamento que sempre falha não trava a fila.** Ele volta na hora dele, e não na frente dos outros. Um que nem
  pode ser lido, e para o qual nada foi remarcado, é adiado por um minuto em outra transação.

Um pagamento com cobranças anunciadas (seção 4.8) tem mais de uma pergunta na mesma vez. **Uma que falhe não cala as
outras**, que são sobre outro dinheiro: todas são feitas, o que mudaram fica gravado, e a primeira falha é a que a rotina
registra. Na métrica, essa vez conta só como falha.

Se duas respostas sobre o mesmo pagamento chegarem juntas mesmo assim, valem as três barreiras da seção 3.3. A
linha nasce por trigger, no comando que cria o pagamento: nenhum caminho da aplicação cria uma cobrança que
ninguém vá consultar.

### 4.3 Quem está com a página aberta

Consultar um pagamento em aberto **não chama o provedor**: antecipa a próxima pergunta da rotina, com uma pausa
mínima de quinze segundos entre duas perguntas sobre o mesmo pagamento. Quem acabou de pagar vê o resultado em
segundos, e uma página que consulta sem parar não gera mais perguntas do que uma que consulta a cada quinze.
Antecipar é cortesia: se não for possível, quem consultou recebe o pagamento do mesmo jeito.

### 4.4 Trabalho sem pessoa

A rotina não tem usuário nem organização. O que isso exigiu, e como fica limitado:

- **Descobrir o que fazer.** `lookup.payments_to_check` devolve só os identificadores dos pagamentos vencidos, no
  máximo cem. Foi a primeira função restrita a listar linhas de várias organizações, e a emenda ao
  [ADR-013](../adr/ADR-013-lookup-function-ownership.md) aguarda confirmação do responsável.
- **Entrar na organização.** `SystemTenantAccess` cria um contexto sem pessoa, papel ou permissão, confinado por
  RLS como qualquer outro. Duas regras de arquitetura o cercam: só as rotinas citadas pelo nome podem pedi-lo (esta, a
  que registra o fim do PRO, em [planos e limites](ENTITLEMENTS.md), e a que recebe uma notificação, seção 4.8), e cada
  uma só pode ser chamada do seu próprio adapter: um agendador, ou o endpoint que prova quem enviou a mensagem. Nenhum
  controller que atende pessoas chega a ele, nem por dentro do módulo. Uma organização suspensa não é recusada: o que
  ela pagou é confirmado (`GOV-39`).

### 4.5 Quem fica sabendo

- **A operação**, por indicadores reunidos no painel "Pagamentos"
  ([observabilidade](../operations/OBSERVABILITY.md), seção 3). Nenhum diz qual pagamento, de quem ou quanto:

| Pergunta | Métrica |
|---|---|
| Aprovação, recusa e expiração, por meio | `nexus_payments_outcome_seconds_count`, por `outcome` |
| Tempo até a confirmação | `nexus_payments_outcome_seconds_bucket`, com `outcome="confirmed"` |
| Pagamentos pendentes, e os que passaram da hora (quinze minutos além da validade do Pix, ou da criação do cartão) | `nexus_payments_open`, `nexus_payments_overdue` |
| Divergências, e a duplicidade entre elas | `nexus_payments_divergences_total`, por `reason`; `nexus_payments_divergences_untreated` |
| Confirmados que o provedor passou a negar | `nexus_payments_contradictions_untreated` |
| O que a reconciliação mudou | `nexus_payments_checks_total` |
| Falhas e demora do provedor | `nexus_payments_provider_requests_seconds_count`, por `outcome`, e `nexus_payments_provider_requests_max_seconds` |
| Notificações recusadas | `nexus_payments_notifications_total`, com `result="refused"` |
| Ativações do PRO | `nexus_audit_events_total`, com `action="subscription.activated"` |

- **Quem estiver olhando os alertas**, que são sete. Cinco levam ao runbook do
  [pagamento sem desfecho](../operations/runbooks/payment-without-outcome.md): pagamento sem desfecho, rotina parada,
  consultas que falham, provedor que não atende e notificações recusadas. Dois levam ao do
  [tratamento](../operations/runbooks/payment-treatment.md): divergência sem tratamento e pagamento confirmado que o
  provedor passou a negar.
- **O log**, com um `INFO` por pagamento resolvido, outro por cobrança consultada antes de uma compra por outro meio
  (essa consulta não entra em `nexus_payments_checks_total`, que é da rotina), e um `WARN` quando o provedor recusa ou cancela uma cobrança já
  confirmada aqui (`CONTRADICTED`): pode ser o dinheiro saindo.

### 4.6 O que uma pessoa resolve

Cinco situações dependem de algo que só existe fora da plataforma: o painel do provedor ou o banco de quem pagou. Um
**operador de pagamentos** apura lá e registra aqui, por funções do banco
([runbook](../operations/runbooks/payment-treatment.md)):

| Ato | O que muda na plataforma |
|---|---|
| Tratar uma divergência: o dinheiro voltou, ou não havia o que devolver | A divergência sai da lista e do alerta. Se o pagamento só estava em aberto por causa daquele dinheiro, é encerrado e a organização volta a poder contratar |
| Registrar a devolução ou a contestação (chargeback) de um pagamento confirmado | O pagamento continua `CONFIRMED`, porque foi. O período que ele comprou, se ainda corre, vira `SUSPENDED`: a organização volta ao limite do FREE sem perder nada ([ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md)) |
| Registrar que um pagamento contradito continua pago | A contradição sai da lista e do alerta. Nada muda no pagamento nem no PRO. Se o dinheiro saiu, o ato é o de cima; num pagamento em duplicidade, que não comprou período, é o tratamento da divergência dele |
| Informar uma cobrança: a de um cartão cuja resposta se perdeu, ou a que o pagamento já conhece, quando o dinheiro apareceu depois da última pergunta | Nada: é uma alegação. A rotina pergunta ao provedor sobre ela, e só a resposta dele vale |
| Declarar que esse cartão não foi cobrado | O pagamento é encerrado e a organização volta a poder contratar |

**Nenhum ato move dinheiro, confirma um pagamento ou ativa o PRO.** Isso não depende de as funções estarem certas: a
role que as executa só consegue gravar `CANCELED` num pagamento e `SUSPENDED` num período, porque a policy de cada
tabela recusa qualquer outro valor.

Como cada ato é protegido:

- **Quem age é o login da sessão**, nunca um argumento, e ele precisa ser de um operador cadastrado e ativo. Pagamentos
  e suspensão de organizações são grupos separados, dados a uma pessoa um por um.
- **Registro, mudança e auditoria são uma transação só.** Sem o evento de auditoria, nada muda.
- **O registro não se altera nem se apaga**, e não aceita texto livre: guarda a referência do chamado, onde está a
  explicação. Nenhum dado do pagador chega a ele.
- **A alegação fica separada da referência do pagamento** (`payment_checks.located_charge`). A referência nunca é
  trocada depois de conhecida, então um número digitado errado esconderia o certo para sempre. Ela só é gravada quando o
  provedor responde que aquela cobrança é deste pagamento.

O Proprietário e o Administrador veem na auditoria que o plano foi interrompido (`subscription.suspended`), sem o
motivo. Os cinco eventos financeiros (`payment.divergence_treated`, `payment.refund_recorded`,
`payment.chargeback_recorded`, `payment.charge_located`, `payment.contradiction_dismissed`) ficam fora da consulta
geral, como os demais.

**Por que a plataforma não decide sozinha sobre um pagamento contradito.** A mesma resposta serve ao dinheiro que saiu e
a uma consulta antiga ou errada. Interromper o PRO por ela tiraria o serviço de quem pagou; ignorá-la deixaria o PRO sem
dinheiro. A regra comercial aprovada é preservar o histórico e a assinatura até uma pessoa apurar, e é o que o alerta
pede. O Proprietário não vê a contradição no histórico: ainda não é um fato sobre o dinheiro dele. Ele vê a devolução ou
a contestação, se houver uma.

### 4.7 Limites desta entrega

- **Não há tela nem rota para o operador**, de propósito: é uma operação rara, com login próprio no banco, como a
  suspensão de organizações (`GOV-35`).
- **A organização não é avisada pela plataforma** de que o plano foi interrompido, porque não há envio de mensagens. O
  runbook manda avisar o Proprietário.
- **Duas decisões de produto continuam abertas** ([ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md)):
  se um período interrompido pode voltar, e se uma contestação deve impedir nova contratação. Hoje a resposta é não,
  para as duas.
- **As perguntas de uma rodada são feitas em sequência.** Um provedor lento atrasa a fila de todas as organizações.
  Cada chamada ao PagBank dura no máximo 10 segundos, e a aplicação não sobe com mais que isso: com o provedor mudo, vinte
  delas tomam pouco mais de três minutos, longe dos dez em que o alerta de rotina parada dispararia com ela andando.
- **Dinheiro que apareça mais de 24 horas depois da validade não é procurado.** Só a notificação (seção 4.8) ou a
  conferência com o extrato do provedor o acharia. Quem o achar informa a cobrança (seção 4.6), e ele é registrado.
- **Uma cobrança conhecida sobre a qual o provedor nunca se decide mantém a organização sem poder contratar.** Nenhum
  operador pode encerrá-la: aqui ninguém sabe se ela será paga. O alerta fica aceso, e a saída é o provedor.
- **Trocar o provedor de um ambiente exige zero pagamentos em aberto do anterior.** O novo não conhece as cobranças do
  outro: elas nunca teriam resposta, e a organização não poderia contratar. É condição para ligar o PagBank
  onde o simulado já foi usado, e só acontece fora de produção, que recusa o simulado. Antes da troca, esta
  consulta precisa voltar vazia, com o provedor novo no lugar de `PAGBANK`:

  ```sql
  select provider, status, count(*)
    from public.payments
   where status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING') and provider <> 'PAGBANK'
   group by provider, status;
  ```

- **A devolução e a contestação aparecem no histórico (seção 2.6), e não na leitura de um pagamento só**, que
  continua `CONFIRMED`. Essa leitura serve a quem acompanha uma contratação em andamento.
- **Com o provedor simulado no cenário padrão, todo Pix é pago sozinho**: a rotina o confirma em cerca de um minuto,
  ou em segundos se a página o consultar, e o PRO é ativado. Nos cenários de espera isso não acontece.

### 4.8 O que o provedor avisa (`PAY-05`)

`POST /webhooks/payments/pagbank` recebe as notificações do PagBank. **Uma notificação é um motivo para perguntar, e
nunca uma resposta:** ela não confirma, não recusa e não ativa nada. O que ela acrescenta à rotina:

- **O resultado chega antes.** A próxima pergunta vem para agora, em vez de esperar a sua hora.
- **A cobrança perdida é encontrada.** Quando a resposta da criação se perde, só o provedor sabe o número da cobrança. A
  notificação o traz junto com o nosso identificador, e um cartão que ficaria bloqueado até uma pessoa procurar no
  painel do provedor chega ao desfecho sozinho.
- **O que aparece fora do prazo é visto:** dinheiro mais de 24 horas depois da validade, uma segunda cobrança do mesmo
  pagamento, uma cobrança confirmada aqui que o provedor passou a mostrar como cancelada.

**A ordem do que acontece:**

1. **Quem enviou.** A prova é conferida sobre os bytes que chegaram, antes de qualquer decisão sobre a mensagem. Sem ela,
   `401`, e nenhum pagamento é procurado. Uma sessão aberta no navegador ou um token da API não contam: nem são lidos.
2. **De qual cobrança se trata.** Da mensagem saem dois identificadores, o da cobrança e o nosso, e mais nada. Nome,
   documento, e-mail e endereço de quem pagou não são lidos, gravados nem registrados. O estado e o valor também não:
   o que ninguém lê não pode ser acreditado por engano.
3. **De qual organização.** Pela associação que a plataforma gravou ao criar a cobrança; sem ela, pelo nosso
   identificador. Nunca por algo que a mensagem afirme sobre a organização.
4. **Anotar e responder `204`.** A cobrança fica em `payment_notifications` e a próxima pergunta é antecipada, numa
   transação só. O provedor não é chamado aqui: a resposta dele pode levar segundos, e uma rajada de mensagens viraria uma
   rajada de consultas.
5. **A rotina pergunta**, primeiro sobre as cobranças anunciadas e depois sobre a do próprio pagamento, e aplica cada
   resposta pela confirmação da seção 3, onde estão as validações de referência, valor e moeda. A cobrança que um
   operador informou é sempre perguntada, mesmo que uma anunciada esteja sem resposta.

**Mensagem repetida ou fora de ordem não tem efeito próprio.** A mensagem oficial não traz identificador de evento, então
não há por onde reconhecer uma repetição, e nem é preciso: oito cópias encontram a mesma linha e provocam a mesma
pergunta. A anotação só é dada por respondida se nada novo chegou desde que a pergunta foi feita.

**Uma prova em vigor, escolhida na configuração.** O PagBank documenta dois mecanismos, em produtos diferentes.
`NEXUS_PAGBANK_NOTIFICATION_PROOF` diz qual vale nesta instalação:

| Valor | Onde o PagBank o documenta | Como prova | Credencial exigida |
|---|---|---|---|
| `x-authenticity-token` | **API de Pedidos**, a que usamos: "Confirmar autenticidade da notificação" | SHA-256 do token da conta, um hífen e o corpo | `NEXUS_PAGBANK_TOKEN`: o token da conta, um segredo |
| `x-payload-signature` | API de Notificação, outro produto | Assinatura `SHA256withECDSA` do corpo | `NEXUS_PAGBANK_WEBHOOK_PUBLIC_KEYS`: as chaves públicas do tipo `webhook`. Duas, enquanto o provedor troca a dele |
| `none`, o padrão | | Toda notificação é recusada | Nenhuma |

- **O mecanismo que não foi escolhido não prova nada**, mesmo com a credencial dele presente e um valor correto no
  header. O token da conta também serve para chamar o provedor: configurá-lo para isso não pode abrir este endereço.
- **Escolher sem a credencial, ou com uma chave ilegível, impede a aplicação de subir.** A alternativa seria recusar toda
  notificação e só descobrir depois.
- **Pela documentação, o valor para as notificações de um pedido é `x-authenticity-token`.** Só o sandbox confirma o que a
  conta entrega. Se for o outro, muda a configuração, e não o código.

| Situação | Resposta | `result` da métrica |
|---|---|---|
| Cobrança anotada | `204` | `recorded` |
| Autêntica, e nenhum pagamento daqui tem aquela cobrança | `204`, igual à anterior: a resposta não diz se um pagamento existe | `unknown_charge` |
| Autêntica, e o pagamento já tem cinco cobranças esperando resposta | `204` | `too_many_charges` |
| Autêntica e sem cobrança que se possa consultar | `204` | `unrecognized` |
| Sem prova | `401 auth.authentication_required` | `refused` |
| Evento posterior à venda (`notificationCode`, `notificationType`) | Com prova, `204`; sem prova, `401`. Nos dois casos, sem efeito | `post_transactional` |
| Não foi possível gravar | `5xx` | `failed` |
| Corpo acima de 64 KB, de qualquer tipo, ou limite de requisições anônimas por endereço | `413`, `429` | não chega a ser contada |

O limite de cinco protege a fila: cada cobrança anotada é uma pergunta a mais em toda consulta daquele pagamento. A
cobrança que o pagamento conhece como sua nunca é barrada por ele.

**Limites:**

- **Nada foi recebido do PagBank de verdade.** Faltam a conta de sandbox (`EXT-03`) e uma URL HTTPS pública (`EXT-04`). As
  provas usam chaves geradas pelos testes e o formato da documentação oficial.
- **Estorno, contestação e cancelamento posteriores não são percebidos por este caminho.** O provedor os avisa no formato
  da API anterior: um código opaco, que não diz de qual cobrança se trata, sem prova documentada de quem enviou. Sem a
  prova em vigor, a mensagem é recusada como qualquer outra. Aceita ou não, é contada e registrada, sem o código, e o
  caso é visto no painel do provedor ([runbook](../operations/runbooks/payment-treatment.md)). **O que o provedor faz com
  o `401` nesse formato não está documentado:** se ele deixar de enviar, perde-se um lembrete, e nenhum dado.
- **Um Pix sem referência que vence no instante em que a cobrança é anunciada** pode ser encerrado primeiro. O dinheiro
  aparece em seguida como `LATE_PAYMENT`, para uma pessoa devolver.
- **O que se perde com uma notificação que não chega** (entrega falha, `5xx`, `429`) depende do pagamento. O que está em
  aberto e conhece a sua cobrança é perguntado de qualquer forma. Os outros só têm este caminho automático: o que não
  sabe qual é a sua cobrança, uma segunda cobrança, e uma mudança depois de confirmado. Se o provedor não reenviar,
  resta um operador.
- **Atrás de um proxy, o limite por endereço precisa enxergar o endereço de quem envia.** Sem isso, qualquer um gastaria
  a cota do provedor ([limites](../security/RATE_LIMITING.md)).

## 5. Tabelas

Changesets em `payments/payments.sql`, `payments/payment-checks.sql`, `payments/payment-treatments.sql`,
`payments/payment-history.sql`, `payments/payment-notifications.sql` e `payments/payment-contradictions.sql`. As sete
seguem a forma canônica: `ENABLE` + `FORCE`, uma policy por `tenant_id` com `USING` e `WITH CHECK`, chaves compostas.

### 5.1 `payments`

| Coluna | Regra |
|---|---|
| `tenant_id`, `id` | Chave `(tenant_id, id)`; `id` UUID v4 gerado no servidor. É também a referência enviada ao provedor, e dela deriva a chave de idempotência usada lá |
| `requested_by` | FK composta `(tenant_id, requested_by) → memberships`: quem pediu é (ou foi) membro desta organização |
| `plan_code`, `period_days`, `amount_cents`, `currency` | Copiados do catálogo na criação: mudar o preço depois não muda o que foi comprado. FK para `plans`; `FREE` recusado; centavos inteiros e positivos; só `BRL` |
| `method` | `PIX`, `DEBIT_CARD` ou `CREDIT_CARD` |
| `status` | Os sete estados ([máquina de estados](data/state-machines.md), seção 2); nasce `CREATED`, e a aplicação não escolhe outro |
| `provider` | `PAGBANK` ou `SIMULATED`: uma cobrança do provedor simulado nunca é consultada no real, nem o contrário |
| `provider_reference` | O identificador da cobrança no provedor. Aprendido uma vez, inclusive depois do desfecho, e nunca trocado |
| `idempotency_key`, `payload_hash` | A chave do cliente (16 a 128 caracteres) e o SHA-256 do plano e do meio de pagamento, para distinguir repetição de chave reutilizada. Nenhum dado do pagador entra no hash |
| `pix_code` | O Copia e Cola, para o pagador voltar a ele depois de fechar a página. Só num Pix sem desfecho: a instrução que encerra a cobrança o apaga |
| `expires_at`, `confirmed_at` | Prazo, só no Pix e o do provedor; instante da confirmação, só em `CONFIRMED` |
| `version`, `created_at`, `updated_at` | Do banco. Toda alteração move a versão em um |

**As invariantes do domínio estão repetidas em constraints**, uma para cada regra: só o Pix tem prazo, só o
Pix espera ou expira, o que pode ser pago tem referência, a confirmação e o seu instante andam juntos. Um
escritor que ignore o domínio é recusado do mesmo jeito.

O índice `payments_history (tenant_id, created_at desc, id desc)` tem a ordem do histórico que o Proprietário lê
(seção 2.6). O índice único `payments_identifier_once (id)` acha um pagamento só pelo nosso identificador, que é o que
uma notificação traz quando ninguém conhece a cobrança (seção 4.8).

### 5.2 `payment_status_changes`

Uma linha na criação e uma por mudança de estado, com a versão, o estado anterior, o novo e o mesmo instante
gravado no pagamento. **Quem escreve é um trigger de `payments`, na transação da mudança:** nenhum caminho da
aplicação move um pagamento e esquece o histórico, e nenhum escreve no histórico sozinho.

Ela não diz quem pediu nem por qual requisição. Isso é evento da [trilha de auditoria](AUDIT.md), gravado pelo
caso de uso na mesma transação (seção 2.4).

### 5.3 `payment_divergences`

Dinheiro que o provedor recebeu e que não cabe na cobrança (`GOV-39`): tardio (`LATE_PAYMENT`), de valor ou
moeda diferente (`AMOUNT_MISMATCH`), de uma segunda cobrança do mesmo pagamento (`ANOTHER_CHARGE`) ou pago com
um período PRO já em vigor (`DUPLICATE_PAYMENT`, que só a ativação reconhece).

O provedor mostra o mesmo dinheiro a cada consulta, e o motivo pode mudar nesse meio-tempo. Por isso a
divergência é única por pagamento, referência, valor e moeda: vale o primeiro motivo, e só a primeira vez é
novidade para a auditoria e para o alerta.

A aplicação lê o que o Proprietário vê dela no histórico, e não a referência da cobrança no provedor.

### 5.4 `payment_checks`

Uma linha por pagamento: `next_check_at`, quando perguntar de novo (nulo quando não há mais o que descobrir), e
`checked_at`, a última vez em que alguém pegou a pergunta. Não são colunas de `payments` porque toda alteração de um
pagamento move a versão e a data dele, e ser consultado não muda nada nele. Um índice parcial sobre `next_check_at`
atende a busca do que está vencido.

A migration marcou os pagamentos que já existiam para consulta imediata, menos os confirmados. O trigger que cria a
linha e essa cópia são um changeset só, que segura a tabela `payments` até terminar: nenhum pagamento pode nascer
entre os dois.

`located_charge` e `located_at` guardam a cobrança que um operador diz ser a deste pagamento, e desde quando (seção
4.6). A aplicação as lê e não pode escrevê-las.

### 5.5 `payment_treatments`

Uma linha por ato de um operador: `DIVERGENCE`, `REFUND`, `CHARGEBACK`, `CHARGE_LOCATED`, `NOT_CHARGED` ou `STILL_PAID`,
com quem fez, quando e a referência do chamado, que é também o `correlation_id` do evento de auditoria. O banco garante
sozinho que uma divergência ou uma contradição é tratada uma vez, que um pagamento é devolvido, contestado ou declarado
não cobrado uma vez cada, e que o tratamento, o pagamento e o que ele trata são da mesma organização. **A aplicação não
escreve nela**: um tratamento é o ato de uma pessoa. Lê só o que o histórico mostra e qual contradição foi encerrada, e
não quem fez nem o chamado.

### 5.6 `payment_notifications`

Uma linha por **cobrança anunciada** de um pagamento: a referência no provedor, `received_at`, a última vez em que foi
anunciada, e `answered_at`, quando o provedor respondeu sobre ela depois disso (nulo enquanto falta perguntar).

O modelo previa uma linha por evento (`payment_events`, única por um identificador do evento). A mensagem oficial não
tem esse identificador, e criar um aqui, com um resumo do corpo por exemplo, faria duas mensagens iguais parecerem
diferentes assim que qualquer campo mudasse. Por cobrança, a repetição é reconhecida sozinha, e a tabela cresce com as
cobranças e não com a insistência do provedor. O que se perde é a contagem de mensagens por pagamento; o total está na
métrica.

Não é uma coluna de `payment_checks`, como a cobrança localizada por um operador, porque duas cobranças do mesmo
pagamento podem ser anunciadas com segundos de diferença, e a segunda esconderia a primeira.

### 5.7 `payment_contradictions`

Uma linha por vez em que o provedor passou a negar um pagamento confirmado: o pagamento, o que ele respondeu
(`DECLINED` ou `CANCELED`) e quando. É gravada na transação que ouviu a resposta, com o pagamento trancado, junto com o
evento `payment.contradiction_detected`.

- **Não é só o log**, porque o alerta precisa durar enquanto ninguém cuidou e sobreviver a um reinício.
- **Não é uma divergência**, porque uma divergência é dinheiro que chegou, com valor e moeda. Aqui é o contrário: o
  dinheiro que serviu talvez não esteja mais lá.
- **Só uma espera por vez** em cada pagamento. Enquanto ninguém a apurou, a mesma resposta não é novidade. Depois de
  "continua pago", uma nova negativa abre outra. Depois de uma devolução ou contestação, não: o motivo é conhecido. O
  mesmo vale para um pagamento em duplicidade cuja divergência já foi tratada: o dinheiro dele sai por ali.

A aplicação sabe que há uma esperando, e não lê o que o provedor respondeu nem quando.

## 6. O que só o banco pode garantir

| Garantia | Como | Sem ela |
|---|---|---|
| A mesma chave nunca cria dois pagamentos na organização | Único `(tenant_id, idempotency_key)` | Uma repetição depois de um timeout cobra de novo |
| Uma organização tem uma cobrança sem desfecho por vez, qualquer que seja o meio | Único parcial `(tenant_id)` sobre os três estados em aberto | Duas pessoas, ou duas abas, geram duas cobranças pagáveis |
| Uma cobrança do provedor pertence a no máximo um pagamento | Único parcial `(provider, provider_reference)` | Uma notificação confirmaria o pagamento de outra organização |
| O desfecho não volta atrás | Trigger `payments_guard_change` | Uma notificação antiga desfaz uma confirmação, ou libera outra cobrança |
| Só existem as transições do domínio | O mesmo trigger; um teste compara os 49 pares | O histórico, que ninguém corrige, guardaria uma confirmação que nunca passou pelo provedor |
| Um pagamento dá origem a no máximo um período PRO, da mesma organização | Único parcial e FK `(tenant_id, payment_id)` em `subscriptions` | Um defeito na confirmação daria 60 dias por um pagamento |
| Uma contradição é encerrada uma vez, e por um ato sobre o próprio pagamento | Único parcial `payment_treatments_one_per_contradiction` e FK `(tenant_id, payment_id, contradiction_id)` | Dois operadores a encerrariam com respostas diferentes, ou o alerta de um pagamento apagaria com o ato sobre outro |
| Todo pagamento nasce com a sua primeira consulta marcada | Trigger `payments_schedule_first_check` | Uma cobrança que ninguém jamais consultaria |
| Um operador não confirma um pagamento nem ativa o PRO | As policies de `nexus_payment_operations` só aceitam `CANCELED` em `payments` e `SUSPENDED` em `subscriptions` | Um defeito numa função, ou alguém com acesso a ela, daria o PRO sem dinheiro |
| Nada financeiro é apagado ou reescrito | A role da aplicação não tem o privilégio; triggers recusam também o dono e o superusuário | A evidência de um dinheiro recebido desapareceria |

A gravação de um pagamento novo **espera** quando outra transação está criando ou encerrando a cobrança que
conflita. Se aquela confirma o pagamento, a nova é gravada em seguida, embora a organização acabe de comprar:
**nenhuma constraint relaciona a cobrança nova ao período em vigor.** Por isso o contrato da porta (`PaymentStore.insert`) obriga quem
chama a ler o período vigente **depois** de gravar, na mesma transação, e desistir do pagamento novo se houver
um. A contratação faz isso, e o teste unitário dela confere essa ordem. No PostgreSQL, outro teste a deixa
esperando no lock do plano, que é onde uma confirmação a encontra primeiro, e confere que ela desiste.

Cada alteração compara a versão lida: de oito confirmações simultâneas decididas sobre a mesma versão, uma é
gravada e as outras recebem vazio.

## 7. Privilégios da aplicação

| Tabela | Pode | Não pode |
|---|---|---|
| `payments` | Ler; inserir sem estado, referência, confirmação, versão nem datas; alterar só estado, referência, Pix Copia e Cola, prazo e confirmação | Trocar o que foi comprado, por quem, por quanto e com qual chave; escolher versão ou datas; apagar |
| `payment_status_changes` | Inserir, e só pelo trigger: uma instrução direta é recusada | Ler, alterar, apagar |
| `payment_divergences` | Inserir; ler motivo, valor, moeda e hora | Ler a referência da cobrança no provedor; alterar, apagar |
| `payment_checks` | Ler; inserir sem escolher a hora, que é a do banco; alterar as duas horas | Apagar; trocar o pagamento de uma linha; escrever a cobrança localizada por um operador |
| `payment_treatments` | Ler o ato, a divergência ou a contradição tratada, o resultado e a hora | Ler o operador, o chamado e a cobrança informada; inserir, alterar, apagar |
| `payment_contradictions` | Inserir sem escolher a hora; saber quais existem | Ler o que o provedor respondeu e quando; alterar, apagar |
| `payment_notifications` | Ler; inserir sem escolher a hora; alterar as duas horas | Trocar a cobrança ou o pagamento de uma linha; apagar |
| `subscriptions` | Inserir o período, com início, fim e pagamento; ler o que decide o plano; anotar que o fim já está na auditoria | Alterar plano, datas, situação ou pagamento de um período; apagar; ler qual pagamento o originou |

`PUBLIC` e as demais roles não têm nada. A lista completa é conferida contra o catálogo do PostgreSQL, nos dois
sentidos ([garantia de isolamento](ISOLATION_ASSURANCE.md), seção 1).

**Alternativa descartada para o histórico:** uma função `SECURITY DEFINER` dispensaria o `INSERT` da role da
aplicação, ao custo de uma função privilegiada a mais para revisar. O trigger comum, com a recusa de escrita
direta, dá a mesma garantia sem ampliar privilégio.

## 8. Dados do pagador (`GOV-19`)

Nenhuma coluna é destinada a documento, nome, telefone, e-mail, endereço ou cartão. Um teste compara as colunas
das sete tabelas com uma lista fechada: uma coluna nova falha ali, para alguém fazer essa pergunta. O que se
escreve nas colunas que existem é responsabilidade dos value objects: `PixCode` e `IdempotencyKey` não aparecem
em texto (`toString` devolve `[redacted]`).

A contratação aceita só `plan`, `method`, `payerDocument` e, num cartão, `card`. Um campo que o checkout não prevê é recusado
(`payment.unexpected_field`), e a resposta não repete o campo nem o valor.

**O documento de quem paga** é pedido em todo meio, porque o PagBank o exige em todo pedido. Ele é conferido pelos
dígitos verificadores, passa pela memória até o provedor e termina com a requisição: não vai para tabela, log, trilha,
métrica, trace nem resposta, e `PayerDocument` não aparece em texto. Também não entra na impressão que reconhece a
repetição de uma compra: a mesma chave com outro documento devolve o pagamento original, sem nova cobrança.

**O cartão cifrado e o nome do portador** seguem o mesmo caminho, só nas compras por cartão. O Nexus não consegue abrir o
cartão cifrado, mas ele ainda serve para uma cobrança durante 48 horas, e por isso é tratado como um segredo: `EncryptedCard`
não aparece em texto. A resposta do PagBank traz a bandeira, os seis primeiros e os quatro últimos dígitos, a validade e o
nome: nada disso é lido, e a tela não mostra as pontas do cartão.

### 8.1 O que cada canal mostra de um pagamento

| Canal | O que aparece | O que impede o resto |
|---|---|---|
| Banco | O que a compra precisa. O Copia e Cola, só enquanto o Pix está em aberto | A instrução que encerra o pagamento apaga o código |
| Resposta HTTP | O Copia e Cola, só para o Proprietário, só num pagamento em aberto e nunca no histórico | Papel conferido no caso de uso; as respostas não são guardadas em cache |
| Trilha de auditoria | O ato e o identificador do pagamento | `payment.*` fica fora da consulta geral; o evento não tem campo de texto livre |
| Log | Identificador do pagamento e da cobrança | Ninguém registra o resto, e o `SensitiveDataRedactor` mascara o que escapar: documento, cartão, Copia e Cola, linha digitável, código de barras, credenciais e e-mail |
| Trace | Rota, status, durações e o identificador de correlação | `RedactingSpanExporter`, com o mesmo mascaramento, inclusive na mensagem e na pilha das exceções |
| Métrica | Meio, desfecho, motivo | Rótulos de listas fechadas; nenhum é livre |
| Erro do banco | A constraint que recusou | Com Row-Level Security valendo para quem escreve, o PostgreSQL não cita a linha recusada |
| Artefatos do CI | Relatórios de testes, capturas das telas com o servidor simulado do navegador e dados sintéticos, as últimas linhas de log dos contêineres | Nenhum `.env`, nenhum trace do navegador |
| OpenAPI, README e galeria | Exemplos sintéticos | Conferidos a cada build; as imagens, por uma pessoa antes de publicar |

O Copia e Cola que o provedor simulado devolve começa por "PIX SIMULADO - SEM VALOR" e não paga nada.

**Como isso é provado.** `FinancialDataPrivacyIntegrationTest` faz uma compra, uma confirmação e uma notificação com
valores canário no formato verdadeiro (cartão, documento, Copia e Cola, linha digitável, credencial, nome) e os procura
no log como a imagem o escreve, nos spans exportados, nos rótulos das métricas, nas respostas, na trilha e nas tabelas.
`PagBankPurchaseIntegrationTest` repete a mesma procura (`PlatformWrites`) com o adaptador do PagBank, que recebe o nome e o
documento de quem pagou e, no cartão, o cartão cifrado, o portador e as pontas do número.
`scripts/observability-demo.sh` repete a procura no Loki, no Tempo e no Prometheus em execução.
`PublishedContentPrivacyTest` aplica o mesmo detector ao contrato OpenAPI, ao README, aos documentos que
completam a apresentação (funcionalidades, telas e guia visual), ao texto da galeria e à massa de demonstração.

**Limites:**

- **Nome, endereço e telefone soltos num texto não têm forma que se reconheça.** Eles ficam de fora porque ninguém os lê
  da mensagem do provedor, e não porque o mascaramento os encontre.
- **As respostas do PagBank foram copiadas da documentação dele,** com o nome e o documento de quem pagou, e nada disso
  chega a canal nenhum. O que ele responde de verdade só o sandbox mostra (`EXT-03`).
- **Isto não é uma avaliação de conformidade** com a LGPD ou o PCI DSS, que é de quem for responsável por ela.

## 9. Desempenho medido

`EXPLAIN (ANALYZE, BUFFERS)` sobre 1.995 pagamentos: 500 na organização medida e 5 em cada uma das outras 299 com
membros, com um em aberto em cada organização (`RuntimeQueryPlansIntegrationTest`, 2026-12-29; as do histórico,
2026-12-30, com uma divergência e três tratamentos em cada pagamento, muito mais do que haverá; as da notificação,
2026-12-30). As instruções de uma organização rodam como `nexus_app`, no contexto dela; as quatro consultas da
plataforma inteira, como `nexus_lookup`, que executa o corpo das funções restritas.

| Instrução | Plano | Linhas examinadas | Tempo | Buffers |
|---|---|---|---|---|
| Pagamento de uma chave | Index Scan `payments_idempotency_key_once` | 1 | 0,091 ms | 3 |
| Cobrança em aberto | Index Scan `payments_one_open_per_organization` | 1 | 0,094 ms | 3 |
| Alterar, com o histórico escrito pelo trigger | ModifyTable ← Index Scan `payments_pkey` | 1 | 2,281 ms | 128 |
| Primeira página do histórico, 50 pagamentos e mais um | Limit ← Index Scan `payments_history` | 51 | 0,041 ms | 5 |
| Página do meio do histórico, pelo cursor | Limit ← Index Scan `payments_history` | 51 | 0,037 ms | 4 |
| Divergências de uma página, com o tratamento | Nested Loop ← `payment_divergences_of_a_payment`, `payment_treatments_one_per_divergence` | 51 + 51 | 0,218 ms | 169 |
| Devoluções e contestações de uma página | Bitmap Heap Scan ← `payment_treatments_once_per_payment` | 51 | 0,107 ms | 28 |
| O que perguntar agora (`payments_to_check`), com 300 consultas vencidas e rodada de 20 | Limit ← Index Scan `payment_checks_due` | 20 | 0,051 ms | 4 |
| Assumir a consulta de um pagamento | LockRows ← Index Scan `payment_checks_pkey` | 1 | 0,073 ms | 4 |
| Pagamento de uma cobrança notificada (`payment_of_charge`) | Index Scan `payments_provider_reference_once` | 1 | 0,065 ms | 3 |
| Pagamento pelo nosso identificador (`payment_by_identifier`) | Index Scan `payments_identifier_once` | 1 | 0,057 ms | 3 |
| Quantos estão sem desfecho há tempo demais (`overdue_payments`) | Aggregate ← Bitmap Heap Scan ← `payments_one_open_per_organization` | 300 | 0,219 ms | 52 |

Nas instruções de uma organização, o custo não cresce com a quantidade de pagamentos dela, nem no histórico: uma
página são três instruções, qualquer que seja o seu tamanho, e uma só quando está vazia. A rodada lê só o que
devolve, qualquer que seja a fila. A contagem lê os pagamentos **em aberto**, no máximo um por organização, e nunca os
encerrados. As contagens de divergências e de contradições sem tratamento percorrem a tabela inteira de cada uma, que só
cresce com casos excepcionais; o plano delas não foi medido. Números de laboratório, não de produção.

`requested_by` e `plan_code` ficam sem índice de propósito: uma chave estrangeira só o usa quando a linha
apontada é apagada ou troca de chave, e memberships e planos não fazem nem uma coisa nem outra.

## 10. Provas

| Tema | Teste |
|---|---|
| Ciclo do Pix, os sete estados, Copia e Cola apagado no desfecho, repetição de chave, cobrança única nos três estados em aberto, corrida entre criações e contra a confirmação, oito envios e oito confirmações simultâneas, 49 transições no banco, constraints, privilégios, histórico, divergências, e o erro do banco que não repete a linha recusada | `PaymentStoreIntegrationTest` |
| Copia e Cola e impressão da compra (8) | `PurchaseValuesTest` |
| Chave e impressão da requisição, agora compartilhadas com a criação de organizações (14) | `IdempotencyValuesTest`, `ProvisioningFingerprintTest` |
| A não lê, não altera, não anexa e não referencia nada de B | `BusinessTablesIsolationIntegrationTest` |
| Privilégio efetivo de cada coluna | `EffectivePrivilegeInventoryIntegrationTest` |
| O histórico em PostgreSQL real: o que aconteceu com o dinheiro de cada pagamento, pagamento em duplicidade, cada divergência com o seu tratamento, páginas completas com sete pagamentos no mesmo instante, organizações isoladas, nada lido fora da transação da organização, nenhuma consulta antecipada (9) | `PaymentHistoryIntegrationTest` |
| O histórico por HTTP: só o Proprietário, nenhum código que paga, cada valor da resposta, páginas, cursor de outra organização recusado | `PaymentHttpIntegrationTest`, `PaymentPageResponseTest`, `PaymentCursorCodecTest` |
| Situações em ordem quando a transação que altera começou antes da criação | `RevisionStampClockIntegrationTest` |
| Planos medidos | `RuntimeQueryPlansIntegrationTest` |
| Contratar: decisões, papel relido, repetição, resposta que chega tarde ou não chega, defeito do adapter | `DefaultCreatePaymentUseCaseTest` |
| Contratar em PostgreSQL real: nenhuma transação aberta durante a chamada, provedor lento com mais pedidos do que conexões, oito envios da mesma chave, dois Proprietários, corrida contra a confirmação, rollback da auditoria (20) | `PaymentCreationIntegrationTest` |
| Trocar de meio em PostgreSQL real: cada resposta do provedor, prazo e margem, referência perdida, valor divergente, papel perdido durante a consulta, segunda cobrança anunciada, banco que para de responder depois da consulta, nada bloqueado enquanto o provedor responde, e corridas contra confirmação, vencimento, cancelamento e outra troca (41) | `PaymentMethodChangeIntegrationTest` |
| Contratar por HTTP: respostas, valor adulterado, cartão recusado e fora do log, só o Proprietário, organizações isoladas, suspensão, sessão e CSRF, trilha geral sem pagamentos, meio trocado depois de o Pix ter sido pago (14) | `PaymentHttpIntegrationTest` |
| Provedor simulado, medição e recusa de subir em endereço público | `SimulatedPaymentGatewayTest`, `ObservedPaymentGatewayTest`, `PaymentProviderSelectionTest` |
| PagBank contra um servidor HTTP local, por Pix e por cartão: o pedido enviado, cada resposta documentada, cada falha de rede, lentidão, tamanho, corpo estranho, redirecionamento, a chave dos cartões, e o que nunca vai para o log | `PagBankPaymentGatewayTest` |
| PagBank de ponta a ponta, com PostgreSQL real e o servidor local: o pagamento ativa o plano, por Pix e por cartão; o cartão aprovado só depois da consulta; a recusa libera a organização; em análise, ela espera; débito desligado, cartão em claro e compra sem cartão recusados sem chamar o provedor | `PagBankPurchaseIntegrationTest` |
| O débito ligado, do mesmo jeito: a sessão no formato do contrato, a compra autenticada que ativa o PRO só depois da consulta, a recusa, a espera e a retomada, o provedor que não abre a autenticação, e a sessão e a autenticação procuradas em toda resposta, log, trace, métrica e tabela | `PagBankDebitPurchaseIntegrationTest` |
| Quem abre uma autenticação e quando, a forma do identificador, e a compra por débito recusada antes de ser gravada | `DefaultOpenCardAuthenticationUseCaseTest`, `CardAuthenticationTest`, `CardAuthenticationSessionTest`, `DefaultCreatePaymentUseCaseTest` |
| A forma do cartão cifrado e do nome do portador, e um cartão em claro que não passa por eles | `EncryptedCardTest`, `CreatePaymentRequestTest` |
| Os meios disponíveis, a chave dos cartões guardada entre uma tela e outra, por quanto tempo ela serve sem ser confirmada, e quem não espera pela resposta quando já há uma | `DefaultListPaymentOptionsUseCaseTest`, `RememberedCardPublicKeyTest`, `CardPublicKeyTest` |
| Segunda cobrança na resposta da criação: anotada, perguntada, e nada muda no pagamento | `DefaultCreatePaymentUseCaseTest`, `PaymentCreationIntegrationTest` |
| CPF, CNPJ e CNPJ com letras | `PayerDocumentTest` |
| Só o sandbox, com token e com aviso que se possa provar | `PaymentProviderSelectionTest` |
| Preço e período lidos sob o lock do plano | `ProPlanPurchaseTest` |
| Confirmar: cada resposta do provedor, a ordem dos passos, o que é e o que não é perguntado | `DefaultConfirmPaymentUseCaseTest`, `DefaultActivateSubscriptionUseCaseTest` |
| Confirmar em PostgreSQL real: doze confirmações simultâneas com uma ativação, rollback de tudo, provedor lento com mais confirmações do que conexões, corrida contra a troca de meio e contra uma compra, sexto projeto logo depois, suspensão, dinheiro tardio ou de outro valor, isolamento | `PaymentConfirmationIntegrationTest` |
| O período no banco: um por pagamento, da mesma organização, com fim | `PaidPeriodPersistenceIntegrationTest` |
| O autor `SYSTEM`: marcado pelo banco, nunca com uma pessoa; um operador sem identificador é recusado | `AuditTrailIntegrationTest`, `AuditHttpIntegrationTest` |
| Quando perguntar de novo: a espera que cresce, a validade do Pix, a última pergunta | `PaymentCheckTest` |
| Reconciliar: quantos por rodada, o que é perguntado, o que cada resposta muda, falha de um que não impede os outros | `DefaultFindDuePaymentsUseCaseTest`, `DefaultReconcilePaymentUseCaseTest`, `PaymentReconciliationJobTest` |
| Reconciliar em PostgreSQL real: duas instâncias sobre a mesma fila, remarcação antes da chamada, linha criada por trigger, funções restritas, isolamento | `PaymentReconciliationIntegrationTest`, `PaymentReconciliationJobIntegrationTest` |
| Contagem dos pagamentos sem desfecho e das divergências sem tratamento, e as métricas que as publicam | `PaymentsAwaitingAttentionGaugesIntegrationTest` |
| Tratar em PostgreSQL real, executando os blocos do runbook: cada ato e cada recusa, atomicidade com a auditoria, registro que não se altera, grupos separados, nenhum acesso direto às tabelas, nenhum caminho para confirmar ou ativar, dois operadores ao mesmo tempo, corrida com a confirmação e com a criação de projetos (39) | `PaymentTreatmentIntegrationTest` |
| O provedor nega um pagamento confirmado, em PostgreSQL real: uma espera por vez, pagamento e PRO preservados, encerrada por "continua pago", devolução, contestação ou, num pagamento em duplicidade, pelo tratamento da divergência dele, nova negativa que volta a chamar, respostas simultâneas numa linha só, resposta que chega durante o registro do operador, nada na trilha geral (20) | `PaymentContradictionIntegrationTest` |
| Indicadores: cada desfecho contado uma vez, por meio, com o tempo desde a criação, só depois do commit | `PaymentIndicatorsIntegrationTest`, `PaymentOutcomeMetersTest` |
| Dados de quem paga em todos os canais, e no que é publicado | `FinancialDataPrivacyIntegrationTest`, `PublishedContentPrivacyTest` |
| O que cada role e cada função do operador podem, comparado com o aprovado | `OperatorAccessCatalogIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest` |
| Quem enviou a notificação: só a prova em vigor, sobre os bytes que chegaram, com chaves geradas pelo teste; o que se lê da mensagem; o que nunca vai para o log | `PagBankAuthenticityTest`, `PagBankMessageTest`, `PagBankNotificationControllerTest` |
| Notificar por HTTP: recusa sem prova e sem pista, resposta igual com e sem pagamento, corpo de formulário assinado, tamanho, nenhum outro método ou endereço (18) | `PagBankNotificationHttpIntegrationTest` |
| Notificar em PostgreSQL real: cobrança perdida encontrada e PRO ativado, cartão recusado que libera a organização, aviso que chega antes da resposta da criação, oito cópias simultâneas numa linha só, seis mensagens e seis rotinas ao mesmo tempo com uma ativação, segunda cobrança paga, dinheiro tardio, cobrança de outro pagamento, organização tirada da cobrança, cobrança ainda em decisão, consulta que falha, espera de um dia (48) | `PaymentNotificationIntegrationTest` |
| Quem pode criar um contexto sem pessoa | `ModularMonolithArchitectureTest`, `ArchitectureRulesDetectionTest` |
| Alertas: quando disparam, quando não, e por qual expressão | `infra/observability/prometheus/alerts.test.yml`, `scripts/observability-alerts-demo.sh payments treatment provider` |
| Pagamento e período voltam juntos de um backup; todo pagamento sem desfecho, ou com cobrança anunciada e sem resposta, volta com a próxima pergunta marcada; todo tratamento volta com o evento de auditoria, e o procedimento continua funcionando | `scripts/operations/recovery-lab.sh` |

## 11. O que ainda não existe

### 11.1 Estado de cada capacidade

Em 2027-01-02. **Nada foi homologado no sandbox:** nenhuma chamada saiu daqui para o PagBank. "Simulado" quer dizer que o
fluxo inteiro roda contra o provedor simulado, que não move dinheiro; "adaptador pronto", que o código que fala com o
PagBank existe e foi testado contra um servidor local que responde como a documentação dele.

| Capacidade | Estado | Testado localmente | Integrado ao PagBank | Homologado no sandbox | O que falta ou bloqueia |
|---|---|---|---|---|---|
| Contrato do provedor (`PAY-00`) | Conferido na documentação oficial | Não se aplica | Não | Não | Provas em sandbox: `EXT-03`, `EXT-04` |
| Preço e domínio (`PAY-01`) | Implementado | Sim | Não se aplica | Não se aplica | — |
| Persistência e isolamento (`PAY-02`) | Implementado | Sim, em PostgreSQL real | Não se aplica | Não se aplica | — |
| Contratação (`PAY-03`) | Implementado | Sim | Adaptador pronto | Não | `EXT-03`; no débito, também a `GOV-22` |
| Confirmação e ativação (`PAY-04`) | Implementado | Sim | Adaptador pronto | Não | `EXT-03` |
| Notificações (`PAY-05`) | Implementado | Sim, com chaves próprias | Não | Não | Nenhuma mensagem verdadeira: `EXT-03`, `EXT-04` |
| Reconciliação e tratamento por operador (`PAY-06`) | Implementado | Sim | Adaptador pronto | Não | `EXT-03` |
| Pix (`PAY-07`) | Implementado, com tela | Sim, com servidor local | Adaptador pronto | Não | Homologação: `EXT-03` |
| Cartão de crédito (`PAY-08`) | Implementado, com tela | Sim, com servidor local e uma biblioteca substituta que cifra de verdade | Adaptador pronto | Não | Homologação, com a biblioteca oficial: `EXT-03` |
| Cartão de débito com 3DS (`PAY-09`) | Implementado, com tela, e desligado por padrão | Sim, com servidor local e uma biblioteca substituta que faz o papel do banco | Adaptador pronto | Não | A política de conteúdo do desafio (`GOV-22`), que só o sandbox decide: `EXT-03` |
| Histórico (`PAY-10`) | Implementado, com tela | Sim | Não se aplica | Não se aplica | — |
| Homologação (`PAY-11`) | Não iniciado | — | Não | Não | `EXT-03`, `EXT-04` |
| Boleto (`PAY-12`) | Não iniciado | — | Não | Não | Prazo de vencimento a aprovar (`GOV-44`) |
| Tela de contratação (`WEB-09`) | Implementada para Pix, crédito e débito ([interface](WEB_FRONTEND.md), seção 3.11) | Sim, com os dois provedores | Não se aplica | Não | Boleto, com `PAY-12`; homologação, com `PAY-11` |
| Resultado desconhecido (`R-19`) | Implementado, somente simulado | Sim | Não | Não | — |
| Troca de meio (`R-20`) | Implementado, somente simulado | Sim | Não | Não | Boleto, com `PAY-12` |
| Observabilidade financeira | Implementado: indicadores, painel próprio e sete alertas, com disparo e recuperação medidos | Sim, com o provedor simulado | Não | Não | Entrega do alerta a alguém fora do Prometheus e do Grafana; os limites, com o volume real |
| Segurança e privacidade financeira | Implementado: isolamento, só o Proprietário, prova de origem, nenhum dado de cartão em claro aceito, dados de quem paga procurados em todos os canais, também com as respostas do PagBank (seção 8.1) | Sim | Adaptador pronto | Não | Repetir com as respostas do sandbox (`EXT-03`) |

### 11.2 O que falta no código

| Falta | Entra com |
|---|---|
| A política de conteúdo definitiva do desafio 3DS, sem a qual o débito não pode ser ligado para clientes | `GOV-22` |
| Repetir a criação com a mesma chave de idempotência, se o sandbox provar que é seguro | `EXT-03` |
| Prova, em sandbox, de qual mecanismo de autenticidade acompanha as notificações, e do reenvio delas | `EXT-03`, `EXT-04` |

**Pendente de decisão:** a retenção definitiva dos registros financeiros, exigida antes de produção (`GOV-39`).
Até lá, nada é apagado.
