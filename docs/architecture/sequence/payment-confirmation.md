# Sequência — Confirmação financeira e ativação do PRO

> **Summary (EN):** A provider notification is only a reason to ask. The endpoint checks who sent it
> with the provider's official mechanism, finds the payment through a narrow lookup, writes down which
> charge it is about and brings the next check forward; it never calls the provider. A scheduled routine
> then queries the provider with authenticated credentials, verifies reference, amount, currency and
> status, and only then — in one tenant transaction and under a row lock — confirms the payment and
> activates PRO. Duplicate and out-of-order notifications are no-ops. Money that arrives for a charge already closed here, or for an organization that already
> has a PRO period, is recorded as a financial divergence and never activates anything by itself.
> The same routine covers the case where no notification arrives. The provider can only be queried by its
> own identifiers, so a payment whose creation was never answered depends on the notification, or on a
> person, to learn which charge is its own.

Status: implementado com o provedor simulado, em 2026-12-30, e com o adapter do Pix pelo PagBank, em 2026-12-31. O `PAY-04` fez a transação da seção 3, o `PAY-06` a rotina
da seção 2 e o `PAY-05` a recepção da seção 1 ([pagamentos](../PAYMENTS.md), seções 4 e 5). As decisões são do
[ADR-007](../../adr/ADR-007-payment-integration-strategy.md), da `GOV-38` e da `GOV-39`. Nenhuma chamada foi
feita ao PagBank e nenhuma notificação real chegou (`EXT-03`, `EXT-04`); sem um mecanismo de prova configurado, toda mensagem é recusada.

## 1. A notificação provoca a consulta

Quem recebe a mensagem não consulta o provedor. Prova quem a enviou, anota de qual cobrança se trata e antecipa a
consulta; a resposta sai em milissegundos, e o trabalho fica com a rotina da seção 2.

```mermaid
sequenceDiagram
    autonumber
    participant P as Provedor de pagamentos
    participant W as Endpoint de notificações
    participant UC as ReceivePaymentNotificationUseCase
    participant DB as PostgreSQL

    P->>W: POST /webhooks/payments/pagbank
    W->>W: Prova oficial de quem enviou, sobre os bytes que chegaram
    alt Sem prova
        W-->>P: 401 - nenhum pagamento é procurado
    else Autêntica
        alt Evento posterior à venda - notificationCode e notificationType
            W-->>P: 204 - contado e registrado, sem efeito
        else Notificação de um pedido
            W->>W: Lê só dois identificadores: o da cobrança e o nosso
            W->>UC: Cobrança e, se veio, o nosso identificador
            UC->>DB: Lookup restrito pela cobrança e, se ela ainda é<br/>desconhecida aqui, pelo nosso identificador
            alt Nenhum pagamento daqui
                UC-->>W: Desconhecida
            else Pagamento localizado
                DB-->>UC: tenant_id e payment_id internos
                UC->>DB: BEGIN e set_config app.tenant_id
                UC->>DB: Anota a cobrança em payment_notifications
                UC->>DB: Antecipa a próxima consulta, com pausa mínima de 15 s
                UC->>DB: COMMIT
                UC-->>W: Anotada
            end
            W-->>P: 204 nos dois casos: a resposta não diz se o pagamento existe
        end
    end
```

