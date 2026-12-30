# Hipóteses e métricas de produto — Nexus SaaS

> **Summary (EN):** Product hypotheses (none validated yet, each with its validation method),
> product metric definitions with formula and intended data source, and a business-fundamentals
> model outline (MRR, ARR, churn, cost per tenant). **No measured usage values exist**: the
> product has no real users; the only measurement here is the laboratory one of H13. MRR/ARR/churn
> are hypothetical because the P0 offering is a one-off period purchase without auto-renewal.

Status: **definições e hipóteses.** O produto está em desenvolvimento e não tem usuários reais. Este
documento **não contém nenhum valor medido de uso** (a única medição é a de laboratório, na H13);
metas são hipóteses e estão rotuladas como tal.

Relacionados: [Visão](PRODUCT_VISION.md) · [PRD](PRD.md) · [Jornadas](USER_JOURNEYS.md) ·
[Riscos](PRODUCT_RISKS.md)

## 1. Hipóteses de produto

Estado possível: **Não validada** · Em validação · Validada · Refutada. Todas estão **não
validadas**.

| ID | Hipótese | Como seria validada | Sinal de refutação | Estado |
|---|---|---|---|---|
| H1 | Pequenas equipes B2B sentem a gestão em planilhas como dor suficiente para adotar uma ferramenta dedicada | Entrevistas com representantes reais do segmento; taxa de ativação em um piloto | Entrevistados não citam a dor espontaneamente; baixa ativação | Não validada |
| H2 | Isolamento demonstrável entre empresas é critério de decisão para o comprador | Entrevistas; teste de mensagem na landing page | Compradores não perguntam nem valorizam o tema | Não validada |
| H3 | Um OWNER consegue criar a organização e chegar ao primeiro projeto sem ajuda na primeira sessão | Teste de usabilidade com tarefa cronometrada; métrica M1 e M4 em piloto | Abandono no onboarding; pedidos de ajuda | Não validada |
| H4 | Convites por link (sem e-mail enviado pela plataforma) são suficientes no início | Taxa de aceite de convites (M3) em piloto; feedback de quem convida | Convites não aceitos por não chegarem ao destinatário | Não validada |
| H5 | Cinco papéis cobrem as necessidades de permissão de pequenas equipes | Entrevistas e UAT com as organizações de referência; pedidos de permissão fora da matriz | Pedidos recorrentes de exceções | Não validada |
| H6 | O limite de 5 projetos ativos no FREE permite perceber valor e ainda cria motivo para o upgrade | Distribuição da utilização de quota (M6) e conversão (M7) em piloto | Quase ninguém atinge o limite, ou quem atinge abandona em vez de contratar | Não validada |
| H7 | Oferecer Pix, débito e crédito reduz o abandono do checkout frente a um único meio | Conversão de checkout (M8) por método; abandono (M10) | Um método concentra quase todos os pagamentos e os demais não alteram a conversão | Não validada |
| H8 | Preço fictício de R$ 49,90 por 30 dias é aceitável para o segmento | Pesquisa de disposição a pagar; teste de preço | Rejeição do preço em entrevistas | Não validada (valor de demonstração) |
| H9 | Contratação por período sem renovação automática é aceitável no início | Taxa de recontratação após expirar; feedback | Assinaturas expiram sem recontratação por esquecimento | Não validada |
| H10 | Bloquear apenas a criação (sem apagar dados) na expiração do PRO preserva a confiança e incentiva a recontratação | Comportamento pós-expiração em piloto | Usuários arquivam projetos em massa ou abandonam | Não validada |
| H11 | A trilha de auditoria é usada por OWNER e ADMIN | Frequência de consulta à auditoria | Tela praticamente sem acessos | Não validada |
| H12 | Integradores conseguem integrar lendo apenas o OpenAPI | Teste com um desenvolvedor externo; número de dúvidas | Necessidade de suporte para concluir a integração | Não validada |
| H13 | **Hipótese técnica de laboratório:** a aplicação sustenta 50 requisições por segundo por 10 minutos com p95 de leitura ≤ 200 ms | Teste k6 documentado (hardware, dataset, warm-up, commit) | Medição acima da meta ou taxa de erro relevante | **Validada em laboratório (2026-12-26):** p95 de leitura de 3,5 a 3,8 ms, 0 falhas ([performance](../testing/PERFORMANCE.md)); não é SLA de produção |

O que **não** conta como validação: revisão interna de produto, testes automatizados passando ou
simulações com as organizações fictícias. Validação exige dados de uso ou pesquisa com pessoas
reais do segmento.

## 2. Métricas de produto

Para cada métrica: definição, fórmula, fonte prevista e estado. **Valor atual de todas: inexistente
(não há uso real a medir).** As tabelas e os eventos de auditoria citados existem; o que falta de
instrumentação está na seção 3.

Convenção: "evento de auditoria" refere-se à trilha append-only (`audit_events`); "contador"
refere-se a métricas de negócio expostas pela aplicação (FR-OBS-03), sem tenant ID como label.

