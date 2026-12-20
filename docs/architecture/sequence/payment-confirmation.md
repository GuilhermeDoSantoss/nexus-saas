# Sequência — Confirmação financeira e ativação do PRO

> **Summary (EN):** A provider notification is only a trigger. The application checks its
> authenticity with the provider's official mechanism, finds the payment through a narrow
> lookup by provider reference, queries the provider with authenticated credentials, verifies
> reference, amount, currency and status, and only then — in one tenant transaction and under a
> row lock — confirms the payment and activates PRO. Duplicate and out-of-order notifications
> are no-ops. Reconciliation by polling covers the case where no notification arrives.

Status: Proposta inicial — sem código implementado.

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
        W->>UC: Referência do provedor e identificador do evento
        UC->>DB: Lookup restrito por provider + provider_reference
        alt Cobrança desconhecida
            DB-->>UC: Vazio
            UC-->>W: Ignorada e registrada para operação
            W-->>P: Recebida
        else Cobrança localizada
            DB-->>UC: tenant_id e payment_id internos
            Note over UC,P: Nenhuma transação de banco aberta durante a consulta
            UC->>G: Consulta autenticada de status pela referência
            G->>P: Consulta com credenciais do recebedor
            P-->>G: Estado atual da cobrança
            G-->>UC: Referência, identificador, valor, moeda, status
            UC->>UC: Confere referência interna, payment id,<br/>valor, moeda BRL e status
            alt Qualquer divergência
                UC-->>W: Não confirma - alerta de segurança
                W-->>P: Recebida
            else Dados conferem
                UC->>T: Transação no tenant obtido do banco
                T->>DB: BEGIN e set_config app.tenant_id
                UC->>DB: INSERT payment_events<br/>ON CONFLICT DO NOTHING
                UC->>DB: SELECT payments FOR UPDATE
                Note over UC,DB: O lock de linha serializa confirmações concorrentes
                alt Pagamento já em estado terminal
                    T->>DB: COMMIT sem efeitos
                    Note over UC: No-op idempotente:<br/>notificação duplicada ou fora de ordem
                else Status do provedor ainda não é pago
                    UC->>DB: UPDATE payments para o estado correspondente
                    T->>DB: COMMIT
                else Pago e conferido
                    UC->>DB: UPDATE payments para CONFIRMED com confirmed_at
                    UC->>E: Ativar PRO pelo período contratado
                    E->>DB: Encerra a assinatura vigente
                    E->>DB: INSERT subscriptions PRO com payment_id e vigência
                    UC->>DB: INSERT audit_events - pagamento confirmado e assinatura alterada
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
    participant J as Rotina de reconciliação
    participant UC as ConfirmPaymentUseCase
    participant G as PaymentGateway
    participant P as Provedor de pagamentos
    participant DB as PostgreSQL

    loop Atualização controlada do status
        B->>C: GET .../payments/{paymentId}
        C->>DB: Lê o pagamento no tenant autorizado
        C-->>B: Estado persistido
    end

    opt Pagamento em CREATED, AWAITING_PAYMENT ou PROCESSING além do intervalo previsto
        J->>UC: Reconciliar o pagamento
        UC->>G: Consulta autenticada de status pela referência interna
        G->>P: Consulta
        P-->>G: Estado atual ou cobrança inexistente
        G-->>UC: Resultado
        UC->>DB: Mesma transação de confirmação da seção 1<br/>lock de linha, transição idempotente, ativação se pago
    end
```

A reconciliação usa **exatamente o mesmo use case** e a mesma transação da seção 1. Ela existe
porque a notificação pode não chegar (ambiente local sem URL pública, falha de entrega,
indisponibilidade momentânea do endpoint).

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
| Notificação nunca chega | Reconciliação por consulta cobre o caso |

## Limitações e pontos a confirmar

- **Contrato do provedor não validado.** O mecanismo oficial de autenticidade das
  notificações, o formato do payload, a política de reenvio, o endpoint de consulta e os nomes
  dos estados precisam ser confirmados na documentação oficial do PagBank. Os estados do
  provedor não são nomeados aqui de propósito.
- **Resposta HTTP ao provedor** em cada ramo (o que provoca ou evita reenvio) depende da
  política de retry oficial.
- **Disparo da reconciliação:** rotina agendada, verificação sob demanda quando o `OWNER`
  consulta o status, ou ambas. Intervalos e limites de tentativas ainda não definidos.
- **Processamento síncrono no P0.** Com a Transactional Outbox (P1), a notificação pode ser
  apenas enfileirada e confirmada por um worker.
- **Estorno e chargeback** não estão modelados; devem ser definidos antes de considerar o
  sistema financeiramente pronto para produção.
- **Renovação com PRO vigente:** regra de extensão ou bloqueio ainda a definir.

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
- [ADR-008 — Transactional Outbox e RabbitMQ](../../adr/ADR-008-transactional-outbox-and-rabbitmq.md)