## 2. A rotina que pergunta

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser - OWNER
    participant C as PaymentController
    participant J as Rotina de reconciliação, a cada 10 s
    participant UC as ConfirmPaymentUseCase
    participant G as PaymentGateway
    participant P as Provedor de pagamentos
    participant DB as PostgreSQL

    loop Atualização controlada do status
        B->>C: GET .../payments/{paymentId}
        C->>DB: Lê o pagamento no tenant autorizado
        opt Ainda sem desfecho
            C->>DB: Antecipa a próxima consulta, com pausa mínima de 15 s
        end
        C-->>B: Estado persistido
    end

    J->>DB: Função restrita: até 20 pagamentos com a consulta vencida
    DB-->>J: Só identificadores
    loop Cada um, no contexto da sua organização e sem pessoa
        J->>DB: Transação curta: trava a consulta, marca a seguinte<br/>e lê as cobranças anunciadas sem resposta
        alt Outra instância já a pegou
            Note over J,DB: Passa ao próximo, sem esperar
        else Consulta desta instância
            loop Cada cobrança anunciada pelo provedor
                J->>UC: Confirmar por essa cobrança
                UC->>G: Consulta autenticada, sem transação aberta
                G->>P: Consulta
                P-->>G: Estado atual, valor e de qual pagamento é
                G-->>UC: Resposta, ou nenhuma
                UC-->>J: O que mudou
                opt Houve resposta
                    J->>DB: Marca a cobrança como respondida,<br/>se não foi anunciada de novo nesse meio tempo
                end
            end
            opt O pagamento ainda tem o que perguntar por si
                J->>UC: Confirmar pela cobrança que ele conhece,<br/>ou pela que uma pessoa informou
                UC->>G: Consulta autenticada, sem transação aberta
                G->>P: Consulta
                P-->>G: Estado atual da cobrança
                G-->>UC: Resposta, ou nenhuma
                Note over UC,DB: Com resposta que muda algo, a transação da seção 3
            end
        end
    end
```

A consulta seguinte é marcada **antes** de o provedor ser chamado, então uma queda no meio só a adia. A rotina
existe com ou sem notificação: sem URL pública, com a entrega falhando ou com o endpoint fora do ar, o pagamento que
conhece a sua cobrança é consultado do mesmo jeito.

A consulta usa sempre um identificador do provedor: não há consulta pela referência interna. Quando a resposta da
criação se perde, o pagamento fica sem saber qual é a sua cobrança, e três coisas podem resolver isso:

| O que acontece | Efeito |
|---|---|
| A notificação traz a cobrança, e o provedor a mostra como deste pagamento | A cobrança é gravada no pagamento, e a resposta vale como qualquer outra: pago ativa o PRO, recusado libera a organização |
| Uma pessoa informa a cobrança (`GOV-39`) | O mesmo |
| Nada disso | Um Pix vai a `EXPIRED` dois minutos depois da validade, só pelo relógio: o código para pagar estava na resposta perdida. Um cartão nunca vence: alerta e runbook |

Se o provedor anunciou uma cobrança e não responde sobre ela, o relógio não encerra esse Pix por um dia, porque o
dinheiro pode estar ali. Depois disso ele vence como os outros, a cobrança continua a ser consultada, e o que ela
trouxer é dinheiro atrasado. Uma consulta que falha não impede as outras do mesmo pagamento.

## 3. A confirmação, em uma transação

É a mesma para toda resposta, tenha a pergunta nascido de uma notificação, do intervalo da rotina, de uma pessoa ou de
uma compra por outro meio, que consulta a cobrança em aberto antes de decidir ([contratação](checkout.md)).

```mermaid
sequenceDiagram
    autonumber
    participant UC as ConfirmPaymentUseCase
    participant T as TenantTransactionRunner
    participant E as entitlements - ativação de assinatura
    participant DB as PostgreSQL

    Note over UC: Já com a resposta do provedor: pagamento,<br/>cobrança, valor, moeda e estado
    alt O provedor ainda espera o pagador, ou não soube responder
        Note over UC: Nada muda, e nenhuma transação é aberta
    else A cobrança é de outro pagamento
        Note over UC: Nada é gravado: não se sabe<br/>de quem é o dinheiro. Falha visível, ou<br/>aviso se alguém só a indicou
    else Pago, recusado, cancelado, ou Pix à espera depois da validade
        UC->>T: Transação no tenant obtido do banco
        T->>DB: BEGIN e set_config app.tenant_id
        UC->>DB: SELECT usage FOR UPDATE e depois payments FOR UPDATE
        Note over UC,DB: Ordem de locks do ADR-006. O lock de linha<br/>serializa confirmações concorrentes
        opt O pagamento ainda não conhecia a sua cobrança
            UC->>DB: UPDATE payments com a referência do provedor
        end
        UC->>UC: Confere cobrança, valor e moeda BRL<br/>contra o pagamento como ele está agora
        alt Já CONFIRMED pela mesma cobrança, ou já encerrado aqui e sem dinheiro no provedor
            T->>DB: COMMIT sem efeitos
            Note over UC: No-op idempotente:<br/>notificação duplicada ou fora de ordem
        else CONFIRMED aqui e recusado ou cancelado no provedor
            T->>DB: COMMIT sem efeitos
            Note over UC: Aviso no log: o dinheiro pode estar saindo.<br/>Quem decide é uma pessoa
        else Dinheiro com outro valor, outra moeda ou de uma segunda cobrança,<br/>ou recebido depois de EXPIRED, CANCELED ou DECLINED aqui
            UC->>DB: INSERT da divergência financeira e da auditoria, uma vez
            T->>DB: COMMIT - o estado não muda e nada é ativado
            Note over UC: Alerta e runbook
        else Recusado ou cancelado no provedor, ou Pix vencido há mais de 2 min
            UC->>DB: UPDATE payments para DECLINED, CANCELED ou EXPIRED,<br/>e auditoria
            T->>DB: COMMIT
        else Pago e conferido
            UC->>DB: UPDATE payments para CONFIRMED com confirmed_at
            UC->>E: Ativar PRO pelo período contratado
            alt Já existe período PRO vigente
                UC->>DB: INSERT da divergência financeira e auditoria
                Note over UC: Pagamento duplicado: nenhum segundo período,<br/>alerta e procedimento de devolução
            else Sem período PRO vigente
                E->>DB: INSERT subscriptions PRO com payment_id e vigência
                UC->>DB: INSERT audit_events - pagamento confirmado e assinatura ativada
            end
            T->>DB: COMMIT
        end
    end
