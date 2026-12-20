# Sequência — Checkout do plano PRO

> **Summary (EN):** Only an OWNER can start a PRO purchase. The payment intent is persisted
> with its `Idempotency-Key` before the provider is called; the provider call happens outside
> any database transaction; the result is persisted in a second transaction. An unknown outcome
> leaves the payment in `PROCESSING` and must be reconciled before any retry. Creating a charge
> never activates the plan.

Status: Proposta inicial — sem código implementado.

```mermaid
sequenceDiagram
    autonumber
    actor O as OWNER
    participant B as Browser
    participant S as SDK oficial do provedor
    participant C as PaymentController
    participant UC as CreatePaymentUseCase
    participant T as TenantTransactionRunner
    participant DB as PostgreSQL
    participant G as PaymentGateway
    participant P as Provedor de pagamentos

    O->>B: Escolhe PRO e o método: Pix, débito ou crédito
    opt Cartão
        B->>S: Dados do cartão
        S-->>B: Dados protegidos pelo mecanismo oficial
        Note over B,S: Número completo e CVV não são enviados<br/>em claro ao Nexus
    end
    B->>C: POST /app/api/v1/organizations/{tenantId}/payments<br/>Idempotency-Key, plano e método
    C->>UC: execute com TenantContext
    UC->>UC: Autoriza: somente OWNER
    alt Não é OWNER
        UC-->>C: Negado
        C-->>B: 403 Problem Details
    else OWNER
        UC->>UC: Obtém preço, moeda e período do catálogo do backend
        rect rgb(235, 245, 255)
            Note over UC,DB: TX1 - registrar a intenção
            UC->>T: Transação tenant-scoped
            T->>DB: BEGIN e set_config app.tenant_id
            UC->>DB: INSERT payments com status CREATED,<br/>idempotency_key e payload_hash
            alt Chave já existente no tenant
                DB-->>UC: Violação de unicidade
                T->>DB: ROLLBACK
                UC->>DB: Relê o pagamento da chave em nova transação
                alt Mesmo payload
                    UC-->>C: Pagamento original no estado atual
                    C-->>B: Mesma cobrança - sem nova chamada ao provedor
                else Payload diferente
                    C-->>B: 409 Problem Details
                end
            else Primeira execução
                UC->>DB: INSERT audit_events - pagamento iniciado
                T->>DB: COMMIT
            end
        end
        Note over UC,P: Nenhuma transação de banco aberta durante a chamada externa
        UC->>G: Criar cobrança com referência interna = payment id
        G->>P: Criar pedido ou cobrança
        alt Provedor respondeu com cobrança criada
            P-->>G: Referência do provedor e dados de pagamento
            G-->>UC: Resultado
            rect rgb(235, 245, 255)
                Note over UC,DB: TX2 - registrar o resultado
                UC->>T: Transação tenant-scoped
                T->>DB: BEGIN e set_config app.tenant_id
                UC->>DB: UPDATE payments com provider_reference,<br/>expires_at e status AWAITING_PAYMENT ou PROCESSING
                T->>DB: COMMIT
            end
            C-->>B: 201 com QR Code e Pix Copia e Cola,<br/>ou resultado inicial do cartão
        else Provedor recusou
            P-->>G: Recusa
            UC->>DB: TX2 - status DECLINED e auditoria
            C-->>B: 201 com pagamento DECLINED - outro método pode ser escolhido
        else Timeout ou falha de comunicação - resultado desconhecido
            G-->>UC: Resultado desconhecido
            UC->>DB: TX2 - status PROCESSING
            C-->>B: 202 com pagamento em PROCESSING
            Note over UC,P: Reconciliação por consulta autenticada<br/>antes de qualquer nova tentativa
        end
    end
    loop Atualização controlada do status
        B->>C: GET /app/api/v1/organizations/{tenantId}/payments/{paymentId}
        C-->>B: Estado atual persistido
    end
```

## Regras e invariantes representadas

- **Somente `OWNER`** inicia a contratação do PRO.
- **Preço fora do alcance do browser.** Valor, moeda (`BRL`) e período vêm do catálogo do
  backend; a requisição informa apenas plano e método.
- **Intenção antes da chamada externa.** O pagamento existe no banco (`CREATED`) antes de o
  provedor ser acionado; uma falha posterior nunca deixa uma cobrança no provedor sem
  registro interno.
