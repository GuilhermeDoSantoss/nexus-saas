# Máquinas de estado

> **Summary (EN):** State machines for Task, Payment, Organization, Invitation, Membership and
> Subscription. Every transition not drawn here is invalid and must be rejected by the domain.
> All of them are implemented. The project owner decided the effect of a suspended organization and
> the meaning of the subscription statuses (`GOV-15`), who suspends and reactivates (`GOV-21`), the
> role scopes used by the membership rules (`GOV-16`), the task machine (`GOV-05`) and the payment
> states, of which the last four are terminal (2026-12-27); the payment transitions await
> acceptance. Payment states are internal; their mapping to the
> provider's official statuses is in ADR-007, validated against the official documentation and not
> yet proven in the sandbox.

Status: a máquina de tarefas (seção 1) foi **decidida em 2026-12-25** (`GOV-05`, com `BLOCKED →
DONE`) e é implementada pelo `TSK-01`. A de pagamentos (seção 2) teve os estados **aprovados em
2026-12-27** e foi implementada no domínio pelo `PAY-01`, em 2026-12-29; as transições aguardam o
aceite. As demais máquinas abaixo também estão **implementadas**: organização (`ORG-01`, `ORG-04`),
convite (`ACC-03`, `ACC-04`), membership (`ACC-02`, `ACC-04`) e assinatura (`ENT-04`, `PAY-04`,
`PAY-06`). O efeito da organização suspensa e o significado dos status da assinatura (`GOV-15`, seções
3, 6 e 7) e o alcance dos papéis nas regras de membership (`GOV-16`, seção 5) foram **decididos em
2026-12-20**; quem suspende e reativa, em 2026-12-26 (`GOV-21`).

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
    BLOCKED --> DONE : concluir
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
- Tarefa de projeto `ARCHIVED` não aceita transição nem alteração. O projeto em si só vai de
  `ACTIVE` para `ARCHIVED`, nunca de volta: o banco recusa (`PRJ-04`,
  [arquivamento](../PROJECT_ARCHIVING.md)).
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
    AWAITING_PAYMENT --> CANCELED : cancelamento verificado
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
| `AWAITING_PAYMENT` | Cobrança existe no provedor e depende do pagador: um Pix gerado e ainda não pago. O desafio 3DS do débito acontece antes de a cobrança existir (ADR-007, seção 9), então não passa por aqui | Não |
| `PROCESSING` | Resultado ainda não conhecido: análise do provedor, timeout ou resposta perdida. Exige reconciliação por consulta autenticada | Não |
| `CONFIRMED` | Pagamento confirmado por evidência obtida diretamente do provedor | Sim |
| `DECLINED` | Recusado pelo provedor ou pelo emissor | Sim |
| `EXPIRED` | Prazo de pagamento encerrado sem confirmação | Sim |
| `CANCELED` | Cancelado antes da confirmação | Sim |

**Implementação (`PAY-01`):** a tabela está em `PaymentStatus` e as regras em `Payment`
(`payments.domain.payment`). `PaymentRulesTest` compara os **49 pares** de estados com uma cópia
independente desta tabela e exercita pelo próprio pagamento, no Pix e em cada cartão, todo destino que
um chamador pode pedir.
Desde o `PAY-02` o banco recusa as transições que não existem, também comparado nos 49 pares, e grava
cada mudança num histórico que ninguém altera ([pagamentos](../PAYMENTS.md)). O `PAY-03` percorre as
transições que partem de `CREATED`, com o provedor simulado e, no Pix, com o adaptador do PagBank (`PAY-07`), e o `PAY-04` percorre as que levam a cada desfecho, inclusive `CONFIRMED` e `EXPIRED`. Quem as dispara na
aplicação em execução é a rotina de reconciliação (`PAY-06`), que uma notificação do provedor só antecipa (`PAY-05`).

Regras adicionais:

- **Só existe um caminho para `CONFIRMED`:** consulta autenticada ao provedor que confirme
  referência, identificador, valor, moeda e status. Retorno do browser, existência de QR Code
  ou notificação isolada não confirmam nada.
