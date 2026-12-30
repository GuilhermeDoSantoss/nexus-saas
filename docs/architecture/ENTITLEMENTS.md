# Planos, assinatura e consumo (`ENT-01`, `PAY-01`)

> **English summary.** The plan catalog is one global table, `plans`, with the two plans of the
> Blueprint (FREE: 5 active projects, no payment; PRO: 50, activated by a confirmed payment). It is
> the single source of the limits, of the price and of the period: the domain knows plan codes, never
> numbers, and a conformance test compares the stored catalog with the documented one. The runtime
> role reads the catalog columns under the named exception of ADR-014 and writes nothing; any other
> global table declaring a runtime read fails the build. Each organization gets a permanent, open-ended FREE baseline in
> `subscriptions` and a usage counter at zero in `usage`, both written by
> `StartFreePlanUseCase` inside the provisioning transaction. PRO costs 4990 cents of Brazilian real for
> 30 days (`GOV-38`, development and homologation only); a plan without payment has no price at all.

**Estado:** implementado, testado e **integrado na `main` em 2026-12-22 (`7adf83d`)**;
**aceito em 2026-12-23**, com a `main` em `5db4de7` e CI e CodeQL verdes. O plano e o consumo
são lidos pelas rotas do `ENT-05` (seção 3.4) e mostrados pela página `/plan` ([interface web](WEB_FRONTEND.md), seção 3.7).
O preço e o período do PRO entraram no catálogo com o `PAY-01`, em 2026-12-29 (PR 109, merge `99c8b14`).

## 1. O que existe

| Elemento | Onde | Papel |
|---|---|---|
| `PlanCode` (`FREE`, `PRO`), `Plan`, `PaidTerms` | `entitlements.domain.plan` | Códigos e regras; nenhum limite, preço ou período no código |
| `Money` | `shared.domain.money` | Valor em centavos inteiros mais a moeda. Fica no `shared` porque `entitlements` diz o preço e `payments` o cobra |
| `PlanCatalog` | `entitlements.application.port` | Leitura do catálogo |
| `SubscriptionRepository`, `UsageRepository` | `entitlements.application.port` | Escrita tenant-scoped, sempre dentro da transação da mesma organização |
| `StartFreePlanUseCase` | `entitlements.application.usecase` | Publicado para o provisionamento: lê FREE, recusa-o se exigir pagamento, cria o período base e abre o contador |
| `plans`, `subscriptions`, `usage` | Changeset `entitlements/plan-catalog-and-entitlements.sql` | Persistência com Row-Level Security |
| Preço, moeda e período em `plans` | Changeset `entitlements/plan-price-and-period.sql` | As condições de um pagamento, com constraints que recusam um plano pago sem preço e um plano grátis com preço |

## 2. Catálogo

| Plano | Projetos ativos | Exige pagamento | Preço | Período | Como começa |
|---|---|---|---|---|---|
| FREE | 5 | Não (sem cartão, sem cobrança) | Nenhum | Sem fim | Automaticamente, no provisionamento |
| PRO | 50 | Sim, confirmado | 4990 centavos, `BRL` (R$ 49,90) | 30 dias | Só com pagamento confirmado (`PAY`), um período por cobrança, sem renovação automática |

O preço e o período valem para desenvolvimento e homologação (`GOV-38`): nenhuma cobrança real está
autorizada.

**Uma fonte para os números.** Limites, preço e período existem só nas linhas de `plans`, gravadas por
migration. O domínio não tem constante de nenhum deles, e nenhum `Plan` nasce fora do catálogo, então
nenhum cliente altera o limite da própria organização, nem o que ela paga, por dado enviado. Três
barreiras evitam divergência:

1. `CHECK (code IN ('FREE', 'PRO'))` no banco e o enum `PlanCode`: um teste compara os dois conjuntos.
2. Um teste de conformidade compara as linhas gravadas com o catálogo documentado aqui.
3. A runtime não escreve no catálogo (`42501` provado para `INSERT`, `UPDATE`, `DELETE` e `TRUNCATE`).

