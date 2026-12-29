# Planos, assinatura e consumo (`ENT-01`)

> **English summary.** The plan catalog is one global table, `plans`, with the two plans of the
> Blueprint (FREE: 5 active projects, no payment; PRO: 50, activated by a confirmed payment). It is
> the single source of the limits: the domain knows plan codes, never numbers, and a conformance test
> compares the stored catalog with the documented one. The runtime role reads the catalog columns
> under the named exception of ADR-014 and writes nothing; any other global table declaring a
> runtime read fails the build. Each organization gets a permanent, open-ended FREE baseline in
> `subscriptions` and a usage counter at zero in `usage`, both written by
> `StartFreePlanUseCase` inside the provisioning transaction. Price and period of PRO are decided for
> development and homologation (`GOV-38`) but not stored yet: they come with the payments (`PAY-01`).

**Estado:** implementado, testado e **integrado na `main` em 2026-12-22 (`7adf83d`)**;
**aceito em 2026-12-23**, com a `main` em `5db4de7` e CI e CodeQL verdes. O plano e o consumo
são lidos pelas rotas do `ENT-05` (seção 3.4) e mostrados pela página `/plan` ([interface web](WEB_FRONTEND.md), seção 3.7).

## 1. O que existe

| Elemento | Onde | Papel |
|---|---|---|
| `PlanCode` (`FREE`, `PRO`), `Plan` | `entitlements.domain.plan` | Códigos e regras; nenhum limite numérico no código |
| `PlanCatalog` | `entitlements.application.port` | Leitura do catálogo |
| `SubscriptionRepository`, `UsageRepository` | `entitlements.application.port` | Escrita tenant-scoped, sempre dentro da transação da mesma organização |
| `StartFreePlanUseCase` | `entitlements.application.usecase` | Publicado para o provisionamento: lê FREE, recusa-o se exigir pagamento, cria o período base e abre o contador |
| `plans`, `subscriptions`, `usage` | Changeset `entitlements/plan-catalog-and-entitlements.sql` | Persistência com Row-Level Security |

## 2. Catálogo

| Plano | Projetos ativos | Exige pagamento | Como começa |
|---|---|---|---|
| FREE | 5 | Não (sem cartão, sem cobrança) | Automaticamente, no provisionamento |
| PRO | 50 | Sim, confirmado | Só com pagamento confirmado (`PAY`), um período por cobrança, sem renovação automática |

**Uma fonte para os números.** Os limites existem só nas linhas de `plans`, gravadas por migration.
O domínio não tem constante de limite, e nenhum `Plan` nasce fora do catálogo, então nenhum cliente
altera o limite da própria organização por dado enviado. Três barreiras evitam divergência:

1. `CHECK (code IN ('FREE', 'PRO'))` no banco e o enum `PlanCode`: um teste compara os dois conjuntos.
2. Um teste de conformidade compara as linhas gravadas com o catálogo documentado aqui.
3. A runtime não escreve no catálogo (`42501` provado para `INSERT`, `UPDATE`, `DELETE` e `TRUNCATE`).

**Preço e período ficam fora.** O modelo relacional previa `price_cents`, `currency` e
`period_days`, mas o valor e a duração do período do PRO ainda não tinham sido decididos quando o
catálogo foi criado (`GOV-04`). Gravar números inventados seria decidir em migration. As
colunas entram com o domínio de pagamentos (`PAY-01`), num changeset novo, sem alterar este. Desde 2026-12-27 há valores aprovados para
desenvolvimento e homologação (`GOV-38`: R$ 49,90 por 30 dias). As telas os apresentam a partir de
`frontend/src/shared/utils/plans.js`, e a landing, que é estática, de uma cópia que um teste compara com
esse arquivo. Eles não decidem nada: o limite aplicado continua sendo o destas linhas, e
`PlanCatalogIntegrationTest` falha se um limite apresentado diferir do gravado
([interface web](WEB_FRONTEND.md), seção 3.7).

**Mudança futura do catálogo.** `FORCE ROW LEVEL SECURITY` vale também para o dono, e nenhuma policy
permite escrever em `plans`. Um changeset que altere o catálogo faz, na mesma transação, `NO FORCE`,
a escrita e `FORCE` de novo; como DDL é transacional, nenhuma outra sessão vê a tabela sem `FORCE`.

## 3. Acesso da runtime

| Tabela | Pode | Não pode |
|---|---|---|
| `plans` | `SELECT (code, active_project_limit, requires_payment)`, policy `FOR SELECT USING (true)` | Qualquer escrita. Exceção **nominal** do ADR-014: o verificador de tabelas globais reprova qualquer outra tabela global que declare leitura da runtime (regra `GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL`, com fixture) |
| `subscriptions` | `INSERT (tenant_id, id, plan_code)` da organização da transação; desde o `ENT-02`, `SELECT (tenant_id, plan_code, status, starts_at, ends_at)` | Alterar, excluir; escolher `status` ou `starts_at`; ler `id` |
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
(nunca negativo) descrevem essa situação para a consulta do `ENT-05`. A auditoria automática do
vencimento fica para os pagamentos (decisão D2).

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

Consequência: o índice planejado `(tenant_id) WHERE status = 'ACTIVE'` não foi criado; a unicidade
do período PRO por pagamento entra com a coluna de pagamento (`PAY-02`).

## 5. Evidências

| Evidência | Onde |
|---|---|
| Catálogo gravado igual ao documentado; códigos do banco iguais aos do domínio; runtime lê só as colunas do catálogo e não escreve | `PlanCatalogIntegrationTest` (4) |
| FREE base e contador zero gravados uma vez; segunda base recusada pelo índice (`23505`); escrita para outra organização recusada pela policy (`42501`); repositórios recusam transação de outra organização antes do banco; runtime sem leitura, alteração ou escolha de estado | `EntitlementsPersistenceIntegrationTest` (5) |
| Ordem dentro da transação; catálogo sem FREE ou FREE pago não grava nada | `DefaultStartFreePlanUseCaseTest` (4), `PlanTest` (3) |
| Regra nominal de leitura com fixture | `GlobalTableCatalogIntegrationTest` |
| Mutações: FREE pago aceito; regra nominal removida | Reprovadas (registro no checklist) |
| `ENT-05`: FREE de organização nova (0 de 5), PRO vigente com datas e 50, plano cheio que não está acima do limite, depois do PRO 8 ativos acima do FREE, B nunca somado em A, `no-store` | `EntitlementHttpIntegrationTest` (3), `DefaultGetEntitlementSummaryUseCaseTest` (8), suíte de autorização (2 rotas × 12 chamadores) |
| `ENT-04`: PRO futuro não vale; depois do PRO, 8 projetos ficam, um é renomeado, arquivar devolve uma vaga cada, criação recusada até 4 ativos; **criação cuja transação começou antes do fim do PRO e só obteve a trava depois decide como FREE**; controle sem vencimento passa; suspensão não para o período | `PlanValidityIntegrationTest` (6), `ProjectQuotaRulesTest` (+1) |
