# Sequência — Checkout do plano PRO

> **Summary (EN):** Only an OWNER can start a PRO purchase. The payment intent is persisted
> with its `Idempotency-Key` before the provider is called; the provider call happens outside
> any database transaction; the result is persisted in a second transaction. An unknown outcome
> leaves the payment in `PROCESSING` and must be resolved before any other charge. The provider has no
> query by our own reference, and the payer's data is never stored, so nothing can repeat the call after
> the original request ends; and even that request does not, until the sandbox proves that it is safe.
> Creating a charge never activates the plan.

Status: desenho conciliado em 2026-12-29 com o contrato do provedor
([ADR-007](../../adr/ADR-007-payment-integration-strategy.md)) e com as decisões financeiras `GOV-38` e
`GOV-39`. **Implementado no `PAY-03` com o provedor simulado** ([pagamentos](../PAYMENTS.md), seção 2) **e com o adapter do
PagBank para o Pix (`PAY-07`) e os cartões de crédito (`PAY-08`) e de débito (`PAY-09`)** (seções 2.7 a 2.9), que ainda não
fez nenhuma chamada ao PagBank. A página que o conduz também existe (`WEB-09`; [interface](../WEB_FRONTEND.md), seção 3.11),
sem o débito, que vem desligado. A repetição da chamada com a mesma chave só entra se o sandbox provar que ela é segura.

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

    B->>C: GET /app/api/v1/organizations/{tenantId}/payment-options
    C-->>B: Meios disponíveis agora e, no cartão,<br/>a chave pública que o cifra
    O->>B: Escolhe PRO e um dos métodos oferecidos
    opt Cartão
        B->>S: Dados do cartão
        S-->>B: Dados protegidos pelo mecanismo oficial
        Note over B,S: Número completo e CVV não são enviados<br/>em claro ao Nexus
    end
    B->>C: POST /app/api/v1/organizations/{tenantId}/payments<br/>Idempotency-Key, plano, método, documento do pagador<br/>e, no cartão, o cartão cifrado com o nome do portador
    C->>UC: execute com TenantContext
    UC->>UC: Autoriza: somente OWNER
    alt Não é OWNER
        UC-->>C: Negado
        C-->>B: 403 Problem Details
    else OWNER
        rect rgb(235, 245, 255)
            Note over UC,DB: TX1 - registrar a intenção
            UC->>T: Transação tenant-scoped
            T->>DB: BEGIN e set_config app.tenant_id
            UC->>DB: Lock do plano da organização (usage).<br/>Preço, moeda e período do catálogo do backend
            UC->>DB: Procura o pagamento da chave e, depois, a cobrança em aberto
            alt Chave já usada na organização
                DB-->>UC: O pagamento da chave
                alt Mesmo payload
                    UC-->>C: Pagamento original no estado atual
                    C-->>B: Mesma cobrança - sem nova chamada ao provedor
                else Payload diferente
                    C-->>B: 409 Problem Details
                end
            else Cobrança em aberto do mesmo meio
                DB-->>UC: A cobrança em aberto
                C-->>B: A mesma cobrança
            else Cobrança em aberto de outro meio
                DB-->>UC: A cobrança em aberto
                T->>DB: COMMIT - nada mudou
                UC->>G: Consultar a cobrança original, sem transação aberta
                G-->>UC: Paga, encerrada, pendente ou desconhecida
                Note over UC,DB: O caso de uso de confirmação grava o que o provedor mostrou.<br/>TX1 roda de novo, uma única vez, e decide pelo que ficou gravado
                alt Foi paga
                    C-->>B: 409 - PRO já em vigor, ativado pela cobrança original
                else Ainda pode ser paga, ou ninguém sabe
                    C-->>B: 409 payment.in_progress - nada é cobrado
                else Encerrada sem dinheiro
                    Note over UC,DB: Segue como se nada estivesse em aberto
                end
            else Nada em aberto
                UC->>DB: INSERT payments com status CREATED, idempotency_key<br/>e payload_hash. Espera quem estiver confirmando outra cobrança
                UC->>DB: Há PRO vigente? Lido DEPOIS do INSERT
                UC->>DB: Relê sob lock o papel de quem pede
                UC->>DB: O provedor anunciou cobrança ainda sem resposta?
                opt PRO vigente, papel perdido no caminho ou cobrança anunciada
                    T->>DB: ROLLBACK
                    C-->>B: Recusado - nada é gravado nem cobrado
                end
                Note over UC,DB: Um PRO anterior que acabou e ainda não está na auditoria<br/>é registrado aqui, antes de reler o papel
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
                UC->>DB: UPDATE payments com provider_reference, status<br/>AWAITING_PAYMENT ou PROCESSING e o expires_at devolvido pelo provedor.<br/>Se a notificação já concluiu o pagamento, só a referência pode ser novidade
                T->>DB: COMMIT
            end
            C-->>B: 201 com o Pix Copia e Cola, de que a página desenha o QR Code,<br/>ou 202 com o cartão em PROCESSING
        else Provedor recusou
            P-->>G: Recusa
            UC->>DB: TX2 - status DECLINED e auditoria
            C-->>B: 201 com pagamento DECLINED - outro método pode ser escolhido
        else É certo que a cobrança não foi criada
            G-->>UC: Não criada
            UC->>DB: TX2 - status CANCELED e auditoria
            C-->>B: 201 com pagamento CANCELED - pode tentar de novo
        else Timeout ou falha de comunicação - resultado desconhecido
            G-->>UC: Resultado desconhecido
            UC->>DB: TX2 - status PROCESSING
            C-->>B: 202 com pagamento em PROCESSING
            Note over UC,P: A chamada não é repetida: sem prova da idempotência,<br/>repetir poderia cobrar de novo. Só a notificação ou uma<br/>pessoa trazem os identificadores: não há consulta pela<br/>referência interna. Nunca cria outra cobrança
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
  recuperação segue o ADR-007, seção 3 (esperar a notificação; sem identificador, alerta e runbook).
  Repetir a chamada com a mesma chave de idempotência depende de prova no sandbox, e só caberia
  enquanto a requisição original está em andamento, porque os dados do pagador não são guardados.
