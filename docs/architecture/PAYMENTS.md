# Pagamentos: o que fica gravado (`PAY-02`)

> **English summary.** A payment is one attempt of an organization to buy the PRO plan. It is stored
> before the provider is called, so a failure never leaves a charge there that nobody knows here.
> Three tables, all isolated by organization with forced Row-Level Security: `payments`,
> `payment_status_changes` (append-only history, written by the database itself) and
> `payment_divergences` (money that arrived and does not fit its payment, recorded once). What only
> the database can guarantee, because it sees every concurrent request, is a constraint: the same
> `Idempotency-Key` never creates two payments, an organization has one charge without an outcome at
> a time, and a charge of the provider belongs to at most one payment. An outcome is final, a
> transition that does not exist is refused, the runtime role deletes nothing and cannot change what
> was bought. No column is meant for data of the payer or of a card. This delivery stores payments
> and nothing else: there is no route, no provider call and no activation yet.

**Estado:** o domínio (`PAY-01`) e a persistência (`PAY-02`) estão na `main` desde 2026-12-29. **Nada aqui
cobra:** não há rota, chamada ao provedor nem ativação do PRO.

## 1. O que o cliente ganha

- **Clicar duas vezes não cobra duas vezes.** A mesma tentativa sempre encontra o mesmo pagamento, e
  uma organização não tem duas cobranças em aberto, nem com dois Proprietários comprando ao mesmo tempo.
- **Dinheiro recebido nunca some.** Se o valor não confere, ou chega tarde, o fato fica gravado para uma
  pessoa tratar, e ninguém pode apagá-lo.
- **O histórico responde o que aconteceu com uma cobrança e em que ordem**, sem depender de a aplicação
  ter se lembrado de escrever.

## 2. Tabelas

Changesets em `payments/payments.sql`. As três seguem a forma canônica: `ENABLE` + `FORCE`, uma policy por
`tenant_id` com `USING` e `WITH CHECK`, chaves compostas.

### 2.1 `payments`

| Coluna | Regra |
|---|---|
| `tenant_id`, `id` | Chave `(tenant_id, id)`; `id` UUID v4 gerado no servidor. É também a referência enviada ao provedor, e dela deriva a chave de idempotência usada lá |
| `requested_by` | FK composta `(tenant_id, requested_by) → memberships`: quem pediu é (ou foi) membro desta organização |
| `plan_code`, `period_days`, `amount_cents`, `currency` | Copiados do catálogo na criação: mudar o preço depois não muda o que foi comprado. FK para `plans`; `FREE` recusado; centavos inteiros e positivos; só `BRL` |
| `method` | `PIX`, `DEBIT_CARD` ou `CREDIT_CARD` |
| `status` | Os sete estados ([máquina de estados](data/state-machines.md), seção 2); nasce `CREATED`, e a aplicação não escolhe outro |
| `provider` | `PAGBANK` ou `SIMULATED`: uma cobrança do provedor simulado nunca é consultada no real, nem o contrário |
| `provider_reference` | O identificador da cobrança no provedor. Aprendido uma vez, inclusive depois do desfecho, e nunca trocado |
| `idempotency_key`, `payload_hash` | A chave do cliente (16 a 128 caracteres) e o SHA-256 do plano e do meio de pagamento, para distinguir repetição de chave reutilizada. Nenhum dado do pagador entra no hash |
| `pix_code` | O Copia e Cola, para o pagador voltar a ele depois de fechar a página. Só num Pix sem desfecho: a instrução que encerra a cobrança o apaga |
| `expires_at`, `confirmed_at` | Prazo, só no Pix e o do provedor; instante da confirmação, só em `CONFIRMED` |
| `version`, `created_at`, `updated_at` | Do banco. Toda alteração move a versão em um |

**As invariantes do domínio estão repetidas em constraints**, uma para cada regra: só o Pix tem prazo, só o
Pix espera ou expira, o que pode ser pago tem referência, a confirmação e o seu instante andam juntos. Um
escritor que ignore o domínio é recusado do mesmo jeito.