**Plano grátis não tem preço, em vez de ter preço zero.** Um zero poderia ser cobrado por engano; a
ausência, não. `Money` recusa valor que não seja positivo, `Plan` só exige pagamento quando tem as
condições de um (`PaidTerms`), e a constraint `plans_paid_terms_complete` amarra as três colunas a
`requires_payment`: o banco recusa um plano pago sem preço, sem moeda ou sem período, e um plano grátis
com qualquer um deles, inclusive para o superusuário.

**A oferta que as telas mostram.** Nenhuma rota responde o catálogo. As telas o apresentam a partir de
`frontend/src/shared/utils/plans.js`, e a landing, que é estática, de uma cópia que um teste compara com
esse arquivo. Nada disso decide: o limite aplicado e o valor cobrado saem destas linhas, e
`PlanCatalogIntegrationTest` falha se um limite, um preço ou um período apresentado diferir do gravado
([interface web](WEB_FRONTEND.md), seção 3.7).

**Mudança futura do catálogo.** `FORCE ROW LEVEL SECURITY` vale também para o dono, e nenhuma policy
permite escrever em `plans`. Um changeset que altere o catálogo faz, na mesma transação, `NO FORCE`,
a escrita e `FORCE` de novo; como DDL é transacional, nenhuma outra sessão vê a tabela sem `FORCE`. Foi
assim que o preço entrou. A versão anterior da aplicação continua funcionando durante a troca: ela lê
as colunas que conhece pelo nome, e nenhuma delas mudou.

## 3. Acesso da runtime

| Tabela | Pode | Não pode |
|---|---|---|
| `plans` | `SELECT (code, active_project_limit, requires_payment, price_cents, currency, period_days)`, policy `FOR SELECT USING (true)` | Qualquer escrita. Exceção **nominal** do ADR-014: o verificador de tabelas globais reprova qualquer outra tabela global que declare leitura da runtime (regra `GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL`, com fixture) |
| `subscriptions` | `INSERT (tenant_id, id, plan_code)` da organização da transação e, desde o `PAY-04`, `INSERT (starts_at, ends_at, payment_id)`; desde o `ENT-02`, `SELECT (tenant_id, plan_code, status, starts_at, ends_at)`; desde o `PAY-06`, `SELECT (id, expiration_recorded_at)` e `UPDATE (expiration_recorded_at)` | Alterar plano, datas, situação ou pagamento; excluir; escolher `status`; ler `payment_id`; gravar um PRO sem pagamento ou sem fim, ou um FREE com um dos dois (`CHECK`) |
| `usage` | `INSERT (tenant_id)` da organização da transação, com zero; desde o `ENT-02`, `SELECT (tenant_id, active_projects)` e `UPDATE (active_projects, updated_at)` | Excluir; mover o contador para outra organização (`tenant_id` não é alterável); escolher o valor inicial |

A leitura do plano e do consumo para a interface (permissão `PLAN_READ_USAGE`, todos os papéis,
`GOV-25`) está na seção 3.4.

## 3.1 Reserva de quota de projetos (`ENT-02`)

`ReserveProjectSlotUseCase` é o único meio de outro módulo consumir quota de projetos. Ele entra na
transação de quem cria o projeto, trava a linha de `usage` com `FOR UPDATE` (`lock_timeout` de 5 s),
lê os períodos com os limites do catálogo, decide o plano vigente no domínio (`EffectivePlan`,
`GOV-15`) e recusa com `409 entitlements.quota_exceeded` no limite (`ProjectQuota`); havendo vaga,
incrementa o contador. Sem contador ou sem linha FREE, falha fechada. A porta é própria
(`ProjectQuotaRepository`), separada das portas de provisionamento. Detalhes, concorrência e provas
em [criação de projetos](PROJECTS.md).

## 3.2 Devolução de vaga no arquivamento (`PRJ-04`)

O arquivamento precisa da linha de `usage` antes do projeto (ordem do ADR-006), mas só sabe se
devolverá uma vaga depois de travar e conferir o projeto. Por isso `entitlements` publica dois
passos, usados na transação de quem arquiva: `LockProjectQuotaUseCase` trava o contador no início
(mesmo `FOR UPDATE` e mesmo `lock_timeout` da reserva; sem contador, falha fechada), e
`ReleaseProjectSlotUseCase` devolve exatamente uma vaga no fim, com o piso na própria instrução
(`active_projects - 1 … and active_projects > 0`). Devolver com o contador em zero é defeito de
consistência e desfaz a transação, nunca sucesso silencioso. A porta `ProjectQuotaRepository` ganhou
`removeActiveProject`. Detalhes e provas em [arquivamento de projetos](PROJECT_ARCHIVING.md).