- **Criar cobrança não ativa plano.** Nenhum ramo deste diagrama toca em `subscriptions`. A
  ativação ocorre apenas no fluxo de [confirmação financeira](payment-confirmation.md).
- **Só se oferece o que funciona.** A página lê os meios antes de mostrá-los; sem a chave que cifra
  cartões, o cartão não aparece, e o Pix continua.
- **Cartão aprovado na criação não ativa nada.** O pagamento fica `PROCESSING` até a consulta autenticada
  conferir valor e situação, e a página acompanha pelo `GET`.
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
  fonte curinga, `unsafe-inline` ou `unsafe-eval`. Implementada no `WEB-09` com um só acréscimo, o
  arquivo da biblioteca que cifra o cartão; o sandbox ainda precisa confirmar que ele basta. Com o débito ligado, a
  política dessa rota só relata o que recusaria, até o sandbox mostrar o que o desafio abre ([ADR-010](../../adr/ADR-010-framework-free-frontend.md); ADR-007,
  seção 11).
- **Retomada após recarregar a página:** o estado vem sempre do `GET` do pagamento; o QR Code
  e o Pix Copia e Cola de uma cobrança ainda válida podem ser reexibidos.

## Caminhos de falha

| Situação | Resultado |
|---|---|
| Clique duplo / retry HTTP | Mesma cobrança; nenhuma duplicidade |
| Mesma chave com outro plano ou método | `409` |
| Aplicação cai entre TX1 e a chamada ao provedor, ou depois da resposta e antes de TX2 | Pagamento fica `CREATED`, e daqui não dá para saber qual dos dois aconteceu. A reconciliação não repete a chamada: os dados do pagador não foram guardados. Um cartão continua `CREATED`, bloqueando outra cobrança, até a notificação ou uma pessoa resolver. Um Pix expira depois da validade, passando por `PROCESSING` |
| Timeout do provedor | `PROCESSING`, sem repetir a chamada |
| A criação é respondida com uma cobrança diferente da que uma notificação já trouxe | O pagamento fica com a primeira; a segunda é anotada e perguntada pela reconciliação |
| Provedor fora do ar antes de receber o pedido | É certo que a cobrança não existe: `CANCELED`, e a organização pode tentar de novo na hora |
| O banco não confirma se a TX1 foi gravada | `500 platform.outcome_unknown`. Nenhuma cobrança é pedida ao provedor, nem na repetição: com a mesma chave, ela encontra o pagamento `CREATED`, se ele existir. Um Pix se encerra sozinho depois da validade; um cartão espera um operador |
| O provedor respondeu e o banco não aceitou a resposta | `503 payment.result_not_stored`. O pagamento continua `CREATED` e bloqueia outra cobrança. A resposta diz que a cobrança pode existir, em vez de "nada foi alterado", e a referência dela já está no log |
| O provedor anunciou uma segunda cobrança do pagamento e ainda não respondeu por ela | `409 payment.in_progress`, por qualquer meio e mesmo sem cobrança em aberto: ela pode ter sido paga. A reconciliação pergunta em segundos; sem resposta, libera em 24 horas |
| O provedor foi consultado sobre a cobrança em aberto e, em seguida, o banco não respondeu | `503 payment.purchase_not_decided`. Nada foi cobrado, mas a consulta pode ter ativado o PRO ou encerrado aquela cobrança, e a compra nova pode ter ficado `CREATED`, como na linha da TX1. Repetir com a mesma chave é seguro |
| Quem pede perde o papel de Proprietário no meio da requisição | Recusado antes de o provedor ser chamado; nada fica gravado |
| O identificador do provedor nunca chega, em um Pix | O QR Code não foi entregue a ninguém. Vencida a validade com margem, `EXPIRED`, e a organização pode tentar de novo |
| O identificador do provedor nunca chega, em um cartão | A cobrança pode ter sido paga. Continua `PROCESSING`, novas cobranças da organização seguem bloqueadas, alerta operacional e runbook. O bloqueio é aceito porque a alternativa é cobrar duas vezes |
| Compra por cartão sem o cartão cifrado, ou com algo que não tem a forma de um | `400`, sem repetir o que chegou; nada gravado nem cobrado |
| Cartão recusado | `DECLINED`, sem dizer o motivo do banco, que fica no log; plano vigente preservado; o `OWNER` pode escolher outro método com nova chave |
| Pix não pago no prazo | `EXPIRED` (ver confirmação financeira) |
| Já existe pagamento confirmado e PRO vigente | Nova contratação rejeitada pela regra de negócio, antes de acionar o provedor |
| PRO vencido (período encerrado) | Contratação permitida: é uma nova cobrança, e o novo período começa na confirmação do pagamento ([ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md)) |
| Organização `SUSPENDED` | `403` com `code` específico na resolução do contexto, antes do use case; nenhuma cobrança é criada (`GOV-15`) |

