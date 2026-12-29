# Pagamentos: contratar, confirmar e o que fica gravado (`PAY-02` a `PAY-04`)

> **English summary.** A payment is one attempt of an organization to buy the PRO plan. It is stored
> before the provider is called, so a failure never leaves a charge there that nobody knows here.
> Three tables, all isolated by organization with forced Row-Level Security: `payments`,
> `payment_status_changes` (append-only history, written by the database itself) and
> `payment_divergences` (money that arrived and does not fit its payment, recorded once). What only
> the database can guarantee, because it sees every concurrent request, is a constraint: the same
> `Idempotency-Key` never creates two payments, an organization has one charge without an outcome at
> a time, and a charge of the provider belongs to at most one payment. An outcome is final, a
> transition that does not exist is refused, the runtime role deletes nothing and cannot change what
> was bought. No column is meant for data of the payer or of a card. An OWNER buys through
> `POST /payments` in three steps, with no database transaction open while the provider is asked; an
> answer that never came blocks another charge until it is known. A payment is confirmed only by
> asking the provider, and then the payment, the PRO period and the audit events are one transaction:
> however many confirmations arrive together, one period begins. Money that does not settle its payment
> is recorded and activates nothing. The only provider so far is a simulated one, which the application
> refuses to run at any public address, and an installation has no provider until somebody chooses one.
> Nothing triggers a confirmation yet: the notifications (`PAY-05`) and the reconciliation (`PAY-06`)
> will.

**Estado:** o domínio (`PAY-01`) e a persistência (`PAY-02`) estão na `main` desde 2026-12-29. A contratação
(`PAY-03`, seção 2) funciona **só com o provedor simulado: nenhum dinheiro se move**. A confirmação e a
ativação do PRO (`PAY-04`, seção 3) estão prontas e provadas, mas **nada as dispara ainda na aplicação em
execução**: isso é das notificações (`PAY-05`) e da reconciliação (`PAY-06`). Até lá, uma contratação não
muda o plano.

## 1. O que o cliente ganha

- **Clicar duas vezes não cobra duas vezes.** A mesma tentativa sempre encontra o mesmo pagamento, e
  uma organização não tem duas cobranças em aberto, nem com dois Proprietários comprando ao mesmo tempo.
- **Dinheiro recebido nunca some.** Se o valor não confere, ou chega tarde, o fato fica gravado para uma
  pessoa tratar, e ninguém pode apagá-lo.
- **O histórico responde o que aconteceu com uma cobrança e em que ordem**, sem depender de a aplicação
  ter se lembrado de escrever.
- **Fechar a página não perde o Pix.** Pedir de novo, ou consultar o pagamento, devolve o mesmo código
  enquanto a cobrança não tiver desfecho, com o prazo para comparar.
- **Quem paga recebe o que comprou, uma vez.** Os 30 dias começam na confirmação, inteiros. Pagamento e período
  são gravados juntos ou nenhum dos dois é, nem se a aplicação cair no meio. A única confirmação sem período é a de
  um segundo pagamento com o PRO já em vigor, e ela deixa registrado que há dinheiro a devolver.

## 2. Contratar (`PAY-03`)

`POST /app/api/v1/organizations/{tenantId}/payments` com `Idempotency-Key` e `{"plan": "PRO", "method": "PIX"}`;
`GET …/payments/{paymentId}` devolve a situação atual. Só o Proprietário, nas duas. O preço, a moeda e os dias
vêm do catálogo: um valor enviado pelo navegador é ignorado, e qualquer outro campo, como o número de um
cartão, é recusado sem ser repetido na resposta nem no log.

### 2.1 Os três passos

1. **Gravar a intenção**, numa transação curta, e confirmar. Se a aplicação cair depois disso, o pagamento
   está aqui: não existe cobrança no provedor sem um pagamento que a explique.
2. **Pedir a cobrança ao provedor, sem nenhuma transação aberta.** Um provedor lento não segura conexão nem
   lock: um teste faz mais contratações simultâneas do que há conexões no pool, com o provedor parado.
3. **Gravar a resposta**, em outra transação. Se uma notificação já tiver mudado o pagamento, a resposta é
   aplicada sobre o que ele é agora, e só a referência e o código do Pix ainda podem ser novidade.

