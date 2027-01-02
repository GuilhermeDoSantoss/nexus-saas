# Diretrizes de pagamentos

Regras para checkout, cobranças, integração com o provedor, notificações financeiras e
ativação do plano PRO.

## Quando consultar

Antes de qualquer trabalho no módulo `payments`, no checkout do frontend, no endpoint
`/webhooks/payments/pagbank`, na ativação de assinatura ou em testes que envolvam cobrança.
Ler junto com `guidelines_security.md` e `guidelines_database.md`.

## 0. Estado da verificação do provedor

A documentação oficial do PagBank foi consultada em 2026-12-20 e reconferida em 2026-12-29. O
resultado, com a URL de cada fonte, está em `docs/adr/ADR-007-payment-integration-strategy.md`,
seção "Validação documental do contrato PagBank", que separa **fato documentado**, **inferência** e
**não localizado**, e na "Reconferência de 2026-12-29", que lista onde as páginas do provedor divergem
entre si. Nenhuma chamada às APIs do provedor foi feita: **a integração não está homologada**.

A partir dessa validação, **[validar]** nestas diretrizes significa "conferir no ADR-007 e, se
lá constar como inferência, parcial ou não localizado, provar em sandbox antes de implementar".
Continua proibido implementar, escrever stub ou documentar como fato qualquer detalhe do
provedor a partir de memória ou de fontes não oficiais.

Seguem **sem prova** (dependem de sandbox): header e comportamento de idempotência em
`POST /orders`; mecanismo de autenticidade que acompanha as notificações de `notification_urls`
e política de reenvio; pedido de débito com cartão cifrado e 3DS interno; cancelamento no
provedor de Pix não pago; validade de 30 minutos do Pix; simulação de expiração de Pix e de cartão em
análise; habilitação dos três meios na conta.

O contrato detalhado do adapter (campos efetivamente usados, exemplos sem dados sensíveis) será
registrado em `docs/api/` quando o adapter for implementado.

## 1. Regras inegociáveis

1. **Nenhuma cobrança real e nenhuma operação em produção sem autorização explícita.**
   Somente sandbox.
2. O plano PRO só é ativado após **confirmação financeira obtida por consulta autenticada ao
   provedor**. Retorno do navegador, QR Code exibido, mensagem de sucesso do JavaScript ou
   notificação recebida **não** ativam nada por si só.
3. Valor, moeda, plano e período são definidos pelo backend (catálogo/configuração). Nada de
   preço vindo do browser.
4. Dados completos de cartão e CVV nunca são persistidos, logados nem trafegam em claro pelo
   backend do Nexus.
5. O projeto não possui e não alega certificação PCI DSS.
6. Suítes normais de teste nunca chamam o provedor.
7. Somente `OWNER` inicia a contratação e consulta pagamentos da organização.

## 2. Dinheiro

- `Money` (`shared.domain.money`) = valor em **centavos inteiros (`long`)**, sempre positivo, +
  moeda. **Nunca `float` ou `double`.** `BigDecimal` apenas com escala e arredondamento explícitos,
  se algum contrato exigir. O produto só cobra em `BRL`; a moeda faz parte do valor para que um
  recebimento informado em outra moeda seja diferente do cobrado, e não igual por engano.
- No banco: `bigint` em centavos + moeda em `text`, com `check` de valor positivo e de moeda
  `'BRL'` (`text` porque `char(3)` completa com espaços e ignora espaços na comparação).
- Conversão para o formato do provedor acontece só no adapter **[validar]**.

## 3. Modelo de domínio

Em `payments.domain.payment`:

| Tipo | Papel |
|---|---|
| `Payment` | Aggregate imutável de uma cobrança. Cada mudança devolve um pagamento novo, ou nada quando ele já está assim |
| `PaymentId`, `ProviderReference` | O identificador interno (UUID v4) e o do provedor, opaco e de formato conferido |
| `PaymentMethod` | `PIX`, `DEBIT_CARD`, `CREDIT_CARD`. **Só o Pix espera o pagador e só o Pix expira** |
| `PaymentStatus` | A tabela de transições, fonte única da regra |
| `PaidPlan`, `PurchaseTerms` | O que foi comprado: plano, preço e dias, copiados do catálogo no início da compra |
| `ReceivedMoney` | O que o provedor mostrou como recebido, quando foi consultado: o nosso identificador **como aparece na cobrança de lá**, o identificador do provedor, o valor e a moeda. Nunca nasce de notificação, do navegador nem da resposta da criação |
| `Settlement`, `DivergenceReason` | O que o dinheiro recebido faz com a cobrança: confirma, já estava confirmada, ou não cabe nela |

`Payment.settle(ReceivedMoney, Instant)` é o **único** caminho para `CONFIRMED`. Quem chama registra
antes, na mesma transação, o que ouviu do provedor: a referência (`identifyAs`) e, num pagamento ainda em
`CREATED`, `startProcessing`. O mesmo dinheiro divergente volta a cada consulta, e o motivo pode mudar
pelo caminho: a divergência é única por pagamento, referência do provedor, valor e moeda, e o primeiro
motivo fica.

Cada cobrança é vinculada a: ID interno, tenant, OWNER solicitante, plano, período, valor,
moeda `BRL`, método, identificador do provedor, `Idempotency-Key`, status, data de criação e
data de confirmação (quando houver). Tabela com RLS e constraints.

### Máquina de estados interna

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> AWAITING_PAYMENT: provider accepted, waiting for payer
    CREATED --> PROCESSING: provider outcome pending or unknown
    CREATED --> DECLINED
    AWAITING_PAYMENT --> PROCESSING
    AWAITING_PAYMENT --> CONFIRMED
    AWAITING_PAYMENT --> DECLINED
    AWAITING_PAYMENT --> EXPIRED
    AWAITING_PAYMENT --> CANCELED
    PROCESSING --> AWAITING_PAYMENT
    PROCESSING --> CONFIRMED
    PROCESSING --> DECLINED
    PROCESSING --> EXPIRED
    PROCESSING --> CANCELED
    CREATED --> CANCELED
    CONFIRMED --> [*]
    DECLINED --> [*]
    EXPIRED --> [*]
    CANCELED --> [*]
