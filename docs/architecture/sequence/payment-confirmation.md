# Sequência — Confirmação financeira e ativação do PRO

> **Summary (EN):** A provider notification is only a trigger. The application checks its
> authenticity with the provider's official mechanism, finds the payment through a narrow
> lookup by provider reference, queries the provider with authenticated credentials, verifies
> reference, amount, currency and status, and only then — in one tenant transaction and under a
> row lock — confirms the payment and activates PRO. Duplicate and out-of-order notifications
> are no-ops. Money that arrives for a charge already closed here, or for an organization that already
> has a PRO period, is recorded as a financial divergence and never activates anything by itself.
> Reconciliation by polling covers the case where no notification arrives, and it is what confirms a
> payment today; the provider can only be queried by its own identifiers.

Status: desenho conciliado em 2026-12-29 com o contrato do provedor
([ADR-007](../../adr/ADR-007-payment-integration-strategy.md)) e com as decisões financeiras `GOV-38` e
`GOV-39`. As tabelas de pagamento, histórico e divergências existem desde o `PAY-02`
([pagamentos](../PAYMENTS.md)). O `PAY-04` implementou o `ConfirmPaymentUseCase` desenhado abaixo, da consulta
ao provedor ao `COMMIT`, com o provedor simulado, e o `PAY-06` a rotina de reconciliação da seção 2, que é quem o
dispara hoje. Ainda não existem o endpoint de notificações com `payment_events` (`PAY-05`), desenhado na seção 1,
nem o adapter do PagBank.

## 1. Confirmação a partir da notificação do provedor

```mermaid
sequenceDiagram
    autonumber
    participant P as Provedor de pagamentos
    participant W as Endpoint de notificações
    participant UC as ConfirmPaymentUseCase
    participant G as PaymentGateway
    participant T as TenantTransactionRunner
    participant E as entitlements - ativação de assinatura
    participant DB as PostgreSQL

    P->>W: POST /webhooks/payments/pagbank
    W->>W: Verificação oficial de autenticidade da notificação
    alt Notificação não autêntica ou malformada
        W-->>P: Rejeitada - nada é processado
    else Notificação aceita
        W->>UC: Identificadores da cobrança no provedor e referência interna
        UC->>DB: Lookup restrito pela referência do provedor ou, se ela<br/>ainda é desconhecida aqui, pela referência interna
        alt Cobrança desconhecida
            DB-->>UC: Vazio
            UC-->>W: Ignorada e registrada para operação
            W-->>P: Recebida
        else Cobrança localizada
            DB-->>UC: tenant_id e payment_id internos
            Note over UC,P: Nenhuma transação de banco aberta durante a consulta
            UC->>G: Consulta autenticada de status pelo identificador do provedor
            G->>P: Consulta com credenciais do recebedor
            P-->>G: Estado atual da cobrança
            G-->>UC: Referência, identificador, valor, moeda, status
            alt O provedor ainda espera o pagador, ou não soube responder
                Note over UC: Nada muda, e nenhuma transação é aberta
                UC-->>W: Processada
                W-->>P: Recebida
            else Pago, recusado ou cancelado no provedor
                UC->>T: Transação no tenant obtido do banco
                T->>DB: BEGIN e set_config app.tenant_id
                UC->>DB: INSERT payment_events<br/>ON CONFLICT DO NOTHING
                UC->>DB: SELECT usage FOR UPDATE e depois payments FOR UPDATE
                Note over UC,DB: Ordem de locks do ADR-006. O lock de linha<br/>serializa confirmações concorrentes
                UC->>UC: Confere pagamento, cobrança, valor e moeda BRL<br/>contra o pagamento como ele está agora
                alt A cobrança pertence a outro pagamento
                    T->>DB: ROLLBACK
                    Note over UC: Nada é gravado: não se sabe de quem é o dinheiro.<br/>Falha visível para a operação
                else Já CONFIRMED pela mesma cobrança, ou já encerrado aqui e sem dinheiro no provedor
                    T->>DB: COMMIT sem efeitos
                    Note over UC: No-op idempotente:<br/>notificação duplicada ou fora de ordem
                else Dinheiro com outro valor, outra moeda ou de outra cobrança,<br/>ou recebido depois de EXPIRED, CANCELED ou DECLINED aqui
                    UC->>DB: INSERT da divergência financeira e da auditoria, uma vez
                    T->>DB: COMMIT - o estado não muda e nada é ativado
                    Note over UC: Alerta e runbook
                else Recusado ou cancelado no provedor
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
                UC-->>W: Processada
                W-->>P: Recebida
            end
        end
    end
```