```

## Regras e invariantes representadas

- **A notificação não confirma nada.** Ela apenas provoca uma consulta autenticada; o que
  decide é a resposta obtida diretamente do provedor. O que a mensagem diz sobre estado e valor nem é lido.
- **Quem recebe não consulta.** O provedor não espera por ele mesmo, uma rajada de mensagens não vira uma rajada de
  consultas, e a repetição da mesma mensagem é uma pergunta só.
- **Autenticidade pelo mecanismo oficial.** A verificação usa o mecanismo documentado pelo
  provedor, e só o que a instalação escolheu. Não se inventa um esquema de assinatura. Os eventos posteriores à venda
  (saldo disponível, contestação, cancelamento) chegam ao mesmo endereço em um formato sem prova documentada: precisam da
  mesma prova que os outros, são contados com ou sem ela, e não têm efeito nenhum.
- **Tenant vem do banco.** A organização é a do pagamento encontrado pela cobrança ou, se ela ainda é desconhecida,
  pelo identificador que nós demos ao provedor. Nenhum tenant informado na notificação é usado.
- **Lookup restrito.** Duas funções, cada uma por um valor exato, devolvem apenas `tenant_id` e `payment_id`; não
  listam pagamentos nem expõem valores.
- **Quem diz de quem é a cobrança é o provedor.** O identificador na mensagem só leva até o pagamento. A cobrança só é
  gravada nele depois que a consulta a mostra como dele.
- **Conferência completa antes de ativar:** referência interna, identificador, valor, moeda e
  status. Valor ou moeda divergente nunca ativa o plano.
- **Unidade transacional da ativação:** localizar e travar a cobrança, transicionar para
  `CONFIRMED`, registrar a assinatura PRO e seu período, atualizar os entitlements e auditar —
  tudo confirma junto ou nada confirma.
- **O dinheiro recebido nunca some.** Pagamento de uma cobrança já encerrada aqui, ou um segundo
  pagamento com PRO vigente, é gravado como divergência financeira na mesma transação, com auditoria
  (`GOV-39`). O estado da cobrança não regride e nenhum período é criado por esse caminho.
- **Organização suspensa não perde o que pagou.** O pagamento é confirmado e o período ativado; o
  bloqueio da organização continua (`GOV-39`).
- **Ativação única.** Três barreiras: lock de linha em `payments`, estado terminal absorvendo
  repetições e índice único `(tenant_id, payment_id)` em `subscriptions`.
- **Sem transação aberta durante HTTP externo.**
- **O browser não ativa plano.** Retorno do navegador, QR Code exibido ou mensagem de sucesso
  do JavaScript não têm efeito sobre a assinatura.

## Caminhos de falha

| Situação | Resultado |
|---|---|
| Notificação sem prova de quem enviou | `401`; nenhuma consulta e nenhuma escrita; métrica e linha no log |
| Notificação repetida | A mesma linha em `payment_notifications`, com a hora nova: mais uma pergunta, e o pagamento já encerrado não muda |
| Notificação fora de ordem (ex.: "aguardando" depois de pago) | O que ela diz não é usado. A consulta traz o estado atual, e o estado terminal não regride |
| Mais de cinco cobranças sem resposta para o mesmo pagamento | A sexta não é anotada (a do próprio pagamento sempre é); métrica e aviso no log |
| O banco falha ao anotar | `5xx`. Quem conhece a sua cobrança é consultado do mesmo jeito; os outros dependem de o provedor reenviar, ou de uma pessoa |
| Valor ou moeda divergente | Não confirma; alerta para investigação |
| Cobrança desconhecida daqui, ou de outro recebedor | `204`, sem escrita; métrica e linha no log |
| Uma mensagem autêntica nomeia o pagamento errado | O provedor mostra a cobrança como de outro: nada é gravado, e o pagamento segue esperando a sua |
| Cobrança anunciada para um pagamento já encerrado sem dinheiro, e ainda em decisão no provedor | Não conta como resposta: é consultada de novo até haver uma |
| Estorno visto na consulta de um pagamento `CONFIRMED` | Nada muda; aviso no log e contador, para uma pessoa |
| Consulta ao provedor falha ou expira | Nada é alterado; a reconciliação tentará novamente |
| Duas confirmações concorrentes | A segunda espera o lock, encontra `CONFIRMED` e encerra sem efeitos |
| Falha ao registrar a assinatura | `ROLLBACK`: o pagamento **não** fica `CONFIRMED` sem PRO ativo; nova tentativa pela reconciliação |
| Pix vencido sem pagamento | Transição para `EXPIRED`; plano vigente preservado |
| Pix pago depois de `EXPIRED` ou `CANCELED` aqui | O estado não muda e o PRO não é ativado; divergência registrada, alerta e runbook |
| Segunda cobrança paga com PRO vigente | A cobrança fica `CONFIRMED`, porque o dinheiro entrou; nenhum segundo período; divergência registrada para devolução |
| Notificação nunca chega | Reconciliação por consulta cobre o caso |

## Limitações e pontos a confirmar

- **Contrato validado na documentação, não em sandbox.** Consultas, estados e formato da notificação
  estão no ADR-007, com a fonte de cada um. Há dois mecanismos oficiais de autenticidade, e só o
  sandbox mostra qual acompanha as notificações configuradas no pedido (`EXT-03`). Os estados do
  provedor não são nomeados aqui de propósito: a tradução é do adapter.
- **Endereço público HTTPS** para as notificações ainda não existe (`EXT-04`).
- **Resposta HTTP ao provedor:** a documentação não publica política de reenvio. Os exemplos oficiais respondem `401` à
  mensagem sem prova e `204` à aceita, e é o que o endpoint faz. O que acontece depois de um `5xx` só o sandbox mostra.
- **Contestação e cancelamento não são percebidos sozinhos.** O evento que os anuncia não tem prova documentada, e a
  consulta do que ele nomeia só existe em uma API legada, fora do escopo do P0.
- **Disparo da reconciliação:** agendador dentro da aplicação (`GOV-40`), antecipado quando o `OWNER` consulta o
  status. O intervalo cresce com a idade do pagamento, de um minuto a uma hora, sem limite de tentativas enquanto não
  houver desfecho ([pagamentos](../PAYMENTS.md), seção 4.1).
- **Estorno e chargeback** não são automatizados no P0: há um procedimento operacional auditado
  (`GOV-39`), sem movimentar dinheiro real. Enquanto for assim, o sistema não está financeiramente
  pronto para produção.
- **Contratação com PRO vigente** é recusada no checkout (`GOV-38`). Duas cobranças abertas em momentos
  diferentes ainda podem ser pagas as duas; é o caso de pagamento duplicado acima.

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
- [ADR-008 — Transactional Outbox e RabbitMQ](../../adr/ADR-008-transactional-outbox-and-rabbitmq.md)
