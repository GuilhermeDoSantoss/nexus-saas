# Regras de domínio — Nexus SaaS

> **Summary (EN):** Proposed domain rules: the task state machine, the internal payment state
> machine, and the plan, subscription and quota rules (including PRO expiry and the documented but
> not implemented behaviour for refunds and chargebacks). The mapping between internal payment
> states and PagBank's official statuses has not been verified yet. **All rules here are proposals
> pending approval.**

Status: **propostas pendentes de aprovação.** Nada aqui está implementado.

Relacionados: [PRD](PRD.md) · [Matriz de acesso](ACCESS_CONTROL_MATRIX.md) ·
[Casos de uso](USE_CASES.md) · [ADR-006](../adr/ADR-006-transactions-and-quota-enforcement.md) ·
[ADR-007](../adr/ADR-007-payment-integration-strategy.md) ·
[ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md)

## 1. Projetos

| Estado | Significado | Conta na quota |
|---|---|---|
| `ACTIVE` | Projeto em uso | Sim |
| `ARCHIVED` | Projeto encerrado, preservado para consulta | Não |

Regras:

1. Projeto nasce `ACTIVE`, consumindo uma vaga da quota na mesma transação da criação.
2. `DELETE` no contrato significa **arquivar**; não há exclusão física.
3. Arquivar libera a vaga na mesma transação.
4. Projeto arquivado é somente leitura: recusa atualização, atribuição de membros e criação ou
   alteração de tarefas (`409`).
5. Desarquivar **não faz parte do escopo proposto**. Se for incluído, deve passar pela mesma
   verificação atômica de quota da criação.
6. Atualizações usam versão do projeto (`ETag` / `If-Match`); versão divergente resulta em `412`.

## 2. Máquina de estados de tarefas

Estados: `TODO`, `IN_PROGRESS`, `BLOCKED`, `DONE`, `CANCELED`.

```mermaid
stateDiagram-v2
    [*] --> TODO
    TODO --> IN_PROGRESS
    IN_PROGRESS --> BLOCKED
    IN_PROGRESS --> DONE
    IN_PROGRESS --> TODO
    BLOCKED --> IN_PROGRESS
    DONE --> IN_PROGRESS: reabrir
    TODO --> CANCELED
    IN_PROGRESS --> CANCELED
    BLOCKED --> CANCELED
    CANCELED --> [*]
```

| De \ Para | TODO | IN_PROGRESS | BLOCKED | DONE | CANCELED |
|---|:-:|:-:|:-:|:-:|:-:|
| **TODO** | — | ✅ | ❌ | ❌ | ✅ |
| **IN_PROGRESS** | ✅ | — | ✅ | ✅ | ✅ |
| **BLOCKED** | ❌ | ✅ | — | ❌ | ✅ |
| **DONE** | ❌ | ✅ (reabrir) | ❌ | — | ❌ |
| **CANCELED** | ❌ | ❌ | ❌ | ❌ | — (terminal) |

Regras:

1. Tarefa nasce em `TODO`.
2. Transição não listada é recusada pelo domínio, independentemente do papel.
3. `CANCELED` é terminal. `DONE` só pode voltar a `IN_PROGRESS`.
4. Transição para o mesmo estado não é uma transição: é tratada como atualização sem mudança de
   estado.
5. Quem pode transicionar segue a [matriz](ACCESS_CONTROL_MATRIX.md): OWNER, ADMIN, MANAGER
   atribuído ao projeto e MEMBER responsável pela tarefa.
6. Tarefas de projeto arquivado ficam somente leitura, qualquer que seja o estado.
7. Tarefa sempre pertence ao projeto e ao tenant indicados na rota; o responsável precisa ser
   membro do projeto com membership ativa na organização.
8. Transições relevantes (conclusão, cancelamento, reabertura, troca de responsável) são auditadas.
9. Atualizações usam `ETag` / `If-Match`.

Contagens do dashboard (proposta): "concluídas" = `DONE`; "pendentes" = `TODO` + `IN_PROGRESS` +
`BLOCKED`; `CANCELED` não entra em nenhuma das duas.

## 3. Planos, assinaturas e quota

### 3.1 Catálogo

| Plano | Limite de projetos ativos | Preço | Período | Como é obtido |
|---|---|---|---|---|
| FREE | 5 | Sem cobrança | Indeterminado | Atribuído no provisionamento |
| PRO | 50 | **R$ 49,90 (4990 centavos, BRL) — valor fictício, proposta pendente de aprovação** | 30 dias, pagamento único, sem renovação automática | Pagamento confirmado |