- **Não há transição `CREATED → CONFIRMED`:** mesmo uma aprovação síncrona de cartão passa por
  `PROCESSING` e pela verificação.
- **Não há transição `CREATED → EXPIRED`:** um pagamento que nunca ouviu o provedor tem resultado
  desconhecido e passa por `PROCESSING` antes que um prazo possa encerrá-lo.
- **Só o Pix espera e só o Pix expira.** A cobrança de um cartão acontece na própria criação: ele nunca
  está em `AWAITING_PAYMENT` nem em `EXPIRED`, e sem resultado fica em `PROCESSING`. O Pix nasce com o
  prazo pedido ao provedor, passa a valer **o que o provedor devolver**, e só expira a partir dele (com dois
  minutos de margem, quando o provedor ainda o mostra à espera ou quando não há referência para perguntar);
  dinheiro que chega para uma cobrança ainda aberta confirma mesmo depois do prazo.
- **Ninguém encerra uma cobrança por vontade** (`R-20`, `GOV-43`). Ela só termina pelo que o provedor
  mostra, pela prova de que nunca foi criada lá (`cancelVerified`) ou, no Pix, pelo prazo com margem
  (`expire`). O código de um Pix continua podendo ser pago no provedor, e um cartão em `PROCESSING` pode ter
  sido cobrado: desistir só deste lado liberaria a organização para pagar duas vezes.
- **Estados terminais absorvem repetições:** notificação duplicada ou fora de ordem que chegue
  a um pagamento em estado terminal é um no-op idempotente, registrado mas sem efeito. Vale também para a
  resposta da criação que chega depois de a notificação já ter confirmado o pagamento. **A exceção é a
  recusa ou o cancelamento de um pagamento `CONFIRMED`:** é o dinheiro saindo, não uma repetição, e o
  domínio não o absorve em silêncio (reversão, ADR-012).
- **Dinheiro recebido não é repetição** (`GOV-39`): se a consulta ao provedor mostra como paga uma
  cobrança `DECLINED`, `EXPIRED` ou `CANCELED`, o estado não regride e nada é ativado, mas o
  recebimento é registrado como divergência financeira, com auditoria e alerta. O mesmo vale para
  valor ou moeda diferentes dos cobrados, que nunca confirmam o pagamento, e para uma **segunda
  cobrança que o provedor tenha criado para o mesmo pagamento**, em qualquer estado. O mesmo dinheiro
  é registrado uma vez só, com o primeiro motivo.
- **Uma pessoa só leva um pagamento a `CANCELED`, e em dois casos** (`PAY-06`): um cartão cuja resposta se perdeu e que o
  painel do provedor mostra não cobrado, ou uma cobrança em aberto cujo dinheiro não conferia e já foi tratado. Nenhum
  operador confirma: a policy do banco recusa
  ([pagamentos](../PAYMENTS.md), seção 4.6).
- **`PROCESSING` bloqueia nova tentativa** que possa gerar outra cobrança até a reconciliação
  concluir.
- **Ativação do PRO** ocorre na mesma transação da transição para `CONFIRMED`.

Limitações:

- Os nomes acima são **estados internos do Nexus**. A correspondência com os estados oficiais
  do PagBank está na
  [seção 4 do ADR-007](../../adr/ADR-007-payment-integration-strategy.md), validada na
  documentação oficial em 2026-12-20 e ainda não provada em sandbox. Nenhum estado do provedor é
  afirmado aqui.
- Estorno e chargeback acontecem **depois** de `CONFIRMED` e não são estados desta máquina: o pagamento continua
  confirmado, e o fato fica em `payment_treatments`. No P0 quem o registra é um operador, por um procedimento
  auditado (`GOV-39`, `PAY-06`). Quando o provedor passa a mostrar recusado ou cancelado um pagamento confirmado, a
  plataforma registra a contradição em `payment_contradictions` e alerta, sem mudar o pagamento nem o plano
  ([pagamentos](../PAYMENTS.md), seção 4.6). O comportamento-alvo da automação está
  no [ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md). Sem ela o sistema não está
  financeiramente pronto para produção.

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
| `SUSPENDED` | Dados preservados. Toda operação de negócio no contexto da organização é negada na resolução do contexto de tenant, com `403` e `code` estável e específico |