## 3.3 Plano vigente e expiração (`ENT-04`)

O plano vigente é **calculado, não agendado** (ADR-012): PRO se existir período PRO `ACTIVE` com
`starts_at <= instante < ends_at`, senão FREE. O início conta, o fim não; período `SUSPENDED` vale
como FREE; períodos sobrepostos escolhem o que começou por último.

**De onde vem o instante (decisão D1, 2026-12-25).** Da hora do PostgreSQL, lida com
`clock_timestamp()` numa instrução própria, **depois** de obtida a trava de `usage`:

| Alternativa | Por que não |
|---|---|
| `now()` | É o início da transação: uma reserva que começou antes do fim do PRO e esperou a trava até depois dele ainda decidiria como PRO |
| `clock_timestamp()` dentro do `SELECT … FOR UPDATE` | O valor pode ser calculado antes da espera |
| Relógio da aplicação | Cada instância com o seu relógio; a decisão deixaria de ter uma única fonte de hora sob a trava |

O requisito de "relógio injetável" fica atendido pela forma equivalente aprovada: o domínio
(`EffectivePlan.at(períodos, instante)`) recebe o instante de fora e é testado com instantes
fixos; a fonte em produção é o banco. Os testes de integração tomam o instante do mesmo relógio do
banco, nunca do relógio da JVM.

**Expiração sem destruir nada.** Uma organização acima do FREE depois do PRO mantém todos os
projetos, que seguem editáveis e arquiváveis; a criação fica recusada (`409
entitlements.quota_exceeded`) enquanto `active_projects >= 5`, e cada arquivamento devolve
exatamente uma vaga. `ProjectQuota.isOverLimit()` (estritamente acima do limite) e `slotsLeft()`
(nunca negativo) descrevem essa situação para a consulta do `ENT-05`.

**Início do PRO (`PAY-04`).** `ActivateSubscriptionUseCase` é o único meio de criar um período PRO, e só quem
o usa é a confirmação de um pagamento, na transação dela e com a linha de `usage` já travada. O caso de uso
lê os períodos sob a trava e decide: com um PRO em vigor, não cria outro e responde isso a quem chamou; sem um, grava
o período que começa na hora da confirmação e termina os dias comprados depois, e registra
`subscription.activated`. O pagamento é chave única do período ([pagamentos](PAYMENTS.md), seção 3).

**Fim do PRO na auditoria (`PAY-06`, decisão D2).** Ninguém faz nada no momento em que os 30 dias acabam, então
ninguém gravaria que acabaram. Uma rotina faz isso:

| Passo | Como |
|---|---|
| 1. Onde há trabalho | `PlanExpirationJob` pergunta a cada minuto (`nexus.entitlements.expiration.interval`) a `lookup.expirations_to_record`, que devolve só as organizações, no máximo 100 por rodada |
| 2. Uma transação por organização | Um único comando marca `subscriptions.expiration_recorded_at` nos períodos que acabaram e devolve quais foram; para cada um, grava-se `subscription.expired`, com autor `SYSTEM` e o identificador do período |
| 3. Se der errado | Marca e evento são desfeitos juntos, a falha vira um `WARN` com a organização, as outras seguem, e a rodada termina como `ERROR` na métrica das rotinas. A próxima tenta de novo |

- **Várias instâncias.** Todas rodam a rotina. A segunda espera a linha que a primeira travou, reavalia a condição e não
  encontra nada: um evento só.
- **Quem compra antes de a rotina passar.** A compra faz o mesmo registro (`RecordEndedPeriodsUseCase`), na sua
  transação, logo depois de saber que não há PRO em vigor. O período novo só nasce na confirmação do pagamento, em outra
  transação e mais tarde, e por isso a trilha mostra o fim de um plano antes do início do seguinte. A exceção são os
  períodos que acabaram antes desta entrega ([ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md), item 5).