- Limites são valores de demonstração.
- Preço, moeda, limite e período pertencem ao catálogo controlado pelo backend. Nenhum desses
  valores é aceito a partir do browser ou de parâmetros de requisição.
- Valores monetários são representados em centavos inteiros; nunca em ponto flutuante.

### 3.2 Estados da assinatura (proposta)

| Estado | Significado | Limite efetivo |
|---|---|---|
| `ACTIVE` (FREE) | Estado inicial e de retorno | 5 |
| `ACTIVE` (PRO), período em vigor | Período contratado em vigor (`period_end` no futuro) | 50 |
| `ACTIVE` (PRO), período vencido | Período encerrado sem nova contratação. O vencimento é derivado da data, não é um status gravado | 5 |
| `SUSPENDED` | Definido pelo Blueprint v3.1 sem gatilho explícito. **Proposta:** benefício PRO bloqueado por decisão operacional (estorno, chargeback, organização suspensa) — decisão `GOV-15` | 5 |

Os status gravados da assinatura são os do blueprint: `ACTIVE` e `SUSPENDED`. O limite efetivo é
sempre calculado a partir do PostgreSQL no momento da operação: uma assinatura PRO cujo período
terminou vale como FREE no instante seguinte ao fim, sem depender de rotina. O vencimento é
registrado na auditoria para exibição e rastreabilidade, não para a decisão de quota.

### 3.3 Regra de quota

1. A verificação e o incremento do consumo ocorrem na mesma transação da criação do projeto, com
   lock na linha de consumo do tenant adquirido antes de qualquer outro lock.
2. `consumo` = número de projetos `ACTIVE` da organização.
3. Criação permitida somente se `consumo < limite efetivo`.
4. Arquivar decrementa o consumo na mesma transação.
5. Critério de aceite de concorrência (esperado, ainda não executado): com 5 vagas restantes e 20
   criações simultâneas, exatamente 5 têm sucesso e 15 são rejeitadas por quota.
6. Redis ou qualquer cache nunca decide quota.

### 3.4 Ativação do PRO

- Ocorre somente como consequência de um pagamento `CONFIRMED` (seção 4), na mesma transação que
  confirma o pagamento.
- Período: começa na data da confirmação e dura 30 dias.
- Ativação é idempotente: o mesmo pagamento nunca gera dois períodos.
- Contratar com PRO vigente: **proposta** — não gerar nova cobrança enquanto houver período
  vigente pago; a extensão antecipada do período fica fora do escopo inicial.

### 3.5 Expiração do PRO

| Situação após expirar | Comportamento |
|---|---|
| Dados existentes | Preservados integralmente. Nenhum projeto é excluído ou arquivado automaticamente |
| Limite efetivo | Volta a 5 |
| Projetos ativos ≤ 4 | Criação continua permitida até o limite |
| Projetos ativos ≥ 5 | Criação bloqueada; leitura e edição dos projetos existentes continuam |
| Como liberar criação | Arquivar projetos até ficar abaixo do limite, ou contratar o PRO novamente |
| Auditoria | A expiração é registrada como evento do sistema |

### 3.6 Cancelamento, estorno e chargeback

**Comportamento documentado, não implementado no P0. Lacuna de prontidão para produção.**

| Evento | Comportamento proposto |
|---|---|
| Cancelamento antes da confirmação | Cobrança vai a `CANCELED`; plano inalterado |
| Estorno após confirmação | Após verificação autenticada junto ao provedor: assinatura PRO encerrada, limite efetivo volta ao FREE (regras da seção 3.5), evento auditado |
| Chargeback | Mesmo tratamento do estorno, com registro distinto na auditoria |
| Dados do cliente | Preservados em todos os casos |

Enquanto não implementado, o tratamento é manual, descrito em runbook, e o sistema **não deve ser
considerado financeiramente pronto para produção**.

## 4. Máquina de estados de pagamentos

Estados internos: `CREATED`, `AWAITING_PAYMENT`, `PROCESSING`, `CONFIRMED`, `DECLINED`, `EXPIRED`,
`CANCELED`.

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> AWAITING_PAYMENT: cobrança aceita pelo provedor
    CREATED --> PROCESSING: resultado da criação desconhecido
    CREATED --> DECLINED: recusa imediata
    CREATED --> CANCELED
    AWAITING_PAYMENT --> PROCESSING
    AWAITING_PAYMENT --> CONFIRMED
    AWAITING_PAYMENT --> DECLINED
    AWAITING_PAYMENT --> EXPIRED
    AWAITING_PAYMENT --> CANCELED
    PROCESSING --> AWAITING_PAYMENT: reconciliado como pendente
    PROCESSING --> CONFIRMED
    PROCESSING --> DECLINED
    PROCESSING --> EXPIRED
    PROCESSING --> CANCELED
    CONFIRMED --> [*]
    DECLINED --> [*]
    EXPIRED --> [*]
    CANCELED --> [*]
