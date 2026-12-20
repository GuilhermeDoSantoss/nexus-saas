# Máquinas de estado

> **Summary (EN):** Proposed state machines for Task, Payment, Organization, Invitation and
> Membership. Every transition not drawn here is invalid and must be rejected by the domain.
> All machines are proposals pending approval; payment states are internal and their mapping to
> the provider's official statuses is still to be validated.

Status: Proposta inicial — sem código implementado. **Todas as máquinas abaixo são propostas
pendentes de aprovação.**

Regra comum: transição não desenhada é inválida. O domínio rejeita a transição com erro de
domínio, a API responde com Problem Details e nenhum estado é alterado. Toda transição relevante
gera um evento de auditoria.

## 1. Task

```mermaid
stateDiagram-v2
    [*] --> TODO : criada
    TODO --> IN_PROGRESS : iniciar
    IN_PROGRESS --> BLOCKED : bloquear
    IN_PROGRESS --> DONE : concluir
    IN_PROGRESS --> TODO : devolver
    BLOCKED --> IN_PROGRESS : desbloquear
    DONE --> IN_PROGRESS : reabrir
    TODO --> CANCELED : cancelar
    IN_PROGRESS --> CANCELED : cancelar
    BLOCKED --> CANCELED : cancelar
    CANCELED --> [*]
```

| Estado | Significado | Terminal |
|---|---|---|
| `TODO` | Criada, ainda não iniciada | Não |
| `IN_PROGRESS` | Em execução | Não |
| `BLOCKED` | Impedida por dependência externa | Não |
| `DONE` | Concluída; pode ser reaberta | Não |
| `CANCELED` | Descartada | Sim |

Regras adicionais:

- `DONE` não vai direto para `CANCELED`: é preciso reabrir primeiro, para que o histórico
  registre a intenção.
- Tarefa de projeto `ARCHIVED` não aceita transição nem alteração.
- A transição usa a versão da tarefa (`If-Match`); versão divergente resulta em `412`.
- Quem pode executar cada transição é definido pela matriz RBAC (ADR-005), não por este
  diagrama.

## 2. Payment

```mermaid
stateDiagram-v2
    [*] --> CREATED : intenção persistida
    CREATED --> AWAITING_PAYMENT : provedor aceitou e aguarda o pagador
    CREATED --> PROCESSING : resultado desconhecido ou em análise
    CREATED --> DECLINED : provedor recusou
    CREATED --> CANCELED : cobrança comprovadamente não criada
    AWAITING_PAYMENT --> PROCESSING : pagador agiu, aguardando resultado
    AWAITING_PAYMENT --> CONFIRMED : confirmação verificada no provedor
    AWAITING_PAYMENT --> DECLINED : recusa verificada
    AWAITING_PAYMENT --> EXPIRED : prazo vencido
    AWAITING_PAYMENT --> CANCELED : cancelada pelo OWNER
    PROCESSING --> AWAITING_PAYMENT : reconciliação indica cobrança ainda aguardando
    PROCESSING --> CONFIRMED : confirmação verificada no provedor
    PROCESSING --> DECLINED : recusa verificada
    PROCESSING --> EXPIRED : prazo vencido sem pagamento
    PROCESSING --> CANCELED : cancelamento verificado
    CONFIRMED --> [*]
    DECLINED --> [*]
    EXPIRED --> [*]
    CANCELED --> [*]
```

| Estado | Significado | Terminal |
|---|---|---|
| `CREATED` | Intenção de cobrança persistida com sua `Idempotency-Key`; o provedor ainda não respondeu | Não |
| `AWAITING_PAYMENT` | Cobrança existe no provedor e depende do pagador (pagar o Pix, concluir a autenticação do cartão) | Não |
| `PROCESSING` | Resultado ainda não conhecido: análise do provedor, timeout ou resposta perdida. Exige reconciliação por consulta autenticada | Não |
| `CONFIRMED` | Pagamento confirmado por evidência obtida diretamente do provedor | Sim |
| `DECLINED` | Recusado pelo provedor ou pelo emissor | Sim |
| `EXPIRED` | Prazo de pagamento encerrado sem confirmação | Sim |
| `CANCELED` | Cancelado antes da confirmação | Sim |

Regras adicionais:

- **Só existe um caminho para `CONFIRMED`:** consulta autenticada ao provedor que confirme
  referência, identificador, valor, moeda e status. Retorno do browser, existência de QR Code
  ou notificação isolada não confirmam nada.
- **Não há transição `CREATED → CONFIRMED`:** mesmo uma aprovação síncrona de cartão passa por
  `PROCESSING` e pela verificação.
- **Estados terminais absorvem repetições:** notificação duplicada ou fora de ordem que chegue
  a um pagamento em estado terminal é um no-op idempotente, registrado mas sem efeito.
- **`PROCESSING` bloqueia nova tentativa** que possa gerar outra cobrança até a reconciliação
  concluir.
- **Ativação do PRO** ocorre na mesma transação da transição para `CONFIRMED`.

Limitações:

- Os nomes acima são **estados internos do Nexus**. A correspondência com os estados oficiais
  do PagBank não foi validada (documentação oficial inacessível nesta sessão) e deve ser
  definida no ADR-007 antes da implementação. Nenhum estado do provedor é afirmado aqui.
- Estorno e chargeback acontecem **depois** de `CONFIRMED` e não estão modelados nesta
  proposta. O tratamento precisa ser definido antes de considerar o sistema financeiramente
  pronto para produção.

## 3. Organization

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : provisionada
    ACTIVE --> SUSPENDED : suspender
    SUSPENDED --> ACTIVE : reativar
```

| Estado | Efeito |
|---|---|
| `ACTIVE` | Operação normal |
| `SUSPENDED` | Dados preservados; requisições de negócio no contexto da organização são negadas na resolução do contexto de tenant |

Não há estado de exclusão nesta proposta: organização não é removida no escopo atual. Quem pode
suspender e reativar (operação da plataforma) ainda não tem ator definido — ver pontos a
confirmar.

## 4. Invitation

```mermaid
stateDiagram-v2
    [*] --> PENDING : criado
    PENDING --> ACCEPTED : aceito pelo destinatário pretendido
    PENDING --> REVOKED : revogado por OWNER ou ADMIN
    PENDING --> EXPIRED : prazo vencido
    ACCEPTED --> [*]
    REVOKED --> [*]
    EXPIRED --> [*]
```

Regras adicionais:

- Os três estados finais são terminais; um novo acesso exige novo convite.
- O aceite é de uso único: a transição `PENDING → ACCEPTED` ocorre sob lock de linha; em
  aceites concorrentes exatamente um vence.
- A expiração é avaliada no momento do aceite (`expires_at` contra o relógio do banco), mesmo
  que nenhuma rotina tenha marcado a linha como `EXPIRED` ainda.

## 5. Membership

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : provisionamento ou aceite de convite
    ACTIVE --> ACTIVE : alteração de papel
    ACTIVE --> REVOKED : revogar
    REVOKED --> [*]
```

Regras adicionais:

- **Último `OWNER`:** revogar ou rebaixar a membership que deixaria a organização sem `OWNER`
  ativo é rejeitado. A verificação e a alteração ocorrem na mesma transação, sob lock.
- **Sem escalada:** ninguém concede papel superior ao próprio; `ADMIN` não altera `OWNER`.
- **Efeito imediato:** a autorização consulta a membership ativa a cada operação relevante;
  uma membership `REVOKED` perde acesso na requisição seguinte.
- `REVOKED` encerra o acesso. Como a chave da membership é `(tenant_id, identity_id)` (definida
  pelo blueprint; ver [modelo relacional](relational-model.md)), reconvidar a mesma identidade
  reativa a mesma linha: a transição `REVOKED → ACTIVE` por aceite de **novo** convite faz parte
  do desenho, é auditada e nunca ocorre sem convite válido.

## Pontos a confirmar com o responsável pelo projeto

1. Conjunto de estados e transições de `Task` (inclusive a existência de `BLOCKED` e a
   reabertura de `DONE`).
2. Se `CANCELED` de `Task` deve permanecer terminal.
3. Transições diretas de `Payment` (em especial `PROCESSING → AWAITING_PAYMENT` e
   `CREATED → CANCELED`).
4. Ator e contrato da suspensão de organização.
5. Estados armazenados da assinatura: o blueprint define `ACTIVE`/`SUSPENDED`; o significado de
   `SUSPENDED` e a relação com o vencimento do período estão em aberto (`GOV-15`,
   [ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md)).

## ADRs relacionados

- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