Dentro da primeira transação, a ordem é obrigatória: lock do plano da organização e leitura do preço; a chave;
a cobrança em aberto; a gravação do pagamento novo; **só então** a pergunta se há PRO em vigor, quando já ficou
para trás toda espera que uma confirmação poderia encerrar; e, por último, o papel de quem pede, relido sob lock.
Quem perdeu o papel enquanto a requisição viajava não contrata.

### 2.2 O que a organização recebe

| Situação | Resposta |
|---|---|
| Pix criado, à espera de pagamento | `201`, com o código Copia e Cola e o prazo que o provedor devolveu |
| Cobrança recusada, ou que o provedor certamente não criou | `201`, com `DECLINED` ou `CANCELED`: a organização pode tentar de novo na hora, com outra chave |
| Cartão em processamento, ou resposta que nunca chegou | `202`, com `PROCESSING`: acompanhar pelo `GET` do endereço em `Location` |
| Mesma chave, mesmo pedido | O pagamento original como está agora; o provedor não é chamado |
| Mesma chave, outro pedido | `409 payment.idempotency_key_reused` |
| Já há cobrança em aberto do mesmo meio | A cobrança que existe |
| Já há um Pix à espera, e o pedido é por outro meio | O Pix é cancelado aqui e a nova cobrança é criada |
| Já há uma cobrança sem resultado, e o pedido é por outro meio | `409 payment.in_progress`: ela pode ter sido paga |
| PRO em vigor | `409 payment.plan_already_in_force`; o provedor não é chamado e nada fica gravado, nem o cancelamento do Pix anterior |
| Ambiente sem provedor | `503 payment.purchases_unavailable`; nada fica gravado |
| O provedor respondeu e a resposta não pôde ser gravada | `503 payment.result_not_stored`: a cobrança pode existir, e a resposta diz isso em vez de "nada foi alterado". O pagamento continua `CREATED` e bloqueia outra cobrança |

### 2.3 A porta e o provedor simulado

`PaymentGateway` tem duas operações, pedir uma cobrança e consultá-la, e fala só a língua do produto: nenhum
nome, campo ou estado do provedor a atravessa. A resposta é um tipo fechado de cinco casos (à espera do pagador,
em processamento, recusada, **certamente não criada** e **desconhecida**), então o compilador cobra o tratamento
de cada um. A diferença entre os dois últimos é a que evita cobrar duas vezes: o primeiro libera a organização, o
segundo a bloqueia.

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

- **Uma cobrança cuja resposta se perdeu fica bloqueada até alguém resolver.** A notificação (`PAY-05`) e a
  reconciliação (`PAY-06`) ainda não existem, e o tempo sozinho não prova que um cartão não foi cobrado.
- **Um Pix vencido e não pago continua em aberto**, e pedir outro Pix devolve o mesmo, com o prazo já passado. Ele
  pode ter sido pago no último segundo, e só o provedor sabe; perguntar é da reconciliação (`PAY-06`). Até lá, a
  saída é escolher outro meio.
- **Trocar de meio cancela o Pix sem perguntar ao provedor se ele acabou de ser pago.** Se foi, o dinheiro vira
  divergência e é devolvido por procedimento (`GOV-39`), mas a pessoa pagou duas vezes. A proposta para o `PAY-06` é
  perguntar antes de desistir (ADR-007, seção 5).
- **Falha de conexão no instante exato do `COMMIT`** da primeira transação recebe a resposta geral da plataforma,
  "nada foi alterado", sem certeza (`R-19`). Aqui a `Idempotency-Key` protege: repetir com a mesma chave encontra o
  pagamento, se ele tiver sido gravado.
- **Nada foi provado no PagBank.** O provedor simulado prova o nosso lado do contrato, não o dele.

## 3. Confirmar e ativar o PRO (`PAY-04`)

`ConfirmPaymentUseCase` recebe um pagamento e uma organização, e mais nada: **quem chama não diz que foi
pago**. Só o provedor diz, consultado naquele momento. Por isso a mesma rotina pode ser disparada por uma
notificação, por uma varredura ou por alguém olhando a página, quantas vezes for, sem que nenhum deles
precise ser confiável.

### 3.1 A ordem