```

- `CONFIRMED`, `DECLINED`, `EXPIRED` e `CANCELED` são **terminais** no P0.
- Transição é método de intenção do aggregate; transição inválida lança exceção de domínio.
- Reaplicar a mesma transição terminal é **no-op idempotente** (não erro), para tolerar
  notificação repetida e confirmação concorrente. Qualquer observação atrasada sobre um pagamento
  encerrado também, com uma exceção: recusa ou cancelamento de um `CONFIRMED` é reversão e lança
  exceção, para nunca passar em silêncio.
- **Ninguém encerra uma cobrança por vontade** (`R-20`, `GOV-43`): `cancelVerified` é o que o provedor
  mostrou, ou a prova de que a cobrança nunca foi criada. Não existe método para o OWNER desistir: o que
  foi gerado no provedor continua podendo ser pago lá.
- **Trocar de método com uma cobrança aberta pergunta ao provedor antes**, sem transação aberta, e decide
  de novo sobre o que ficou gravado. "Pendente" ou sem resposta recusa a troca
  (`409 payment.in_progress`): "pendente" não garante que a cobrança nunca será paga.
- Notificação fora de ordem nunca regride estado: terminal não volta para não terminal.
- **Cartão nunca fica em `AWAITING_PAYMENT` nem em `EXPIRED`:** a cobrança dele acontece na própria
  criação, então não há pagador a esperar nem prazo depois do qual ela certamente não foi paga. Cartão
  sem resultado fica em `PROCESSING` até o provedor responder.
- **O Pix só expira a partir do prazo que o provedor devolveu**, e não do que foi pedido. Quando a
  referência é conhecida, o relógio sozinho não basta: consultar o provedor antes de expirar. Dinheiro
  que chega para uma cobrança ainda aberta aqui confirma mesmo depois do prazo, que serve para parar de
  esperar, não para recusar o que o provedor aceitou.
- **Dinheiro recebido e estado da cobrança são fatos separados** (`GOV-39`): pagamento tardio, em
  duplicidade ou com valor divergente é registrado como divergência financeira, com auditoria e
  alerta; o estado terminal não regride e nada é ativado por esse caminho.
- Estornos e chargebacks: no P0, **procedimento operacional auditado**, sem automação e sem movimentar
  dinheiro real. O comportamento-alvo está no ADR-012, e o sistema não está financeiramente pronto
  para produção sem ele.
- **O que uma pessoa registra passa só pelas funções do operador** (`PAY-06`,
  `docs/operations/runbooks/payment-treatment.md`): login individual, uma transação com a auditoria, registro que não se
  altera, sem texto livre. Nenhuma função nova pode confirmar um pagamento nem ativar ou devolver um período: as
  policies de `nexus_payment_operations` só aceitam `CANCELED` e `SUSPENDED`, e afrouxá-las exige ADR. O que o operador
  diz sobre uma cobrança é alegação: só a resposta do provedor muda o pagamento.

### Mapeamento com o provedor

- Uma tabela explícita "status do provedor → status interno", no adapter, construída **somente**
  com os status oficiais **[validar]**.
- Status desconhecido do provedor → manter `PROCESSING`, logar `WARN` e alertar. Nunca
  assumir aprovação.
- Erro do provedor é classificado pelo **código do corpo**, e não só pelo status HTTP: o limite de
  requisições pode chegar como `400` (`40004`). Corpo irreconhecível é resultado desconhecido, nunca
  recusa.
- Não inventar status e apresentá-lo como oficial.

## 4. Arquitetura

```
PaymentAPI/Controller ─► Create/Get/ConfirmPaymentUseCase ─► PaymentRepository (JdbcClient)
                                   │
                                   └─► PaymentGateway (porta)
                                         ├─ PagBankPaymentGateway   (sandbox)
                                         └─ SimulatedPaymentGateway (dev/test)
```

- `PaymentGateway` é porta de saída em `payments/application/port`, com vocabulário do
  domínio (criar cobrança, consultar cobrança). Devolve tipos próprios; nenhum tipo, nome de
  campo ou status do provedor atravessa a porta.
- Resultado da criação é um tipo selado (`ChargeOutcome`): à espera do pagador (com os dados para ele),
  em processamento, recusado, **certamente não criado** (o pedido não chegou ao provedor) e
  **desconhecido** (timeout, erro de comunicação, resposta irreconhecível). Só o adapter sabe distinguir os
  dois últimos; na dúvida, desconhecido. O primeiro libera a organização, o segundo a bloqueia.
- O adapter responde com um valor, aconteça o que acontecer no provedor. Exceção é defeito nosso, e o caso
  de uso deixa o pagamento em dúvida (`PROCESSING`), como em um timeout.
- Um provedor por vez. A Cielo é alternativa arquitetural (outro adapter da mesma porta); não
  implementar dois provedores sem necessidade de negócio.
- O adapter simulado é determinístico e cobre aprovado, pendente, recusado, cancelado, expirado, resposta
  desconhecida, timeout e indisponibilidade. **Nunca flexibilizar a recusa de subir** com ele em um endereço
  público (`PaymentsConfiguration`, `LaboratoryAddress`): é o que impede vender sem cobrar.
- Todo adapter é embrulhado por `ObservedPaymentGateway`, que mede a chamada, avisa quando ninguém sabe se a
  cobrança existe e **grava no log a referência da cobrança antes de o banco gravá-la**: sem ela o provedor não
  responde. O código do Pix nunca vai para o log.
- A ativação do PRO é feita chamando o use case do módulo `entitlements`; `payments` não
  escreve em `subscriptions`.

## 5. Fluxo de criação (sem transação aberta durante HTTP)

```
TX1: lock do plano (usage) e preço → chave → cobrança em aberto → inserir Payment(CREATED) com
     Idempotency-Key e hash do payload → há PRO vigente? (lido DEPOIS de inserir) → registrar o fim do
     período anterior, se a rotina ainda não o fez → papel de quem pede, relido sob lock → auditoria →
     commit