Política da organização suspensa (decisão `GOV-15`, 2026-12-20):

- **Negado**, para qualquer papel e para service principals: leituras e mutações de projetos,
  tarefas, membros e convites (inclusive o aceite), contratação de plano e pagamentos, e
  consultas de auditoria.
- **Continua disponível** apenas o que não opera sobre os dados de negócio do tenant:
  autenticação e a lista de organizações da própria identidade, que mostra a organização com o
  status `SUSPENDED`.
- **Nada é excluído, arquivado ou alterado**, e a assinatura não muda: o status da organização
  e o status da assinatura são máquinas independentes (seção 7).
- A resposta é `403`, e não `404`, porque quem recebe é membro ativo e já vê a organização na
  própria lista; sem membership ativa a resposta continua `404`. O `code` é `tenant.suspended`
  ([catálogo de erros](../../api/ERROR_CATALOG.md)).

Não há estado de exclusão: organização não é removida no escopo atual. Só um operador da plataforma
suspende e reativa, por runbook e sem rota HTTP (`GOV-21`, `ORG-04`;
[suspensão](../ORGANIZATION_SUSPENSION.md)).

## 4. Invitation

```mermaid
stateDiagram-v2
    [*] --> PENDING : criado
    PENDING --> ACCEPTED : aceito pelo destinatário pretendido
    PENDING --> REVOKED : revogado por OWNER ou ADMIN, ou emissor perdeu a autoridade
    PENDING --> EXPIRED : prazo vencido
    ACCEPTED --> [*]
    REVOKED --> [*]
    EXPIRED --> [*]
```

Regras adicionais:

- Os três estados finais são terminais; um novo acesso exige novo convite.
- `PENDING → REVOKED` também ocorre automaticamente quando quem emitiu o convite é removido ou
  rebaixado a um papel que não pode concedê-lo, na mesma transação da mudança (`GOV-33`); recuperar
  o papel depois não reativa o convite. Um convite vencido não é transformado em revogação.
- O aceite é de uso único: a transição `PENDING → ACCEPTED` ocorre sob lock de linha; em
  aceites concorrentes exatamente um vence.
- A expiração é avaliada no momento do aceite (`expires_at` contra o relógio da aplicação), mesmo
  que a linha ainda não esteja marcada como `EXPIRED`: quem marca é a criação de um novo convite para
  o mesmo endereço, e não uma rotina.

## 5. Membership

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : provisionamento ou aceite de convite
    ACTIVE --> ACTIVE : alteração de papel
    ACTIVE --> REVOKED : revogar
    REVOKED --> ACTIVE : aceite de um novo convite
```

Regras adicionais:

- **Último `OWNER`:** revogar ou rebaixar a membership que deixaria a organização sem `OWNER`
  ativo é rejeitado. A verificação e a alteração ocorrem na mesma transação, sob lock.
- **Sem escalada:** ninguém concede papel superior ao próprio nem eleva o próprio papel.
  `ADMIN` atua sobre qualquer membro que não seja `OWNER` — inclusive outro `ADMIN` — e concede
  `ADMIN`, `MANAGER`, `MEMBER` ou `VIEWER`; nunca atua sobre um `OWNER` nem concede `OWNER`
  (decisão `GOV-16`, 2026-12-20).
- **Efeito imediato:** a autorização consulta a membership ativa a cada operação relevante;
  uma membership `REVOKED` perde acesso na requisição seguinte.
- `REVOKED` encerra o acesso. Como a chave da membership é `(tenant_id, identity_id)` (definida
  pelo blueprint; ver [modelo relacional](relational-model.md)), reconvidar a mesma identidade
  reativa a mesma linha: a transição `REVOKED → ACTIVE` por aceite de **novo** convite faz parte
  do desenho, é auditada e nunca ocorre sem convite válido.

## 6. Subscription

Decisão `GOV-15` (2026-12-20). Há duas coisas diferentes, e só a primeira é gravada.

**Status armazenado** (`subscriptions.status`): os dois valores do blueprint. Não existe
`EXPIRED`.

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : assinatura registrada
    ACTIVE --> SUSPENDED : estorno ou chargeback confirmado
    note right of ACTIVE
        O vencimento do período não é transição.
        A linha continua ACTIVE depois de ends_at.
    end note
```