1. **Ler o pagamento**, em transação curta e só de leitura. De outra organização, ele não existe.
2. **Perguntar ao provedor sem nenhuma transação aberta.** Um pagamento já confirmado não é perguntado: o que
   poderia mudá-lo, um estorno, é procedimento e não automação (`GOV-39`). Um que terminou sem pagamento é: é
   assim que se descobre um dinheiro que chegou tarde.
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
| Ainda à espera, desconhecido, fora do ar, ou já aplicado | Nada | `UNCHANGED` |
| Encerrado sem pagamento, enquanto outra confirmação já o confirmou | Nada: um desfecho não volta atrás | `CONTRADICTED` |

Se o provedor mostrar a cobrança como de **outro** pagamento, a confirmação falha e nada é gravado: ninguém
sabe de quem é aquele dinheiro, e gravá-lo aqui seria inventar um dono.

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
- **Proprietário e Administrador veem que o plano foi ativado** (`subscription.activated`), com o identificador do
  período. O evento não leva ao pagamento, e os `payment.*` continuam fora da consulta geral
  ([auditoria](AUDIT.md), seção 5.1).
- **A operação**, por um `WARN` com o identificador do pagamento a cada divergência nova, depois do commit, e pela
  contagem dos eventos em `nexus_audit_events_total`.

### 3.5 Limites desta entrega

- **Nada dispara a confirmação ainda** (`PAY-05`, `PAY-06`). Não há rota para isso, de propósito: o navegador nunca
  confirma um pagamento. Quem for disparar precisa antes de um contexto de organização **sem pessoa**: hoje só o
  módulo `access` cria um contexto, e só para um membro ativo de uma organização que não está suspensa.
- **`CONTRADICTED` não deixa rastro por si.** O resultado é devolvido a quem chamou, e nenhum chamador existe. Registrar
  o `WARN` é obrigação do primeiro que existir (`PAY-06`).
- **A hora é a do relógio do banco, e nada trata um recuo dele.** Se o relógio do servidor for atrasado logo depois de
  uma ativação, o período recém-criado fica no futuro até a hora alcançá-lo: nesse intervalo a organização é vista
  como FREE, e um segundo pagamento confirmado então ganharia outro período. É improvável, porque exige um ajuste
  brusco do relógio e dois pagamentos da mesma organização, e fica registrado como limite conhecido.
- **Uma divergência ainda não gera alerta nem tem runbook**, só o `WARN`. Os dois entram com a reconciliação
  (`PAY-06`), que é quem as produzirá em operação.
- **Devolver dinheiro é procedimento**, feito por uma pessoa. O sistema registra que há o que devolver.
- **Voltar à versão anterior da aplicação depois da primeira ativação** quebraria a consulta da trilha: aquela
  versão não conhece o autor `SYSTEM`. Hoje isso não pode acontecer, porque nada dispara uma confirmação.
- **A migration falha se existir um período PRO inserido à mão**, sem pagamento. É o comportamento desejado: nenhum
  caminho da aplicação cria um.

## 4. Tabelas

Changesets em `payments/payments.sql`. As três seguem a forma canônica: `ENABLE` + `FORCE`, uma policy por
`tenant_id` com `USING` e `WITH CHECK`, chaves compostas.

### 4.1 `payments`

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

### 4.2 `payment_status_changes`

Uma linha na criação e uma por mudança de estado, com a versão, o estado anterior, o novo e o mesmo instante
gravado no pagamento. **Quem escreve é um trigger de `payments`, na transação da mudança:** nenhum caminho da
aplicação move um pagamento e esquece o histórico, e nenhum escreve no histórico sozinho.

Ela não diz quem pediu nem por qual requisição. Isso é evento da [trilha de auditoria](AUDIT.md), gravado pelo
caso de uso na mesma transação (seção 2.4).

### 4.3 `payment_divergences`

Dinheiro que o provedor recebeu e que não cabe na cobrança (`GOV-39`): tardio (`LATE_PAYMENT`), de valor ou
moeda diferente (`AMOUNT_MISMATCH`), de uma segunda cobrança do mesmo pagamento (`ANOTHER_CHARGE`) ou pago com
um período PRO já em vigor (`DUPLICATE_PAYMENT`, que só a ativação reconhece).

O provedor mostra o mesmo dinheiro a cada consulta, e o motivo pode mudar nesse meio-tempo. Por isso a
divergência é única por pagamento, referência, valor e moeda: vale o primeiro motivo, e só a primeira vez é
novidade para a auditoria e para o alerta.

## 5. O que só o banco pode garantir