- **O atraso.** O evento sai normalmente até um minuto depois do fim. Demora mais se a aplicação esteve parada, se a outra
  rotina ocupar por muito tempo a thread que as duas dividem, ou se mais de 100 períodos acabarem no mesmo minuto.
- **O que a rotina não faz.** Não muda o plano, que já voltou ao FREE pelo cálculo acima; não toma a trava de `usage`; e
  não olha períodos interrompidos, cujo fim já está registrado. A espera por um período que outra transação segura é
  limitada a 5 s: depois disso ele fica para a rodada seguinte.
- **O que a role da aplicação ganhou.** `UPDATE` de uma coluna, `expiration_recorded_at`. Plano, datas, situação e
  pagamento de um período continuam fora do alcance dela. O banco recusa uma marca anterior ao fim do período, mas não
  confere o relógio: que o fim já chegou é decidido pelo comando que marca.

**Fim antecipado do PRO (`PAY-06`).** Quando um operador registra que o dinheiro de um pagamento foi devolvido ou
contestado, o período passa a `SUSPENDED` na mesma transação, sob a mesma trava de `usage`: a criação de projeto que
chega depois já decide pelo FREE, e a que chegou antes termina primeiro. A aplicação não tem privilégio para mudar a
situação de um período; quem muda é a role das funções do operador, que só consegue gravar esse valor
([ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md)).

## 3.4 Consulta de consumo e de assinatura (`ENT-05`)

As duas leituras que o Blueprint nomeia (BP-API-06), servidas pelo mesmo caso de uso
(`GetEntitlementSummaryUseCase`, UC-ENT-01), para que nunca discordem:

| Rota | Resposta |
|---|---|
| `GET /app/api/v1/organizations/{t}/usage` | `{plan, activeProjectLimit, activeProjects, slotsLeft, overLimit, asOf}` |
| `GET /app/api/v1/organizations/{t}/subscription` | `{plan, period: {startsAt, endsAt} \| null, asOf}`; `period` nulo no FREE |

**Quem lê:** todos os papéis (`PLAN_READ_USAGE`, decisão D3); sem preço, pagamento ou referência
do provedor. `401` sem sessão, `404 tenant.not_found` sem associação ativa, `403
tenant.suspended`. Sem cache (`no-store`).

**Como lê.** Uma transação somente leitura com **uma** instrução sobre `usage`, `subscriptions` e
`plans` (`JdbcPlanUsageReader`): um único snapshot, e `statement_timestamp()` é o instante desse
snapshot. Não toma a trava de quota: ler não entra na fila de criações e arquivamentos. O plano
vigente e o "acima do limite" saem das mesmas regras de domínio da reserva (`EffectivePlan`,
`ProjectQuota`), então a tela nunca contradiz o que uma criação faria naquele instante. Sem
contador ou sem linha FREE, falha fechada. Plano medido: 0,26 ms (laboratório).

**Duas requisições são dois instantes.** Cada resposta é consistente em si, mas um período PRO que
termina entre as duas é respondido como PRO por uma e como FREE pela outra. Quem precisa das duas
juntas compara o `plan` delas; a página do plano (`WEB-08`) faz isso e pede uma nova leitura quando
diferem ([interface web](WEB_FRONTEND.md), seção 3.7).

## 4. Decisão: o FREE como período base permanente

O ponto 7 do [modelo relacional](data/relational-model.md) deixou para o `ENT-01` como representar o
FREE. **Extensão proposta, pendente de aprovação:**

| Alternativa | Como fica | Por que sim ou não |
|---|---|---|
| **FREE como linha base permanente (adotada)** | Uma linha `FREE` sem fim por organização; cada período PRO é outra linha, limitada e ligada ao pagamento | "A organização recebe o FREE" vira um fato gravado e auditável; o plano vigente é calculado pela vigência (ADR-012): PRO ativo que cobre agora, senão FREE. Unicidade: um FREE por organização (índice único parcial) |
| Ausência de PRO significa FREE | Nenhuma linha no provisionamento | Menos uma escrita, mas "recebeu o FREE" deixa de ser verificável no banco e o provisionamento não teria o que associar |
| Uma linha `ACTIVE` por organização (índice planejado) | Troca de linha ao contratar e ao vencer | Exige um processo que reescreve a linha no vencimento; incompatível com o vencimento derivado do ADR-012 |