## Limitações e pontos a confirmar

- **Contrato validado na documentação, não em sandbox.** Endpoints, proteção do cartão, 3DS e estados
  oficiais estão no ADR-007, com a fonte de cada um. O comportamento da chave de idempotência em
  `POST /orders`, de que a recuperação acima depende, ainda precisa ser provado em sandbox (`EXT-03`).
- **Débito com 3DS:** o desafio acontece no browser, entre o SDK e o emissor, **antes** da criação da
  cobrança; o pedido leva o identificador da autenticação. Está em
  [pagamentos](../PAYMENTS.md), seção 2.9, com a página que o conduz, e vem desligado até a decisão da
  política de conteúdo (`GOV-22`).
- **Código de resposta** da criação (fixado no `PAY-03`): não depende do método, e sim de o resultado ser
  conhecido. `202` com o pagamento em `CREATED` ou `PROCESSING`, `201` em qualquer outra situação.
- **Cobrança em aberto:** uma por organização. Pedir de novo com o mesmo meio devolve a existente. Pedir
  por outro meio consulta o provedor sobre ela, e só cria outra se ele a mostrar encerrada sem dinheiro
  (`R-20`; tabela completa no ADR-007, seção 5). O provedor não documenta como invalidar um Pix não pago,
  então quem muda de ideia espera ele vencer.
- **Escopo de segurança de dados de cartão:** a implementação não implica certificação PCI
  DSS; o escopo e as limitações devem ser documentados.

## ADRs relacionados

- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
- [ADR-010 — Frontend sem framework](../../adr/ADR-010-framework-free-frontend.md)
- [ADR-012 — Expiração de assinatura e reversões](../../adr/ADR-012-subscription-expiration-and-reversals.md)