HTTP: chamar o provedor (timeout explícito, chave de idempotência do provedor [validar], sem repetir)
TX2: gravar ProviderReference + novo status, sobre o pagamento como ele está agora → auditoria → commit
```

- **Nunca** manter transação de banco aberta durante a chamada ao provedor.
- Falha entre `TX1` e `TX2` (crash, timeout, resposta perdida) deixa a cobrança em `CREATED`
  ou `PROCESSING` com referência interna conhecida. A documentação do provedor **não oferece
  consulta pela referência interna** (`reference_id`); as consultas exigem o identificador
  gerado pelo provedor. Recuperação, conforme o ADR-007 (seção 3): usar a notificação (que traz a
  referência interna) para obter o identificador e, sem identificador, manter `PROCESSING` com
  alerta operacional. Repetir a mesma requisição com a mesma chave, ainda dentro da original, só
  depois de provado no sandbox que ela não cobra duas vezes: o endpoint não declara a chave, e o
  adaptador (`PAY-07`) não repete.
- **Só é recusa o que o provedor documenta como anterior à cobrança.** Todo o resto é resultado
  desconhecido, inclusive um corpo de sucesso que não se consegue ler.
- **Resultado desconhecido nunca é seguido de nova criação cega.** Antes de qualquer nova
  tentativa que possa gerar outra cobrança: consultar/reconciliar a anterior.
- Nova cobrança para o mesmo tenant considera as existentes (tabela completa no ADR-007):
  `CONFIRMED` com PRO vigente → rejeitar; em aberto com o mesmo método → devolver a existente
  (permite retomar após recarregar a página); em aberto com método diferente → consultar o
  provedor sobre a existente, fora de transação, e decidir pelo que ficou gravado: só uma
  cobrança encerrada sem dinheiro libera a nova (`GOV-43`); cobrança anunciada pelo provedor e
  ainda sem resposta → rejeitar até a reconciliação perguntar por ela.
- Dinheiro recebido pelo provedor para cobrança local `EXPIRED` ou `CANCELED` **nunca é
  descartado em silêncio**: o estado não regride e o plano não é ativado automaticamente, mas a
  divergência é registrada, auditada e alertada para tratamento por runbook.

## 6. Idempotência

Persistida no banco, protegida por constraint única `(tenant_id, idempotency_key)`:

| Situação | Comportamento |
|---|---|
| Mesma chave, mesmo payload | Devolve a cobrança original (mesmo status HTTP semântico) |
| Mesma chave, payload diferente | `409` |
| Duas requisições simultâneas com a mesma chave | Uma insere; a outra lê a existente (`on conflict do nothing` + releitura) |
| Clique duplo / retry HTTP | Coberto pelas linhas acima; o frontend também bloqueia o botão |
| Notificação duplicada | A mesma linha de `payment_notifications`, uma por cobrança: a mensagem oficial não traz identificador de evento. Processamento idempotente |
| Confirmação concorrente | Lock na linha do pagamento; a segunda encontra `CONFIRMED` e vira no-op |

## 7. Notificações financeiras (webhook de entrada)

Endpoint isolado: `POST /webhooks/payments/pagbank` — sem sessão, dispensado de CSRF (só ele), corpo limitado,
rate limit, resposta rápida.

1. Validar a autenticidade pelo **mecanismo oficial do provedor**, sobre o corpo
   bruto (`PagBankAuthenticity`). A instalação nomeia **um** em `NEXUS_PAGBANK_NOTIFICATION_PROOF`; o da API de
   Pedidos é `x-authenticity-token`, e qual a conta entrega de fato, **[validar]**. É proibido aceitar um mecanismo
   alternativo só porque a credencial dele existe, e nenhum formato de mensagem é aceito sem prova.
   **É proibido inventar esquema HMAC ou qualquer assinatura não documentada pelo provedor.** Notificação não autêntica → rejeitar e registrar log de segurança (sem payload).
2. Extrair apenas dois identificadores: o da cobrança no provedor e o nosso. Estado e valor da mensagem
   não são lidos.
3. Localizar a cobrança interna por **lookup restrito** (função `SECURITY DEFINER` de
   propósito único: referência do provedor → `tenant_id` + `payment_id`; sem ela, o nosso
   identificador). **O tenant vem dessa associação interna**, nunca de campo do payload.
4. Anotar a cobrança em `payment_notifications`, antecipar a consulta na mesma transação e responder. O
   endpoint **não chama o provedor**: quem pergunta é a rotina do `PAY-06`.
5. **Consultar o provedor de forma autenticada** e validar, contra a cobrança original:
   referência, identificador do pagamento, **valor**, **moeda**, **status**, conta do recebedor
   quando aplicável e associação com a contratação.
6. Aplicar a transição e, se confirmado, ativar o PRO (seção 8).
7. Responder sucesso apenas quando a cobrança foi anotada de forma durável, ou quando reenviar não
   mudaria nada (cobrança desconhecida, evento posterior à venda); caso contrário, erro, para o
   provedor reenviar **[validar: política de reenvio]**.

- Divergência de valor ou moeda → **não confirmar**, registrar log de segurança e alertar.
- Cobrança desconhecida → responder como a qualquer outra, sem revelar que não existe; contada na métrica.
- O mesmo passo 5 é acionado pela reconciliação periódica (`PAY-06`), que não depende de notificação:
  o webhook acelera; a consulta autenticada é a autoridade. A leitura do pagamento pelo cliente nunca
  chama o provedor: antecipa a próxima consulta da rotina, com pausa mínima. Quem consulta marca a
  consulta seguinte **antes** de chamar o provedor.
- Uma cobrança anunciada só é dada por respondida com uma resposta que encerra o assunto. "Ainda em decisão" não
  encerra o de um pagamento já finalizado sem dinheiro, nem o de uma segunda cobrança: ninguém mais olharia para elas.
- A falha de uma consulta não impede as outras do mesmo pagamento. O que só o log conta (um estorno visto na consulta)
  é escrito onde é encontrado, antes de qualquer passo que possa falhar.

## 8. Ativação do PRO (uma unidade transacional)

1. Travar o estado do plano (`usage`) e, depois, a linha da cobrança (`for update`), nesta ordem
   (ADR-006): travar a cobrança primeiro pode dar impasse com uma contratação.
2. Validar o estado (não terminal divergente).
3. Marcar `CONFIRMED` idempotentemente.
4. Registrar a assinatura PRO e o período (use case de `entitlements`).
5. Atualizar entitlements/limite.
6. Registrar auditoria.
7. Commit.

Falha em qualquer passo → rollback completo; a cobrança permanece confirmável e a
reconciliação tenta novamente. A consulta ao provedor (seção 7, passo 5) acontece **antes** de
abrir essa transação.

Garantia a provar em teste: N confirmações concorrentes ou repetidas resultam em **exatamente
uma** ativação, um evento de confirmação e um de ativação.

## 9. Meios de pagamento

| Meio | Regras do produto | Provedor |
|---|---|---|
| Pix | QR Code, copia e cola com botão de copiar, valor, validade, status com atualização controlada (intervalo crescente, limite de tentativas, para ao sair da tela); recuperar a cobrança após recarregar | Campos e simulação **[validar]** |
| Débito | Captura protegida, autenticação 3DS, tratamento do desafio, recusa tratada, opção de trocar de método. Não presumir aceitação por todo cartão/emissor | SDK, sessão e chamadas 3DS **[validar]** |
| Crédito | Total exibido, à vista no escopo inicial, aprovação e recusa tratadas, consulta de status após falha/timeout | Proteção do cartão e campos **[validar]** |

- Restrição real de conta, sandbox ou emissor em qualquer meio é documentada com o impacto —
  não contornada com simulação apresentada como homologação.
- Origens de script/frame do SDK do provedor entram na CSP **somente na rota de checkout**, uma
  a uma e por diretiva, sem curinga, `unsafe-inline` ou `unsafe-eval` (`GOV-20`). A documentação
  oficial só confirma a origem do script do SDK; as demais são observadas em sandbox com a
  política em modo somente-relatório antes de serem impostas. Se o débito com 3DS não couber na
  política, a saída é decisão do responsável (`GOV-22`), nunca afrouxamento silencioso.

## 10. Segurança e dados

- Não persistir nem logar: PAN completo, CVV, validade, dado criptografado do cartão, payload
  de requisição/resposta do provedor, credenciais.
- Persistir no máximo o que o provedor devolver para exibição e o negócio exigir (ex.: bandeira
  e últimos dígitos **[validar]**).
- **Dados do pagador — minimização (`GOV-19`).** Coletar somente os campos que o contrato
  oficial do provedor exige para o meio de pagamento escolhido (ADR-007, seção 10, campo a
  campo). CPF ou CNPJ, nome, e-mail, telefone e endereço são repassados ao provedor e **não são
  persistidos**: nada em tabela, cache, fila, evento, sessão ou armazenamento do navegador. Nunca
  aparecem em log, auditoria, métrica, trace, `toString`, mensagem de validação ou Problem
  Details. O backend rejeita campo do pagador que o meio escolhido não prevê.
- O hash de payload da idempotência nunca é calculado sobre dado do pagador em claro (um CPF é
  reversível por força bruta).
- Credenciais do provedor só em variável de ambiente do backend; nunca no bundle do frontend.
- Auditoria registra: cobrança criada, confirmada, recusada, cancelada, expirada e divergência, **só com o
  `payment_id`**, e PRO ativado, **só com o identificador do período**, nunca o do pagamento: é o único destes que a
  consulta geral mostra. A trilha não tem coluna para valor ou método, que estão no pagamento e no histórico de
  estados. **A consulta geral da trilha nunca devolve eventos de pagamento** (`AuditAction.financial()`): ela
  também é do ADMIN, que não vê nada financeiro (`GOV-25`). Um tipo de recurso financeiro novo precisa entrar
  nessa regra.
- Escopo de segurança de dados de cartão e limitações: `docs/security/`.

## 11. Testes

Cenários obrigatórios (suíte local, com adapter simulado e stubs de contrato):

Pix confirmado, pendente e expirado · débito aprovado com 3DS e recusado · crédito aprovado e
recusado · timeout · falha de comunicação · webhook inválido, repetido e fora de ordem · valor
divergente · moeda divergente · cobrança de tenant diferente · usuário sem role `OWNER` ·
clique duplo · idempotência concorrente · confirmação concorrente · ativação única do PRO ·
retomada após recarregar a página · falha durante a atualização da assinatura (rollback) ·
recuperação após resposta perdida.

Regras:

- **Local**: adapter simulado + stubs HTTP versionados. Stubs só com campos confirmados
  **[validar]**.
- **Homologação sandbox**: tarefa/tag separada, opt-in, com credencial de sandbox fornecida
  por ambiente; evidências (requisições sem dados sensíveis, IDs, status, horário) em
  `evidence/`. Sem credencial → teste ignorado com motivo, nunca aprovado.
- Nenhum teste da suíte normal resolve o host do provedor.

## 12. Checklist rápido

- [ ] Todo detalhe do provedor usado está validado na documentação oficial e registrado com a
      fonte?
- [ ] Valor em centavos inteiros; nenhum `double`/`float`?
- [ ] Nenhuma transação aberta durante chamada HTTP?
- [ ] Idempotência persistida, com teste concorrente?
- [ ] Resultado desconhecido leva a reconciliação, não a nova cobrança?
- [ ] Webhook: autenticidade oficial + consulta autenticada + tenant por associação interna?
- [ ] Valor, moeda, referência e status conferidos antes de ativar?
- [ ] Ativação única provada sob concorrência?
- [ ] Nada de cartão em banco, log, auditoria ou trace?
- [ ] Suíte normal sem chamadas ao provedor; sandbox separado e autorizado?