| Status armazenado | Significado | Quem grava |
|---|---|---|
| `ACTIVE` | Assinatura válida. FREE no provisionamento; PRO na confirmação de um pagamento. Uma assinatura PRO vale como PRO somente enquanto `starts_at <= agora < ends_at` | Provisionamento e ativação por pagamento `CONFIRMED` |
| `SUSPENDED` | Benefício PRO bloqueado por decisão operacional ou financeira: estorno ou chargeback confirmado. Vale o limite FREE. Suspender a organização **não** leva a este status | O registro de uma devolução ou contestação por um operador ([runbook](../../operations/runbooks/payment-treatment.md), `PAY-06`). A aplicação não tem esse privilégio |

**Plano efetivo** — **DERIVADO**: não é coluna nem status; é calculado no PostgreSQL a cada
decisão de quota, sob o lock de `usage`.

```mermaid
stateDiagram-v2
    state "Plano efetivo - DERIVADO, calculado a cada decisão" as Efetivo {
        [*] --> FREE : organização provisionada
        FREE --> PRO : assinatura PRO com status ACTIVE entra em vigência
        PRO --> FREE : período vencido, agora maior ou igual a ends_at
        PRO --> FREE : assinatura passa a SUSPENDED
    }
```

| Plano efetivo | Condição | Limite de projetos ativos |
|---|---|---|
| PRO | Existe assinatura PRO com status `ACTIVE` e `starts_at <= agora < ends_at` | 50 |
| FREE | Qualquer outro caso: sem PRO, PRO vencido ou assinatura `SUSPENDED` | 5 |

Regras adicionais:

- **O vencimento não depende de rotina.** A rotina periódica (`PAY-06`) apenas registra o vencimento na
  auditoria e anota no período que já o fez (`expiration_recorded_at`), o que não é um status; a decisão de quota
  usa o relógio do banco.
- **Acima do limite FREE depois do vencimento:** nada é excluído nem arquivado; projetos e
  tarefas existentes continuam legíveis e editáveis; criar um projeto (ou reativar um
  arquivado, se essa operação existir) fica bloqueado enquanto os projetos ativos forem 5 ou
  mais, até a organização arquivar projetos ou contratar o PRO novamente.
- **Pagamento pendente, recusado, expirado ou cancelado nunca muda a assinatura.** Só a
  transição do pagamento para `CONFIRMED` cria um período PRO (seção 2).
- O FREE é uma linha permanente, sem fim, por organização, e cada período PRO é outra linha
  (`ENT-01`; [modelo relacional](relational-model.md), ponto 7).

## 7. Estados que não se confundem

Cinco situações parecidas no nome e diferentes no efeito (decisão `GOV-15`, 2026-12-20).