| Garantia | Como | Sem ela |
|---|---|---|
| A mesma chave nunca cria dois pagamentos na organização | Único `(tenant_id, idempotency_key)` | Uma repetição depois de um timeout cobra de novo |
| Uma organização tem uma cobrança sem desfecho por vez, qualquer que seja o meio | Único parcial `(tenant_id)` sobre os três estados em aberto | Duas pessoas, ou duas abas, geram duas cobranças pagáveis |
| Uma cobrança do provedor pertence a no máximo um pagamento | Único parcial `(provider, provider_reference)` | Uma notificação confirmaria o pagamento de outra organização |
| O desfecho não volta atrás | Trigger `payments_guard_change` | Uma notificação antiga desfaz uma confirmação, ou libera outra cobrança |
| Só existem as transições do domínio | O mesmo trigger; um teste compara os 49 pares | O histórico, que ninguém corrige, guardaria uma confirmação que nunca passou pelo provedor |
| Um pagamento dá origem a no máximo um período PRO, da mesma organização | Único parcial e FK `(tenant_id, payment_id)` em `subscriptions` | Um defeito na confirmação daria 60 dias por um pagamento |
| Nada financeiro é apagado ou reescrito | A role da aplicação não tem o privilégio; triggers recusam também o dono e o superusuário | A evidência de um dinheiro recebido desapareceria |

A gravação de um pagamento novo **espera** quando outra transação está criando ou encerrando a cobrança que
conflita. Se aquela confirma o pagamento, a nova é gravada em seguida, embora a organização acabe de comprar:
**nenhuma constraint relaciona a cobrança nova ao período em vigor.** Por isso o contrato da porta (`PaymentStore.insert`) obriga quem
chama a ler o período vigente **depois** de gravar, na mesma transação, e desistir do pagamento novo se houver
um. A contratação faz isso, e o teste unitário dela confere essa ordem. No PostgreSQL, outro teste a deixa
esperando no lock do plano, que é onde uma confirmação a encontra primeiro, e confere que ela desiste.

Cada alteração compara a versão lida: de oito confirmações simultâneas decididas sobre a mesma versão, uma é
gravada e as outras recebem vazio.

## 6. Privilégios da aplicação

| Tabela | Pode | Não pode |
|---|---|---|
| `payments` | Ler; inserir sem estado, referência, confirmação, versão nem datas; alterar só estado, referência, Pix Copia e Cola, prazo e confirmação | Trocar o que foi comprado, por quem, por quanto e com qual chave; escolher versão ou datas; apagar |
| `payment_status_changes` | Inserir, e só pelo trigger: uma instrução direta é recusada | Ler, alterar, apagar |
| `payment_divergences` | Inserir | Ler, alterar, apagar |
| `subscriptions` | Inserir o período, com início, fim e pagamento; ler o que decide o plano | Alterar ou apagar um período; ler qual pagamento o originou |

`PUBLIC` e as demais roles não têm nada. A lista completa é conferida contra o catálogo do PostgreSQL, nos dois
sentidos ([garantia de isolamento](ISOLATION_ASSURANCE.md), seção 1).

**Alternativa descartada para o histórico:** uma função `SECURITY DEFINER` dispensaria o `INSERT` da role da
aplicação, ao custo de uma função privilegiada a mais para revisar. O trigger comum, com a recusa de escrita
direta, dá a mesma garantia sem ampliar privilégio.

## 7. Dados do pagador (`GOV-19`)

Nenhuma coluna é destinada a documento, nome, telefone, e-mail, endereço ou cartão. Um teste compara as colunas
das três tabelas com uma lista fechada: uma coluna nova falha ali, para alguém fazer essa pergunta. O que se
escreve nas colunas que existem é responsabilidade dos value objects: `PixCode` e `IdempotencyKey` não aparecem
em texto (`toString` devolve `[redacted]`).

A contratação aceita só `plan` e `method`. Um campo que o checkout não prevê é recusado
(`payment.unexpected_field`), e um teste confere que o número de cartão enviado por engano não aparece no log.

## 8. Desempenho medido

`EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, no contexto da organização, sobre 1.995 pagamentos: 500 na
organização medida e 5 em cada uma das outras 299 com membros (`RuntimeQueryPlansIntegrationTest`, 2026-12-29).

| Instrução | Plano | Linhas examinadas | Tempo | Buffers |
|---|---|---|---|---|
| Pagamento de uma chave | Index Scan `payments_idempotency_key_once` | 1 | 0,091 ms | 3 |
| Cobrança em aberto | Index Scan `payments_one_open_per_organization` | 1 | 0,094 ms | 3 |
| Alterar, com o histórico escrito pelo trigger | ModifyTable ← Index Scan `payments_pkey` | 1 | 2,281 ms | 128 |

O custo não cresce com a quantidade de pagamentos da organização. Números de laboratório, não de produção.

`requested_by` e `plan_code` ficam sem índice de propósito: uma chave estrangeira só o usa quando a linha
apontada é apagada ou troca de chave, e memberships e planos não fazem nem uma coisa nem outra.

## 9. Provas

| Tema | Teste |
|---|---|
| Ciclo do Pix, os sete estados, Copia e Cola apagado no desfecho, repetição de chave, cobrança única nos três estados em aberto, corrida entre criações e contra a confirmação, oito envios e oito confirmações simultâneas, 49 transições no banco, constraints, privilégios, histórico e divergências (41) | `PaymentStoreIntegrationTest` |
| Copia e Cola e impressão da compra (8) | `PurchaseValuesTest` |
| Chave e impressão da requisição, agora compartilhadas com a criação de organizações (14) | `IdempotencyValuesTest`, `ProvisioningFingerprintTest` |
| A não lê, não altera, não anexa e não referencia nada de B | `BusinessTablesIsolationIntegrationTest` |
| Privilégio efetivo de cada coluna | `EffectivePrivilegeInventoryIntegrationTest` |
| Histórico em ordem quando a transação que altera começou antes da criação | `RevisionStampClockIntegrationTest` |
| Planos medidos | `RuntimeQueryPlansIntegrationTest` |
| Contratar: decisões, papel relido, repetição, resposta que chega tarde ou não chega, defeito do adapter | `DefaultCreatePaymentUseCaseTest` |
| Contratar em PostgreSQL real: nenhuma transação aberta durante a chamada, provedor lento com mais pedidos do que conexões, oito envios da mesma chave, dois Proprietários, dois meios ao mesmo tempo, corrida contra a confirmação, rollback da auditoria (26) | `PaymentCreationIntegrationTest` |
| Contratar por HTTP: respostas, valor adulterado, cartão recusado e fora do log, só o Proprietário, organizações isoladas, suspensão, sessão e CSRF, trilha geral sem pagamentos (12) | `PaymentHttpIntegrationTest` |
| Provedor simulado, medição e recusa de subir em endereço público | `SimulatedPaymentGatewayTest`, `ObservedPaymentGatewayTest`, `PaymentProviderSelectionTest` |
| Preço e período lidos sob o lock do plano | `ProPlanPurchaseTest` |
| Confirmar: cada resposta do provedor, a ordem dos passos, o que é e o que não é perguntado | `DefaultConfirmPaymentUseCaseTest`, `DefaultActivateSubscriptionUseCaseTest` |
| Confirmar em PostgreSQL real: doze confirmações simultâneas com uma ativação, rollback de tudo, provedor lento com mais confirmações do que conexões, corrida contra a troca de meio e contra uma compra, sexto projeto logo depois, suspensão, dinheiro tardio ou de outro valor, isolamento | `PaymentConfirmationIntegrationTest` |
| O período no banco: um por pagamento, da mesma organização, com fim | `PaidPeriodPersistenceIntegrationTest` |
| O autor `SYSTEM`: marcado pelo banco, nunca com uma pessoa; um operador sem identificador é recusado | `AuditTrailIntegrationTest`, `AuditHttpIntegrationTest` |
| Pagamento e período voltam juntos de um backup | `scripts/operations/recovery-lab.sh` |

## 10. O que ainda não existe

| Falta | Entra com |
|---|---|
| Notificações (`payment_events`), localização do pagamento sem contexto de organização, pela referência do provedor ou pelo nosso identificador (que precisará de um índice único em `payments (id)`) | `PAY-05` |
| Reconciliação periódica das cobranças sem desfecho; alerta e runbook das divergências | `PAY-06` |
| Histórico para o Proprietário: índice da listagem e leitura das divergências | `PAY-10` |

**Pendente de decisão:** a retenção definitiva dos registros financeiros, exigida antes de produção (`GOV-39`).
Até lá, nada é apagado.
