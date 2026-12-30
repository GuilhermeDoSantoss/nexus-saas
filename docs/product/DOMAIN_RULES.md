# Regras de domínio — Nexus SaaS

> **Summary (EN):** Domain rules: the task state machine, the internal payment state
> machine, and the plan, subscription and quota rules (including PRO expiry and the documented but
> not implemented behaviour for refunds and chargebacks). The mapping between internal payment
> states and PagBank's official statuses was validated against the official documentation
> (ADR-007) and is not yet proven in the sandbox. **The decisions of the project owner behind these
> rules are listed below, and section 6 says what is still open. What is implemented is recorded in
> the project checklist, not here.**

Status: decisões do responsável já incorporadas: estados da assinatura e da organização (`GOV-15`,
seções 3.2, 3.5 e 3.7), minimização dos dados do pagador (`GOV-19`, seção 4, regra 8), tarefas e
estados de pagamento (`GOV-05`, seções 2 e 4), prazo da tarefa (`GOV-13`), nova contratação e
desarquivamento (`GOV-14`), suspensão da organização (`GOV-21`), validade do convite (`GOV-28`),
regras comerciais do PRO (`GOV-38`) e divergências financeiras (`GOV-39`). O que continua aberto
está na seção 6. O que está implementado, testado e aceito é registrado no
[checklist](../PROJECT_CHECKLIST.md).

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

Estados: `TODO`, `IN_PROGRESS`, `BLOCKED`, `DONE`, `CANCELED`. **Decidido em 2026-12-25
(`GOV-05`)**, com `BLOCKED → DONE` acrescentada; o progresso de uma tarefa é o próprio estado.