| Conceito | Onde vive | Gatilho | Efeito no acesso | Efeito no plano e na quota | Efeito nos dados | Como se sai |
|---|---|---|---|---|---|---|
| **Organização suspensa** | Aggregate `Organization`; `tenants.status = 'SUSPENDED'`; **armazenado**; módulo `organizations` | Procedimento `change_organization_status`, executado pelo operador da plataforma por runbook (`GOV-21`, `ORG-04`) | Toda operação de negócio da organização negada com `403` e `code` específico. Restam a autenticação e a lista de organizações da identidade | Nenhum: a assinatura não muda e o período segue o calendário (`GOV-21`) | Preservados; nada é excluído ou arquivado | Reativação: `SUSPENDED → ACTIVE` |
| **Assinatura suspensa** | Aggregate `Subscription`; `subscriptions.status = 'SUSPENDED'`; **armazenado**; módulo `entitlements` | Estorno ou chargeback conferido no provedor e registrado por um operador (`PAY-06`); a detecção automática é posterior ao P0 | Nenhum bloqueio: a organização continua `ACTIVE` | Plano efetivo FREE (5). Criação de projeto bloqueada enquanto os ativos forem 5 ou mais | Preservados; projetos e tarefas continuam legíveis e editáveis | Não definido se a mesma assinatura volta a `ACTIVE`; pela regra atual, uma nova contratação confirmada cria outro período (ponto a confirmar 7) |
| **Assinatura expirada** | **Derivado, não armazenado**: a linha continua `ACTIVE` com `ends_at` no passado; calculado por `entitlements` | Passagem do tempo: `agora >= ends_at`. Sem rotina | Nenhum bloqueio | Plano efetivo FREE (5). Criação de projeto bloqueada enquanto os ativos forem 5 ou mais | Preservados; nada é excluído ou arquivado; o vencimento é registrado na auditoria | Nova contratação confirmada: o período começa na confirmação. Arquivar projetos libera a criação dentro do FREE |
| **Pagamento pendente** | Aggregate `Payment`; `payments.status` em `CREATED`, `AWAITING_PAYMENT` ou `PROCESSING`; **armazenado**; módulo `payments` | Cobrança criada e ainda sem resultado final | Nenhum | Plano vigente preservado; o PRO não é ativado. Uma cobrança em aberto por organização (ADR-007) | Nenhum | Confirmação verificada no provedor, recusa, expiração ou cancelamento |
| **Pagamento recusado** | Aggregate `Payment`; `payments.status = 'DECLINED'`; **armazenado**, terminal; módulo `payments` | Recusa do provedor ou do emissor, verificada | Nenhum | Plano vigente preservado; nenhuma assinatura é criada ou alterada | Nenhum; o evento é auditado | Terminal. Uma nova cobrança pode ser criada, com outra chave de idempotência e, se o OWNER quiser, outro meio |

"Pagamento expirado" (`payments.status = 'EXPIRED'`, o prazo da cobrança venceu) também não é
"assinatura expirada": é um estado terminal do pagamento e preserva o plano vigente, como o
recusado.

## Pontos a confirmar com o responsável pelo projeto

1. ~~Conjunto de estados e transições de `Task`~~: decidido no `GOV-05` (seção 1).
2. ~~Se `CANCELED` de `Task` deve permanecer terminal~~: decidido no `GOV-05`: sim.
3. Transições diretas de `Payment`. Os estados e os terminais foram aprovados em 2026-12-27; as
   transições, que o responsável pediu que fossem definidas explicitamente, são as do diagrama da
   seção 2, implementadas e testadas no `PAY-01`, e aguardam o aceite.
4. ~~Ator e contrato da suspensão e da reativação de organização~~: decidido no `GOV-21`
   (operador da plataforma, por runbook, com histórico e auditoria na mesma transação) e
   implementado no `ORG-04` ([suspensão](../ORGANIZATION_SUSPENSION.md)).
5. **Acesso somente leitura durante a suspensão.** Foi considerado e não adotado: a decisão
   fala em bloquear as operações de negócio, e a política única adotada nega leituras e
   mutações. É a alternativa a aplicar se o responsável preferir que os membros continuem
   consultando os dados enquanto a organização está suspensa.
6. ~~Período do PRO durante a suspensão da organização~~: decidido no `GOV-14`: o período é de
   calendário e não é pausado; compensação comercial fica fora do P0
   ([ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md)).
7. **Saída de uma assinatura `SUSPENDED`.** Não decidido se a mesma assinatura pode voltar a
   `ACTIVE` (por exemplo, disputa revertida) nem se uma nova contratação deve ser bloqueada
   depois de um chargeback. Até a decisão, a implementação responde não às duas.
8. ~~Confirmação de um pagamento durante a suspensão da organização~~: decidido no `GOV-39`: o
   pagamento válido é confirmado e o período ativado, com o bloqueio preservado. O registro de
   vencimento durante a suspensão segue a mesma lógica: é do sistema, e não uma operação da
   organização.

Decidido em 2026-12-20 e retirado desta lista: os status armazenados da assinatura
(`ACTIVE`/`SUSPENDED`), o significado de `SUSPENDED` e a relação com o vencimento do período
(`GOV-15`, seções 6 e 7).

## ADRs relacionados

- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