### M1 — Tempo de onboarding

| Campo | Conteúdo |
|---|---|
| Definição | Tempo entre o primeiro login de uma identidade sem organização e a criação bem-sucedida da organização |
| Fórmula | `timestamp(organization.provisioned) − timestamp(primeiro login da identidade)`; reportar mediana e p90 |
| Fonte prevista | Registro da identidade (primeiro acesso) e evento de auditoria de provisionamento |
| Valor | Não existe |
| Limitação | O primeiro login é a data em que a identidade foi registrada, gravada no primeiro acesso ([identidade global](../architecture/GLOBAL_IDENTITY.md)). O cálculo é feito a partir do banco: a aplicação não o expõe |

### M2 — Taxa de criação bem-sucedida de organização

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de tentativas de provisionamento que terminam em organização criada |
| Fórmula | `provisionamentos concluídos ÷ tentativas de provisionamento distintas (por Idempotency-Key)` |
| Fonte prevista | Contadores de provisionamento (sucesso e falha por motivo) e tabela de requisições de provisionamento |
| Valor | Não existe |
| Leitura | Separar falhas de negócio (slug em uso) de falhas técnicas |

### M3 — Taxa de aceite de convites

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de convites criados que foram aceitos dentro da validade |
| Fórmula | `convites ACCEPTED ÷ convites criados` no período; complementar com tempo mediano até o aceite |
| Fonte prevista | Tabela `invitations` (estado e datas) e eventos de auditoria de convite e aceite |
| Valor | Não existe |

### M4 — Tempo até o primeiro projeto

| Campo | Conteúdo |
|---|---|
| Definição | Tempo entre a criação da organização e a criação do seu primeiro projeto |
| Fórmula | `timestamp(primeiro project.created) − timestamp(organization.provisioned)`; mediana e p90; proporção de organizações sem nenhum projeto |
| Fonte prevista | Eventos de auditoria de provisionamento e de criação de projeto |
| Valor | Não existe |

### M5 — Adoção de tarefas

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de organizações com uso efetivo de tarefas |
| Fórmula | `organizações com ≥ 1 tarefa criada e ≥ 1 transição de estado no período ÷ organizações com ≥ 1 projeto ativo` |
| Fonte prevista | Tabela `tasks` e eventos de auditoria de tarefas; contador de tarefas concluídas |
| Valor | Não existe |

### M6 — Utilização de quota

| Campo | Conteúdo |
|---|---|
| Definição | Quanto do limite do plano cada organização utiliza |
| Fórmula | `projetos ativos ÷ limite efetivo` por organização; reportar distribuição (faixas) e proporção de organizações no limite |
| Fonte prevista | Tabelas `usage` e `subscriptions`; contador de quota rejeitada |
| Valor | Não existe |

### M7 — Conversão FREE → PRO

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de organizações FREE que ativam o PRO |
| Fórmula | `organizações com primeira assinatura PRO ativada no período ÷ organizações FREE elegíveis no início do período` |
| Fonte prevista | Tabela `subscriptions` e evento de auditoria de ativação de assinatura |
| Valor | Não existe |
| Leitura | Analisar em conjunto com M6 (conversão entre quem atingiu o limite) |

### M8 — Conversão de checkout

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de contratações iniciadas que terminam em pagamento confirmado |
| Fórmula | `pagamentos CONFIRMED ÷ pagamentos criados`, total e por método (Pix, débito, crédito) |
| Fonte prevista | Tabela `payments`; contadores de pagamentos iniciados e confirmados |
| Valor | Não existe |

### M9 — Taxa de aprovação de pagamentos

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de pagamentos com desfecho que foram aprovados |
| Fórmula | `CONFIRMED ÷ (CONFIRMED + DECLINED)`, por método |
| Fonte prevista | Tabela `payments`; contadores de pagamentos confirmados e recusados |
| Valor | Não existe |
| Limitação | Em sandbox mede apenas o comportamento dos cenários de teste, não aprovação real de emissores |

### M10 — Abandono de checkout

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de contratações iniciadas que não chegam a um pagamento confirmado por desistência ou expiração |
| Fórmula | `(pagamentos EXPIRED + CANCELED) ÷ pagamentos criados`; complementar com a proporção de visitas à área de planos (por OWNER) que não geram cobrança |
| Fonte prevista | Tabela `payments`; o funil anterior à cobrança depende de instrumentação de interface ainda não definida |
| Valor | Não existe |

### M11 — Retenção

| Campo | Conteúdo |
|---|---|
| Definição | Proporção de organizações que continuam ativas após um intervalo desde a criação |
| Fórmula | `organizações da coorte com ≥ 1 ação de negócio na semana N ÷ organizações da coorte` (coortes por semana de criação) |
| Fonte prevista | Eventos de auditoria (ações de negócio por tenant ao longo do tempo) |
| Valor | Não existe |
| Limitação | Sem usuários reais não há retenção a medir; em laboratório só é possível validar o cálculo com dados sintéticos |