- **Sem transação aberta durante HTTP externo.** TX1 e TX2 são transações curtas e separadas.
- **Idempotência persistida.** Clique duplo, reenvio e retry com a mesma `Idempotency-Key`
  devolvem a mesma cobrança sem nova chamada ao provedor; payload diferente resulta em `409`.
- **Resultado desconhecido não é falha.** Timeout leva a `PROCESSING`; uma nova cobrança só
  pode ser tentada depois da reconciliação pela referência interna.
- **Criar cobrança não ativa plano.** Nenhum ramo deste diagrama toca em `subscriptions`. A
  ativação ocorre apenas no fluxo de [confirmação financeira](payment-confirmation.md).
- **Dados de cartão:** protegidos no browser pelo mecanismo oficial do provedor; número
  completo e CVV não são persistidos nem registrados em log ou auditoria.
- **Dados do pagador minimizados** (decisão `GOV-19`, 2026-12-20): além de plano e método, a
  requisição leva somente os campos que o contrato do provedor exige para o meio escolhido
  (documento do pagador em todos os meios; nome do portador nos cartões). Os dados exigidos só
  pela autenticação 3DS do débito são entregues ao SDK no browser. Nenhum deles é persistido
  nem registrado: `payments` guarda apenas o necessário à conciliação
  ([ADR-007](../../adr/ADR-007-payment-integration-strategy.md), seção 10).
- **Política de conteúdo do checkout** (decisão `GOV-20`, 2026-12-20): só a rota de checkout
  recebe uma política dedicada e mínima, com as origens do provedor listadas por diretiva, sem
  fonte curinga, `unsafe-inline` ou `unsafe-eval`. Ainda não implementada: a lista de origens é
  validada em sandbox ([ADR-010](../../adr/ADR-010-framework-free-frontend.md); ADR-007,
  seção 11).
- **Retomada após recarregar a página:** o estado vem sempre do `GET` do pagamento; o QR Code
  e o Pix Copia e Cola de uma cobrança ainda válida podem ser reexibidos.

## Caminhos de falha

| Situação | Resultado |
|---|---|
| Clique duplo / retry HTTP | Mesma cobrança; nenhuma duplicidade |
| Mesma chave com outro plano ou método | `409` |
| Aplicação cai entre TX1 e a chamada ao provedor | Pagamento fica `CREATED`; rotina de reconciliação consulta o provedor pela referência interna e conclui ou cancela |
| Aplicação cai depois da resposta do provedor e antes de TX2 | Mesmo tratamento: a consulta pela referência interna recupera a cobrança criada |
| Timeout do provedor | `PROCESSING` + reconciliação |
| Cartão recusado | `DECLINED`; plano vigente preservado; o `OWNER` pode escolher outro método com nova chave |
| Pix não pago no prazo | `EXPIRED` (ver confirmação financeira) |
| Já existe pagamento confirmado e PRO vigente | Nova contratação rejeitada pela regra de negócio, antes de acionar o provedor |
| PRO vencido (período encerrado) | Contratação permitida: é uma nova cobrança, e o novo período começa na confirmação do pagamento ([ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md)) |
| Organização `SUSPENDED` | `403` com `code` específico na resolução do contexto, antes do use case; nenhuma cobrança é criada (`GOV-15`) |

## Limitações e pontos a confirmar

- **Contrato do provedor não validado.** Endpoints, cabeçalhos, formato de proteção do cartão,
  fluxo de autenticação 3DS do débito, estados oficiais, suporte a chave de idempotência no
  lado do provedor e limitações do sandbox precisam ser confirmados na documentação oficial do
  PagBank antes da implementação. Este diagrama usa termos genéricos de propósito.
- **Débito com 3DS:** o desafio de autenticação ocorre no browser entre o SDK e o emissor; a
  posição exata desse passo (antes ou depois da criação da cobrança) depende do contrato
  oficial e não está desenhada.
- **Código de resposta** da criação (`201` versus `202`) por método.
- **Coexistência de cobranças em aberto** (por exemplo Pix pendente e nova tentativa por
  cartão): regra de negócio ainda a definir.
- **Escopo de segurança de dados de cartão:** a implementação não implica certificação PCI
  DSS; o escopo e as limitações devem ser documentados.

## ADRs relacionados

- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
- [ADR-010 — Frontend sem framework](../../adr/ADR-010-framework-free-frontend.md)
- [ADR-012 — Expiração de assinatura e reversões](../../adr/ADR-012-subscription-expiration-and-reversals.md)