## 2. Caminho alternativo — reconciliação por consulta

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
        J->>DB: Transação curta: trava a consulta e marca a seguinte
        alt Outra instância já a pegou
            Note over J,DB: Passa ao próximo, sem esperar
        else Consulta desta instância
            J->>UC: Confirmar o pagamento
            alt Identificador do provedor já conhecido
                UC->>G: Consulta autenticada de status por esse identificador, sem transação aberta
                G->>P: Consulta
                P-->>G: Estado atual da cobrança
                G-->>UC: Resultado
                opt O resultado muda alguma coisa
                    UC->>DB: Mesma transação de confirmação da seção 1<br/>lock de linha, transição idempotente, ativação se pago.<br/>Um Pix ainda à espera, vencido há mais de 2 min, vai a EXPIRED
                end
            else Identificador desconhecido - a resposta da criação se perdeu
                Note over UC,P: O provedor não tem consulta pela referência interna, e a criação<br/>não pode ser repetida: os dados do pagador não são guardados
                Note over UC,DB: Novas cobranças seguem bloqueadas, esperando a notificação.<br/>Um Pix vai a EXPIRED depois da validade com margem.<br/>Um cartão, só por alerta e runbook
            end
        end
    end
```

A reconciliação usa **exatamente o mesmo use case** e a mesma transação da seção 1. A consulta seguinte é marcada
antes de o provedor ser chamado, então uma queda no meio só a adia. Ela existe
porque a notificação pode não chegar (ambiente local sem URL pública, falha de entrega,
indisponibilidade momentânea do endpoint). A consulta usa sempre o identificador do provedor: não há
consulta pela referência interna. Quando a resposta da criação se perde antes de ele ser gravado, a
notificação é o único caminho automático (ADR-007, seção 3).

## Regras e invariantes representadas

- **A notificação não confirma nada.** Ela apenas dispara uma consulta autenticada; o que
  decide é a resposta obtida diretamente do provedor.
- **Autenticidade pelo mecanismo oficial.** A verificação usa o mecanismo documentado pelo
  provedor. Não se inventa um esquema de assinatura.
- **Tenant vem do banco.** A organização é obtida da associação interna entre a referência do
  provedor e a cobrança criada anteriormente. Nenhum tenant informado na notificação é usado.
- **Lookup restrito.** A função devolve apenas `tenant_id` e `payment_id` para uma referência
  exata; não lista pagamentos nem expõe valores.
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
| Notificação com autenticidade inválida | Rejeitada; nenhuma consulta e nenhuma escrita; métrica e log de segurança |
| Notificação repetida | Evento já registrado e pagamento em estado terminal: no-op |
| Notificação fora de ordem (ex.: "aguardando" depois de pago) | O estado terminal não regride; no-op |
| Valor ou moeda divergente | Não confirma; alerta para investigação |
| Referência de cobrança de outro recebedor ou desconhecida | Ignorada e registrada |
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
- **Resposta HTTP ao provedor** em cada ramo (o que provoca ou evita reenvio): a documentação não
  publica política de reenvio nem resposta esperada. Por isso o sistema não depende da notificação.
- **Disparo da reconciliação:** agendador dentro da aplicação (`GOV-40`), antecipado quando o `OWNER` consulta o
  status. O intervalo cresce com a idade do pagamento, de um minuto a uma hora, sem limite de tentativas enquanto não
  houver desfecho ([pagamentos](../PAYMENTS.md), seção 4.1).
- **Processamento síncrono no P0.** Com a Transactional Outbox (P1), a notificação pode ser
  apenas enfileirada e confirmada por um worker.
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