### Métricas de guarda (guardrails)

| Métrica | Definição | Valor esperado | Fonte prevista |
|---|---|---|---|
| Incidentes de acesso cruzado | Leituras ou escritas entre tenants | Zero, sempre | Suíte adversarial de isolamento; auditoria |
| Ativações de PRO sem pagamento confirmado | Assinaturas PRO sem cobrança `CONFIRMED` associada | Zero, sempre | Consulta cruzada `subscriptions` × `payments` |
| Cobranças duplicadas | Mais de uma cobrança confirmada para o mesmo período de uma organização | Zero, sempre | Tabela `payments` |
| Organizações sem OWNER | Organizações ativas com zero OWNERs | Zero, sempre | Tabela `memberships` |

## 3. Instrumentação necessária

| Necessidade | Situação |
|---|---|
| Eventos de auditoria com tenant, ator, ação, recurso e data | Existe (FR-AUD-01; [auditoria](../architecture/AUDIT.md)) |
| Contadores de negócio sem labels de alta cardinalidade | Existe (FR-OBS-03): `nexus_audit_events_total`, por ação, e `nexus_http_problems_total`, por motivo de recusa ([observabilidade](../operations/OBSERVABILITY.md)) |
| Registro do primeiro acesso de cada identidade | Existe: a identidade é registrada no primeiro login, com a data (`IAM-04`) |
| Funil de interface anterior à criação da cobrança | Não previsto no P0; exigiria instrumentação de frontend |
| Consultas analíticas por coorte | Não previsto no P0; cálculo manual a partir do banco em laboratório |

Métricas por organização são calculadas a partir do banco (com o devido controle de acesso), não
a partir de labels de métricas técnicas, para evitar alta cardinalidade.

## 4. Business fundamentals — esboço de modelo

**Aviso:** o modelo abaixo é apenas estrutural. Não há clientes, receita nem custos medidos.
Qualquer número que venha a preencher este modelo será **hipotético** e deverá ser rotulado assim.

### 4.1 Por que MRR, ARR e churn são hipotéticos

A oferta do P0 é a compra de um período de 30 dias, paga uma vez, **sem renovação automática**.
Logo:

- não existe receita recorrente contratada; existe receita por período comprado;
- "churn" só pode ser entendido como **não recontratação** após o fim do período;
- MRR e ARR só fazem sentido em um **cenário simulado** em que se assume uma taxa de recontratação.

### 4.2 Definições para o cenário simulado

| Indicador | Definição no cenário simulado | Fórmula |
|---|---|---|
| Receita do período | Soma dos pagamentos confirmados no mês | `Σ valor dos pagamentos CONFIRMED no mês` |
| MRR (hipotético) | Receita mensal assumindo recontratação | `organizações com PRO vigente × preço mensal do PRO` |
| ARR (hipotético) | Anualização do MRR | `MRR × 12` |
| Taxa de recontratação | Organizações que compram novo período em até X dias após expirar | `recontratações ÷ assinaturas expiradas` |
| Churn (hipotético) | Complemento da recontratação | `1 − taxa de recontratação` |
| Receita por organização | Receita média por organização pagante | `receita do período ÷ organizações pagantes` |
| Custo de processamento | Tarifas do provedor por transação, por método | `Σ (tarifa do método × transações)`; **tarifas a obter na documentação/contrato do provedor, não assumidas aqui** |
| Custo de infraestrutura | Computação, banco, identidade, observabilidade | Preço de lista do ambiente de referência; **não provisionado** |
| Custo por tenant | Parcela de infraestrutura e processamento por organização | `(custo de infraestrutura + custo de processamento) ÷ organizações ativas` |
| Margem (hipotética) | Receita menos custos diretos | `(receita − custo de infraestrutura − custo de processamento) ÷ receita` |

### 4.3 Variáveis de entrada do modelo (todas a definir)

| Variável | Origem pretendida | Valor |
|---|---|---|
| Preço do PRO | Catálogo (R$ 49,90 por 30 dias) | Fictício, aprovado para homologação (`GOV-38`); não validado com clientes |
| Número de organizações | Cenários (pessimista, base, otimista) | A definir como cenário |
| Conversão FREE → PRO | Métrica M7 ou premissa de cenário | Não medido |
| Taxa de recontratação | Premissa de cenário | Não medido |
| Tarifas por método de pagamento | Provedor | Não levantado |
| Custo mensal de infraestrutura | Estimativa do ambiente de referência | Não levantado |

O modelo de custos completo (Cost Model) é um entregável posterior de documentação de produto; lá
os cenários serão preenchidos e identificados como projeções, nunca como receita real.

## 5. Regras de uso deste documento

1. Nenhuma meta vira "resultado" sem execução real e evidência registrada.
2. Toda medição registra ambiente, data, versão do código e conjunto de dados.
3. Dados gerados com as organizações fictícias servem para validar cálculo e instrumentação, não
   comportamento de mercado.
4. Uma hipótese só muda de estado com a evidência descrita na coluna "Como seria validada".