### 2.2 `payment_status_changes`

Uma linha na criação e uma por mudança de estado, com a versão, o estado anterior, o novo e o mesmo instante
gravado no pagamento. **Quem escreve é um trigger de `payments`, na transação da mudança:** nenhum caminho da
aplicação move um pagamento e esquece o histórico, e nenhum escreve no histórico sozinho.

Ela não diz quem pediu nem por qual requisição. Isso é evento da [trilha de auditoria](AUDIT.md), gravado pelo
caso de uso na mesma transação, e **ainda não existe:** a primeira operação que grava pagamentos, e com ela o
primeiro evento, vem com o `PAY-03`.

### 2.3 `payment_divergences`

Dinheiro que o provedor recebeu e que não cabe na cobrança (`GOV-39`): tardio (`LATE_PAYMENT`), de valor ou
moeda diferente (`AMOUNT_MISMATCH`), de uma segunda cobrança do mesmo pagamento (`ANOTHER_CHARGE`) ou pago com
um período PRO já em vigor (`DUPLICATE_PAYMENT`, que só o `PAY-04` saberá reconhecer).

O provedor mostra o mesmo dinheiro a cada consulta, e o motivo pode mudar nesse meio-tempo. Por isso a
divergência é única por pagamento, referência, valor e moeda: vale o primeiro motivo, e só a primeira vez é
novidade para a auditoria e para o alerta.

## 3. O que só o banco pode garantir

| Garantia | Como | Sem ela |
|---|---|---|
| A mesma chave nunca cria dois pagamentos na organização | Único `(tenant_id, idempotency_key)` | Uma repetição depois de um timeout cobra de novo |
| Uma organização tem uma cobrança sem desfecho por vez, qualquer que seja o meio | Único parcial `(tenant_id)` sobre os três estados em aberto | Duas pessoas, ou duas abas, geram duas cobranças pagáveis |
| Uma cobrança do provedor pertence a no máximo um pagamento | Único parcial `(provider, provider_reference)` | Uma notificação confirmaria o pagamento de outra organização |
| O desfecho não volta atrás | Trigger `payments_guard_change` | Uma notificação antiga desfaz uma confirmação, ou libera outra cobrança |
| Só existem as transições do domínio | O mesmo trigger; um teste compara os 49 pares | O histórico, que ninguém corrige, guardaria uma confirmação que nunca passou pelo provedor |
| Nada financeiro é apagado ou reescrito | A role da aplicação não tem o privilégio; triggers recusam também o dono e o superusuário | A evidência de um dinheiro recebido desapareceria |

A gravação de um pagamento novo **espera** quando outra transação está criando ou encerrando a cobrança que
conflita. Se aquela confirma o pagamento, a nova é gravada em seguida, embora a organização acabe de comprar:
**o banco não sabe do período contratado.** Por isso o contrato da porta (`PaymentStore.insert`) obriga quem
chama a ler o período vigente **depois** de gravar, na mesma transação, e desistir do pagamento novo se houver
um. Um teste fixa essa espera, para que o `PAY-03` não a descubra em produção.

Cada alteração compara a versão lida: de oito confirmações simultâneas decididas sobre a mesma versão, uma é
gravada e as outras recebem vazio.

## 4. Privilégios da aplicação

| Tabela | Pode | Não pode |
|---|---|---|
| `payments` | Ler; inserir sem estado, referência, confirmação, versão nem datas; alterar só estado, referência, Pix Copia e Cola, prazo e confirmação | Trocar o que foi comprado, por quem, por quanto e com qual chave; escolher versão ou datas; apagar |
| `payment_status_changes` | Inserir, e só pelo trigger: uma instrução direta é recusada | Ler, alterar, apagar |
| `payment_divergences` | Inserir | Ler, alterar, apagar |