Consequência: o índice planejado `(tenant_id) WHERE status = 'ACTIVE'` não foi criado; a unicidade do
período PRO por pagamento é do índice `subscriptions_one_period_per_payment` (`PAY-04`).

## 5. Evidências

| Evidência | Onde |
|---|---|
| Catálogo gravado igual ao documentado; códigos do banco iguais aos do domínio; runtime lê só as colunas do catálogo e não escreve; limite, preço e período mostrados pelas telas iguais aos gravados; dez combinações incoerentes de preço recusadas pelo banco (`23514`) | `PlanCatalogIntegrationTest` (15) |
| Valor só em centavos inteiros e positivos; um centavo ou outra moeda é outro valor; nenhum tipo de ponto flutuante entra ou sai | `MoneyTest` (7) |
| FREE base e contador zero gravados uma vez; segunda base recusada pelo índice (`23505`); escrita para outra organização recusada pela policy (`42501`); repositórios recusam transação de outra organização antes do banco; runtime sem leitura, alteração ou escolha de estado | `EntitlementsPersistenceIntegrationTest` (5) |
| Ordem dentro da transação; catálogo sem FREE ou FREE pago não grava nada | `DefaultStartFreePlanUseCaseTest` (4), `PlanTest` (5) |
| Regra nominal de leitura com fixture | `GlobalTableCatalogIntegrationTest` |
| `PAY-04`: período PRO com início e fim exatos, nenhum enquanto há outro em vigor, evento da ativação com o período e nunca com o pagamento | `DefaultActivateSubscriptionUseCaseTest` |
| `PAY-04`: no banco, um período por pagamento, da mesma organização, nunca sem pagamento e nunca sem fim | `PaidPeriodPersistenceIntegrationTest` |
| `PAY-06`, fim do PRO: um evento por período, também com oito rodadas simultâneas e com quem já esperava a linha; decidido pelo relógio do momento do registro, e não do início da transação; sem esperar pela trava de quota, e com espera limitada pelo período; nada para o que está em vigor, é futuro, foi interrompido ou é o FREE; a falha da trilha desfaz a marca e a rodada seguinte grava; a outra organização não é tocada; o banco recusa uma marca anterior ao fim | `PlanExpirationIntegrationTest`, `DefaultRecordPlanExpirationUseCaseTest` |
| `PAY-06`, fim do PRO: a aplicação grava sozinha, uma falha não para as outras organizações, e cada rodada aparece na métrica das rotinas com o seu resultado | `PlanExpirationJobIntegrationTest`, `PlanExpirationJobTest` |
| `PAY-06`, fim do PRO: quem contrata de novo antes de a rotina passar deixa a trilha em ordem | `PaymentConfirmationIntegrationTest`, `DefaultCreatePaymentUseCaseTest` |
| `PAY-06`, fim do PRO: a busca lê só as organizações que devolve (100 de 100), pelo índice parcial `subscriptions_expiration_to_record` | `RuntimeQueryPlansIntegrationTest` |
| Mutações: FREE pago aceito; regra nominal removida | Reprovadas (registro no checklist) |
| `ENT-05`: FREE de organização nova (0 de 5), PRO vigente com datas e 50, plano cheio que não está acima do limite, depois do PRO 8 ativos acima do FREE, B nunca somado em A, `no-store` | `EntitlementHttpIntegrationTest` (3), `DefaultGetEntitlementSummaryUseCaseTest` (8), suíte de autorização (2 rotas × 12 chamadores) |
| `ENT-04`: PRO futuro não vale; depois do PRO, 8 projetos ficam, um é renomeado, arquivar devolve uma vaga cada, criação recusada até 4 ativos; **criação cuja transação começou antes do fim do PRO e só obteve a trava depois decide como FREE**; controle sem vencimento passa; suspensão não para o período | `PlanValidityIntegrationTest` (6), `ProjectQuotaRulesTest` (+1) |