```mermaid
stateDiagram-v2
    [*] --> TODO
    TODO --> IN_PROGRESS
    IN_PROGRESS --> BLOCKED
    IN_PROGRESS --> DONE
    IN_PROGRESS --> TODO
    BLOCKED --> IN_PROGRESS
    BLOCKED --> DONE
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
| **BLOCKED** | ❌ | ✅ | — | ✅ | ✅ |
| **DONE** | ❌ | ✅ (reabrir) | ❌ | — | ❌ |
| **CANCELED** | ❌ | ❌ | ❌ | ❌ | — (terminal) |

Regras:

1. Tarefa nasce em `TODO`.
2. Transição não listada é recusada pelo domínio, independentemente do papel.
3. `CANCELED` é terminal. `DONE` só pode voltar a `IN_PROGRESS`.
4. Transição para o mesmo estado não é uma transição: é tratada como atualização sem mudança de
   estado.
5. Quem pode transicionar segue a [matriz](ACCESS_CONTROL_MATRIX.md): OWNER, ADMIN, MANAGER
   atribuído ao projeto e MEMBER responsável pela tarefa. O MEMBER responsável altera somente o
   estado: nunca título, descrição, prazo ou responsável.
6. Tarefas de projeto arquivado ficam somente leitura, qualquer que seja o estado.
7. Tarefa sempre pertence ao projeto e ao tenant indicados na rota; o responsável precisa ser
   membro do projeto com membership ativa na organização, num papel que pode ter tarefas: VIEWER
   nunca é responsável (`TSK-03`, decidido em 2026-12-25). Quem é rebaixado a VIEWER perde, na
   mesma transação e com auditoria, as tarefas `TODO`, `IN_PROGRESS` e `BLOCKED` de projetos ativos;
   as `DONE` e `CANCELED` guardam o histórico; reabrir uma tarefa (`DONE → IN_PROGRESS`) revalida o
   responsável; uma promoção posterior não restaura atribuições; tarefas de projetos arquivados não
   mudam.
8. Transições relevantes (conclusão, cancelamento, reabertura, troca de responsável) são auditadas.
9. Atualizações usam `ETag` / `If-Match`.
10. O prazo (`due_date`) é opcional, uma data de calendário sem hora, sem notificação nem
    lembrete (`GOV-13`).

Contagens do dashboard (`WEB-05`): "concluídas" = `DONE`; "pendentes" = `TODO` + `IN_PROGRESS` +
`BLOCKED`; "atrasadas" = as pendentes com prazo anterior ao dia de quem lê, já incluídas nas
pendentes; `CANCELED` não entra em nenhuma delas. Só contam tarefas de projetos ativos, e só dos
projetos que a pessoa pode ler ([resumo da organização](../architecture/ORGANIZATION_SUMMARY.md)).

## 3. Planos, assinaturas e quota

### 3.1 Catálogo

| Plano | Limite de projetos ativos | Preço | Período | Como é obtido |
|---|---|---|---|---|
| FREE | 5 | Sem cobrança | Indeterminado | Atribuído no provisionamento |
| PRO | 50 | **R$ 49,90 (4990 centavos, BRL)** — valor fictício, aprovado para desenvolvimento e homologação (`GOV-38`), sem cobrança real | 30 dias, pagamento único, sem renovação automática | Pagamento confirmado |

- Limites são valores de demonstração.
- Preço, moeda, limite e período pertencem ao catálogo controlado pelo backend. Nenhum desses
  valores é aceito a partir do browser ou de parâmetros de requisição.
- Valores monetários são representados em centavos inteiros; nunca em ponto flutuante.

### 3.2 Estados da assinatura

Decidido em 2026-12-20 (`GOV-15`).

| Estado | Significado | Limite efetivo |
|---|---|---|
| `ACTIVE` (FREE) | Estado inicial e de retorno | 5 |
| `ACTIVE` (PRO), período em vigor | Período contratado em vigor (`period_end` no futuro) | 50 |
| `ACTIVE` (PRO), período vencido | Período encerrado sem nova contratação. O vencimento é derivado da data, não é um status gravado | 5 |
| `SUSPENDED` | Benefício PRO bloqueado por decisão operacional ou financeira: estorno ou chargeback confirmado. A suspensão da organização **não** leva a este estado | 5 |

Os status gravados da assinatura são os do blueprint: `ACTIVE` e `SUSPENDED`; não existe status
de vencimento. O limite efetivo é sempre calculado a partir do PostgreSQL no momento da operação:
uma assinatura PRO cujo período terminou vale como FREE no instante seguinte ao fim, sem depender
de rotina. O vencimento é registrado na auditoria para exibição e rastreabilidade, não para a
decisão de quota.

### 3.3 Regra de quota

1. A verificação e o incremento do consumo ocorrem na mesma transação da criação do projeto, com
   lock na linha de consumo do tenant adquirido antes de qualquer outro lock.
2. `consumo` = número de projetos `ACTIVE` da organização.
3. Criação permitida somente se `consumo < limite efetivo`.
4. Arquivar decrementa o consumo na mesma transação.
5. Critério de aceite de concorrência: com 5 vagas restantes e 20 criações simultâneas, exatamente 5
   têm sucesso e 15 são rejeitadas por quota. Coberto por teste automatizado em PostgreSQL real
   (`ProjectQuotaConcurrencyIntegrationTest`, `ENT-03`).
6. Redis ou qualquer cache nunca decide quota.

### 3.4 Ativação do PRO

- Ocorre somente como consequência de um pagamento `CONFIRMED` (seção 4), na mesma transação que
  confirma o pagamento.
- Período: começa na data da confirmação e dura 30 dias.
- Ativação é idempotente: o mesmo pagamento nunca gera dois períodos.
- Contratar com PRO vigente: recusado, sem gerar cobrança (`GOV-14`, `GOV-38`). A extensão antecipada
  do período fica fora do P0.
- **Pagamento tardio** (dinheiro recebido para uma cobrança que já estava encerrada): a confirmação
  financeira e a divergência são registradas, nada é ativado automaticamente e o caso vai para
  tratamento operacional (`GOV-39`): um operador devolve o dinheiro no provedor e registra o que fez.
- **Pagamento duplicado** (segunda cobrança paga com PRO vigente): nenhum segundo período; divergência
  registrada e encaminhada para devolução (`GOV-39`).
- **Organização suspensa:** o pagamento válido é confirmado e o período ativado; o bloqueio da
  organização continua (`GOV-39`).

### 3.5 Expiração do PRO

| Situação após expirar | Comportamento |
|---|---|
| Dados existentes | Preservados integralmente. Nenhum projeto é excluído ou arquivado automaticamente |
| Limite efetivo | Volta a 5 |
| Projetos ativos ≤ 4 | Criação continua permitida até o limite |
| Projetos ativos ≥ 5 | Criação bloqueada (e também a reativação de projeto arquivado, se essa operação vier a existir — seção 1, regra 5); leitura e edição dos projetos e das tarefas existentes continuam |
| Como liberar criação | Arquivar projetos até ficar abaixo do limite, ou contratar o PRO novamente |
| Auditoria | A expiração é registrada uma vez como evento do sistema, visível para OWNER e ADMIN, normalmente até um minuto depois do fim (`PAY-06`). A volta ao FREE não espera por esse registro |

### 3.6 Cancelamento, estorno e chargeback

**No P0, estorno e chargeback são um procedimento operacional auditado, sem automação e sem
movimentar dinheiro real (`GOV-39`). Lacuna de prontidão para produção.**

| Evento | Comportamento-alvo |
|---|---|
| Cancelamento antes da confirmação | Cobrança vai a `CANCELED`; plano inalterado |
| Estorno após confirmação | Após verificação autenticada junto ao provedor: assinatura PRO passa a `SUSPENDED`, limite efetivo volta ao FREE (regras da seção 3.5), evento auditado |
| Chargeback | Mesmo tratamento do estorno, com registro distinto na auditoria |
| Dados do cliente | Preservados em todos os casos |

**No P0 (`PAY-06`)** a verificação é de um operador de pagamentos, no painel do provedor; ele registra o fato pelo
[runbook](../operations/runbooks/payment-treatment.md), e o efeito no plano é o da tabela, na mesma transação da
auditoria. O pagamento continua `CONFIRMED`. O período interrompido não volta, e uma nova contratação é possível na
hora; as duas coisas são a escolha atual, e não uma decisão definitiva
([ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md)).

Enquanto a detecção não for automática, o sistema **não deve ser
considerado financeiramente pronto para produção**. Nenhum registro financeiro é excluído durante a
homologação; a política definitiva de retenção é decisão pendente antes de qualquer produção.

### 3.7 Estados que não se confundem

Decidido em 2026-12-20 (`GOV-15`). O estado da **organização** e o estado da **assinatura** são
independentes; nenhum altera o outro.

| Situação | O que é | Efeito |
|---|---|---|
| Organização suspensa | Estado gravado da organização (`SUSPENDED`) | Toda operação de negócio da organização — leitura ou mutação — é negada com `403` e código de erro específico. Dados preservados. A assinatura não muda. Restam o login e a lista de organizações do usuário, que mostra a organização como suspensa |
| Assinatura suspensa | Estado gravado da assinatura (`SUSPENDED`), por estorno ou chargeback confirmado | A organização continua operando, com o limite FREE |
| Assinatura expirada | **Não é estado gravado**: é o período do PRO encerrado | A organização continua operando, com o limite FREE (seção 3.5) |
| Pagamento pendente | Cobrança em `CREATED`, `AWAITING_PAYMENT` ou `PROCESSING` | Plano vigente preservado; o PRO não é ativado |
| Pagamento recusado | Cobrança em `DECLINED` | Plano vigente preservado; outro meio pode ser escolhido |

Detalhe por estado (onde vive, gatilho, como se sai) em
[máquinas de estado](../architecture/data/state-machines.md#7-estados-que-não-se-confundem).
Decidido no `GOV-21` (2026-12-26): somente um operador da plataforma suspende e reativa, por runbook,
sem rota HTTP; o período do PRO corre pelo calendário durante a suspensão; nada é apagado; a
reativação não devolve permissão revogada ([suspensão](../architecture/ORGANIZATION_SUSPENSION.md)).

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
| `AWAITING_PAYMENT` | Aguardando o pagador: um Pix gerado e ainda não pago | Não |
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
3. Transições são idempotentes: aplicar novamente uma transição já efetivada não tem efeito. Uma
   cobrança em aberto só é encerrada pelo que o provedor mostra, nunca por um pedido do OWNER: escolher
   outro método consulta o provedor sobre a cobrança existente, e a nova só é feita se aquela terminou
   sem dinheiro (`R-20`, `GOV-43`).
4. Notificação fora de ordem não rebaixa estado terminal (por exemplo, uma notificação de
   "pendente" que chega depois da confirmação é ignorada). **Dinheiro recebido é a exceção que nunca é
   ignorada:** se a cobrança já estava encerrada sem confirmação, o estado continua o mesmo e o
   recebimento é registrado como divergência financeira (seção 3.4). A recusa ou o cancelamento de um
   pagamento já confirmado também não é ignorado: é uma reversão (seção 3.6).
5. Cobrança em `PROCESSING` por resultado desconhecido é reconciliada antes de permitir nova
   tentativa que possa gerar outra cobrança. Só o Pix tem prazo, e só ele passa por `AWAITING_PAYMENT`
   ou `EXPIRED`: um cartão sem resultado nunca é encerrado pela passagem do tempo, porque pode ter sido
   cobrado. Um Pix que o provedor ainda mostra sem pagamento expira dois minutos depois da validade e
   libera a organização; o provedor continua sendo consultado por 24 horas, para achar um dinheiro tardio
   (`PAY-06`).
6. Somente o OWNER cria cobrança; cada cobrança guarda tenant, OWNER solicitante, plano, período,
   valor, moeda (BRL), método, identificador do provedor, chave de idempotência, status e datas.
7. Nenhuma transação de banco permanece aberta durante chamada ao provedor.
8. **Dados do pagador — minimização (decidido em 2026-12-20, `GOV-19`).** O checkout coleta
   somente os campos que o contrato oficial do provedor exige para o meio de pagamento escolhido
   (hoje: CPF ou CNPJ em todo pedido; nome do portador nos cartões; no débito, também nome,
   e-mail, telefone celular e endereço de cobrança, que a autenticação 3DS exige).
   Esses dados são repassados ao provedor e **não são persistidos** pelo Nexus; ficam fora de
   logs e de auditoria. O que a cobrança guarda é o que a regra 6 lista. Campos, finalidade,
   retenção e proteção por meio de pagamento estão no
   [ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 10.

### 4.1 Correspondência com os estados do PagBank

**Verificada na documentação oficial** em 2026-12-20 e de novo em 2026-12-29; **não provada em
sandbox**. A tabela completa está no [ADR-007](../adr/ADR-007-payment-integration-strategy.md),
seção 4, e a tradução é responsabilidade do adapter: nenhum estado do provedor chega ao domínio.

Dois estados internos não têm correspondente no provedor, e isso é proposital:

- `CREATED`: a cobrança existe aqui antes de o provedor ser chamado;
- `EXPIRED`: o provedor não tem estado de expiração. Um Pix não pago até a validade aparece lá como
  cancelado; aqui ele é `EXPIRED` quando a validade venceu sem pedido de cancelamento.

### 4.2 Particularidades por método (comportamento esperado do produto)

| Método | Caminho feliz esperado | O que a documentação confirma | A provar em sandbox |
|---|---|---|---|
| Pix | `CREATED` → `AWAITING_PAYMENT` → `CONFIRMED` | QR Code de uso único, com validade definida na criação (30 minutos, `GOV-38`); no simulador, o valor da cobrança decide o resultado | A validade de 30 minutos e o que acontece quando ela vence: não há simulação documentada |
| Débito | `CREATED` → `PROCESSING` → `CONFIRMED` | 3DS obrigatório e concluído no navegador **antes** da criação da cobrança; nenhum estado da cobrança espera pelo desafio | O pedido de débito com cartão cifrado e 3DS do provedor; as origens do desafio na política de conteúdo (`GOV-22`) |
| Crédito | `CREATED` → `PROCESSING` → `CONFIRMED` | À vista, em uma operação (`capture: true`, uma parcela) | A análise de risco (`IN_ANALYSIS`): não há simulação documentada |

## 5. Convites

| Estado | Significado |
|---|---|
| `PENDING` | Criado, dentro da validade, ainda não usado |
| `ACCEPTED` | Usado uma vez; membership criada |
| `REVOKED` | Cancelado por quem tem permissão |
| `EXPIRED` | Validade encerrada (derivado da data; a decisão usa sempre a data no banco) |

Regras: token aleatório criptograficamente seguro, exibido uma única vez; apenas o hash é
armazenado; uso único; vinculado ao destinatário pretendido e ao tenant de origem; validade de 7
dias a partir da criação (`GOV-28`); `ACCEPTED`, `REVOKED` e `EXPIRED` são terminais.

## 6. Decisões pendentes

| # | Decisão | Proposta ou decisão |
|---|---|---|
| D1 | Preço e período do PRO | **Decidido em 2026-12-27** (`GOV-38`): R$ 49,90 por 30 dias, pagamento único |
| D2 | Máquina de estados de tarefas | **Decidido em 2026-12-25** (`GOV-05`): conforme seção 2 |
| D3 | Desarquivamento de projeto | **Decidido em 2026-12-25** (`GOV-14`): fora do P0 |
| D4 | Contratação com PRO vigente | **Decidido em 2026-12-25** (`GOV-14`): recusada, sem gerar cobrança |
| D5 | Validade do convite | **Decidido em 2026-12-23** (`GOV-28`): 7 dias a partir da criação |
| D6 | Contagem de `CANCELED` no dashboard | Fora de "concluídas" e "pendentes" |
| D7 | Mapeamento de estados do PagBank | **Verificado na documentação oficial** (seção 4.1); prova em sandbox pendente |
| D8 | Prazo definitivo de retenção dos registros financeiros | Pendente. Nada é excluído durante a homologação (`GOV-39`); exigido antes de qualquer produção |