`PUBLIC` e as demais roles não têm nada. A lista completa é conferida contra o catálogo do PostgreSQL, nos dois
sentidos ([garantia de isolamento](ISOLATION_ASSURANCE.md), seção 1).

**Alternativa descartada para o histórico:** uma função `SECURITY DEFINER` dispensaria o `INSERT` da role da
aplicação, ao custo de uma função privilegiada a mais para revisar. O trigger comum, com a recusa de escrita
direta, dá a mesma garantia sem ampliar privilégio.

## 5. Dados do pagador (`GOV-19`)

Nenhuma coluna é destinada a documento, nome, telefone, e-mail, endereço ou cartão. Um teste compara as colunas
das três tabelas com uma lista fechada: uma coluna nova falha ali, para alguém fazer essa pergunta. O que se
escreve nas colunas que existem é responsabilidade dos value objects: `PixCode` e `IdempotencyKey` não aparecem
em texto (`toString` devolve `[redacted]`).

## 6. Desempenho medido

`EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, no contexto da organização, sobre 1.995 pagamentos: 500 na
organização medida e 5 em cada uma das outras 299 com membros (`RuntimeQueryPlansIntegrationTest`, 2026-12-29).

| Instrução | Plano | Linhas examinadas | Tempo | Buffers |
|---|---|---|---|---|
| Pagamento de uma chave | Index Scan `payments_idempotency_key_once` | 1 | 0,091 ms | 3 |
| Cobrança em aberto | Index Scan `payments_one_open_per_organization` | 1 | 0,094 ms | 3 |
| Alterar, com o histórico escrito pelo trigger | ModifyTable ← Index Scan `payments_pkey` | 1 | 2,281 ms | 128 |

O custo não cresce com a quantidade de pagamentos da organização. Números de laboratório, não de produção.

`requested_by` e `plan_code` ficam sem índice de propósito: uma chave estrangeira só o usa quando a linha
apontada é apagada ou troca de chave, e memberships e planos não fazem nem uma coisa nem outra.

## 7. Provas

| Tema | Teste |
|---|---|
| Ciclo do Pix, os sete estados, Copia e Cola apagado no desfecho, repetição de chave, cobrança única nos três estados em aberto, corrida entre criações e contra a confirmação, oito envios e oito confirmações simultâneas, 49 transições no banco, constraints, privilégios, histórico e divergências (41) | `PaymentStoreIntegrationTest` |
| Copia e Cola e impressão da compra (7) | `PurchaseValuesTest` |
| Chave e impressão da requisição, agora compartilhadas com a criação de organizações (14) | `IdempotencyValuesTest`, `ProvisioningFingerprintTest` |
| A não lê, não altera, não anexa e não referencia nada de B | `BusinessTablesIsolationIntegrationTest` |
| Privilégio efetivo de cada coluna | `EffectivePrivilegeInventoryIntegrationTest` |
| Histórico em ordem quando a transação que altera começou antes da criação | `RevisionStampClockIntegrationTest` |
| Planos medidos | `RuntimeQueryPlansIntegrationTest` |

## 8. O que ainda não existe

| Falta | Entra com |
|---|---|
| Rota, caso de uso, chamada ao provedor (simulado primeiro) e eventos de auditoria | `PAY-03` |
| Ativação do PRO: `subscriptions.payment_id`, um período por pagamento, lock de linha. A migration do `ENT-01` anunciava a coluna para o `PAY-02`; ela só tem uso na ativação | `PAY-04` |
| Notificações (`payment_events`), localização do pagamento sem contexto de organização, pela referência do provedor ou pelo nosso identificador (que precisará de um índice único em `payments (id)`) | `PAY-05` |
| Reconciliação periódica das cobranças sem desfecho | `PAY-06` |
| Histórico para o Proprietário: índice da listagem e leitura das divergências | `PAY-10` |

**Pendente de decisão:** a retenção definitiva dos registros financeiros, exigida antes de produção (`GOV-39`).
Até lá, nada é apagado.
