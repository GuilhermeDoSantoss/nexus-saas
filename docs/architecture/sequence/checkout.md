# Sequência — Checkout do plano PRO

> **Summary (EN):** Only an OWNER can start a PRO purchase. The payment intent is persisted
> with its `Idempotency-Key` before the provider is called; the provider call happens outside
> any database transaction; the result is persisted in a second transaction. An unknown outcome
> leaves the payment in `PROCESSING` and must be resolved before any other charge. The provider has no
> query by our own reference, and the payer's data is never stored, so the call can only be repeated
> (same idempotency key) while the original request is still running. Creating a charge never
> activates the plan.

Status: desenho conciliado em 2026-12-29 com o contrato do provedor
([ADR-007](../../adr/ADR-007-payment-integration-strategy.md)) e com as decisões financeiras `GOV-38` e
`GOV-39`. A gravação do pagamento existe desde o `PAY-02` ([pagamentos](../PAYMENTS.md)); o caso de uso, a
rota e a chamada ao provedor, ainda não (`PAY-03`).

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
            UC->>DB: INSERT payments com status CREATED, idempotency_key<br/>e payload_hash, ON CONFLICT DO NOTHING.<br/>Espera quem estiver criando ou encerrando outra cobrança
            alt Chave já usada na organização
                DB-->>UC: Nenhuma linha gravada
                UC->>DB: Relê o pagamento da chave na mesma transação
                alt Mesmo payload
                    UC-->>C: Pagamento original no estado atual
                    C-->>B: Mesma cobrança - sem nova chamada ao provedor
                else Payload diferente
                    C-->>B: 409 Problem Details
                end
            else PRO vigente, lido DEPOIS do INSERT
                T->>DB: ROLLBACK
                C-->>B: Recusado - nada é cobrado
            else Outra cobrança em aberto na organização
                DB-->>UC: Nenhuma linha gravada
                UC->>DB: Relê a cobrança em aberto
                Note over UC: Segue a tabela do ADR-007, seção 5
            else Primeira execução
                UC->>DB: INSERT audit_events - pagamento iniciado
                T->>DB: COMMIT
            end
        end
        Note over UC,P: Nenhuma transação de banco aberta durante a chamada externa
        UC->>G: Criar cobrança com referência interna = payment id<br/>e a chave de idempotência derivada dele
        G->>P: Criar pedido com a cobrança
        alt Provedor respondeu com cobrança criada
            P-->>G: Referência do provedor e dados de pagamento
            G-->>UC: Resultado
            rect rgb(235, 245, 255)
                Note over UC,DB: TX2 - registrar o resultado
                UC->>T: Transação tenant-scoped
                T->>DB: BEGIN e set_config app.tenant_id
                UC->>DB: UPDATE payments com provider_reference, status<br/>AWAITING_PAYMENT ou PROCESSING e o expires_at devolvido pelo provedor.<br/>Se a notificação já concluiu o pagamento, nada muda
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
            Note over UC,P: Antes de desistir, a própria requisição repete a chamada<br/>com a mesma chave, em número limitado. Depois disso só a<br/>notificação traz os identificadores: não há consulta pela<br/>referência interna. Nunca cria outra cobrança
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
- **Resultado desconhecido não é falha.** Timeout leva a `PROCESSING`, e nenhuma outra cobrança é
  aceita até o resultado ser conhecido. O provedor **não oferece consulta pela referência interna**: a
  recuperação segue a ordem do ADR-007, seção 3 (repetir a chamada com a mesma chave de idempotência,
  só enquanto a requisição original está em andamento, porque os dados do pagador não são guardados;
  esperar a notificação; sem identificador, alerta e runbook).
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
| Aplicação cai entre TX1 e a chamada ao provedor, ou depois da resposta e antes de TX2 | Pagamento fica `CREATED`, e daqui não dá para saber qual dos dois aconteceu. A reconciliação o leva a `PROCESSING` e espera a notificação. Ela não repete a chamada: os dados do pagador não foram guardados |
| Timeout do provedor | A própria requisição repete a chamada com a mesma chave, em número limitado; sem resposta, `PROCESSING` |
| O identificador do provedor nunca chega, em um Pix | O QR Code não foi entregue a ninguém. Vencida a validade com margem, `EXPIRED`, e a organização pode tentar de novo |
| O identificador do provedor nunca chega, em um cartão | A cobrança pode ter sido paga. Continua `PROCESSING`, novas cobranças da organização seguem bloqueadas, alerta operacional e runbook. O bloqueio é aceito porque a alternativa é cobrar duas vezes |
| Cartão recusado | `DECLINED`; plano vigente preservado; o `OWNER` pode escolher outro método com nova chave |
| Pix não pago no prazo | `EXPIRED` (ver confirmação financeira) |
| Já existe pagamento confirmado e PRO vigente | Nova contratação rejeitada pela regra de negócio, antes de acionar o provedor |
| PRO vencido (período encerrado) | Contratação permitida: é uma nova cobrança, e o novo período começa na confirmação do pagamento ([ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md)) |
| Organização `SUSPENDED` | `403` com `code` específico na resolução do contexto, antes do use case; nenhuma cobrança é criada (`GOV-15`) |

## Limitações e pontos a confirmar

- **Contrato validado na documentação, não em sandbox.** Endpoints, proteção do cartão, 3DS e estados
  oficiais estão no ADR-007, com a fonte de cada um. O comportamento da chave de idempotência em
  `POST /orders`, de que a recuperação acima depende, ainda precisa ser provado em sandbox (`EXT-03`).
- **Débito com 3DS:** o desafio acontece no browser, entre o SDK e o emissor, **antes** da criação da
  cobrança; o pedido leva o identificador da autenticação (ADR-007, seção 9). O passo não está
  desenhado aqui porque depende também da política de conteúdo (`GOV-22`).
- **Código de resposta** da criação (`201` versus `202`) por método: a fixar no `PAY-03`.
- **Cobrança em aberto:** uma por organização. Pedir de novo com o mesmo meio devolve a existente;
  trocar de meio com a cobrança em `AWAITING_PAYMENT` cancela a anterior aqui e cria outra; em
  `PROCESSING` o pedido é recusado (tabela completa no ADR-007, seção 5). O provedor não documenta como
  cancelar um Pix não pago: se o antigo for pago, vira divergência financeira (`GOV-39`).
- **Escopo de segurança de dados de cartão:** a implementação não implica certificação PCI
  DSS; o escopo e as limitações devem ser documentados.

## ADRs relacionados

- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
- [ADR-010 — Frontend sem framework](../../adr/ADR-010-framework-free-frontend.md)
- [ADR-012 — Expiração de assinatura e reversões](../../adr/ADR-012-subscription-expiration-and-reversals.md)