```

| Estado | Significado interno | Ativa PRO |
|---|---|:-:|
| `CREATED` | Cobrança registrada internamente, antes da resposta do provedor | Não |
| `AWAITING_PAYMENT` | Aguardando ação do pagador (pagar o Pix, concluir a autenticação do cartão) | Não |
| `PROCESSING` | Provedor está processando ou o resultado é desconhecido e precisa de reconciliação | Não |
| `CONFIRMED` | Pagamento verificado junto ao provedor por consulta autenticada | **Sim** |
| `DECLINED` | Recusado pelo provedor ou emissor | Não |
| `EXPIRED` | Prazo de pagamento encerrado | Não |
| `CANCELED` | Cancelado antes da confirmação | Não |

Regras:

1. `CONFIRMED`, `DECLINED`, `EXPIRED` e `CANCELED` são terminais no escopo do P0.
2. A transição para `CONFIRMED` exige consulta autenticada ao provedor que confira referência,
   identificador, valor, moeda e status. Retorno do navegador, exibição do QR Code ou mensagem de
   sucesso da interface **não** causam essa transição.
3. Transições são idempotentes: aplicar novamente uma transição já efetivada não tem efeito.
4. Notificação fora de ordem não rebaixa estado terminal (por exemplo, uma notificação de
   "pendente" que chega depois da confirmação é ignorada).
5. Cobrança em `PROCESSING` por resultado desconhecido é reconciliada antes de permitir nova
   tentativa que possa gerar outra cobrança.
6. Somente o OWNER cria cobrança; cada cobrança guarda tenant, OWNER solicitante, plano, período,
   valor, moeda (BRL), método, identificador do provedor, chave de idempotência, status e datas.
7. Nenhuma transação de banco permanece aberta durante chamada ao provedor.

### 4.1 Correspondência com os estados do PagBank

**Não verificada.** A documentação oficial do PagBank não pôde ser acessada no ambiente em que
este documento foi produzido. Portanto:

- este documento **não lista** estados do provedor como fatos;
- a tabela de correspondência (estado do provedor → estado interno), o mecanismo oficial de
  autenticidade das notificações, o suporte a idempotência e as limitações do sandbox devem ser
  preenchidos a partir da documentação oficial antes da implementação
  ([ADR-007](../adr/ADR-007-payment-integration-strategy.md));
- se algum estado interno não tiver correspondente real, a máquina acima deve ser revista em vez
  de forçar um mapeamento.

### 4.2 Particularidades por método (comportamento esperado do produto)

| Método | Caminho feliz esperado | Pontos de atenção a confirmar com o provedor |
|---|---|---|
| Pix | `CREATED` → `AWAITING_PAYMENT` → `CONFIRMED` | Prazo de validade; como simular pagamento no sandbox |
| Débito | `CREATED` → `AWAITING_PAYMENT` (autenticação 3DS) → `PROCESSING` → `CONFIRMED` | Obrigatoriedade e fluxo do 3DS; cartões de teste; aceitação por emissor |
| Crédito | `CREATED` → `PROCESSING` → `CONFIRMED` | Captura; somente à vista no escopo inicial |

## 5. Convites

| Estado | Significado |
|---|---|
| `PENDING` | Criado, dentro da validade, ainda não usado |
| `ACCEPTED` | Usado uma vez; membership criada |
| `REVOKED` | Cancelado por quem tem permissão |
| `EXPIRED` | Validade encerrada (derivado da data; a decisão usa sempre a data no banco) |

Regras: token aleatório criptograficamente seguro, exibido uma única vez; apenas o hash é
armazenado; uso único; vinculado ao destinatário pretendido e ao tenant de origem; validade
proposta de 7 dias (**a confirmar**); `ACCEPTED`, `REVOKED` e `EXPIRED` são terminais.

## 6. Decisões pendentes

| # | Decisão | Proposta |
|---|---|---|
| D1 | Preço e período do PRO | R$ 49,90 por 30 dias, pagamento único |
| D2 | Máquina de estados de tarefas | Conforme seção 2 |
| D3 | Desarquivamento de projeto | Fora do escopo |
| D4 | Contratação com PRO vigente | Não gerar nova cobrança |
| D5 | Validade do convite | 7 dias |
| D6 | Contagem de `CANCELED` no dashboard | Fora de "concluídas" e "pendentes" |
| D7 | Mapeamento de estados do PagBank | Pendente de verificação na documentação oficial |
