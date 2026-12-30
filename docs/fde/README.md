# Forward Deployed Engineering — artefatos de discovery e implantação

> **Summary (EN):** Index of the Forward Deployed Engineering artefacts for Nexus SaaS. Two
> fictitious organizations migrating from spreadsheets are used to show how distinct customer
> needs are translated into requirements, tenant configuration, permissions, journeys and
> acceptance tests. Nothing here was executed with a real customer.

> **Nota de simulação:** as organizações "Agência Lume Digital" e "Vértice Serviços
> Empresariais", as pessoas citadas, os sistemas internos e todos os dados são **fictícios e
> sintéticos**. Nenhum documento desta pasta descreve uma experiência com cliente real, e nenhum
> critério de sucesso, caso de UAT ou cenário de homologação foi executado até o momento.

## 1. Para que serve esta pasta

Demonstrar o trabalho de implantação junto ao cliente: entender a operação atual, traduzir dores
em requisitos rastreáveis, desenhar a solução sobre o produto, planejar onboarding, homologação e
aceite, e deixar explícito o que o produto **não** atende no P0.

## 2. Organizações simuladas

| | Agência Lume Digital | Vértice Serviços Empresariais |
|---|---|---|
| Slug | `lume-digital` | `vertice-servicos` |
| Perfil | Agência digital, ~12 pessoas + freelancers | Serviços B2B de back-office, ~30 pessoas |
| Padrão de projetos | Muitos, curtos, em paralelo | Poucos, longos, por contrato |
| Dor dominante | Confidencialidade entre clientes e prazos | Segregação de funções e rastreabilidade |
| Plano esperado | FREE → PRO em poucas semanas | PRO desde o início da operação |
| Meio de pagamento | Pix | Cartão corporativo (crédito; débito com 3DS como alternativa) |
| Integração | Nenhuma no P0 | Sistema interno fictício via API M2M (`/api/v1`), somente leitura no P0 |

## 3. Artefatos

| Documento | Pergunta que responde |
|---|---|
| [DISCOVERY_BRIEF_LUME_DIGITAL.md](DISCOVERY_BRIEF_LUME_DIGITAL.md) | Como a agência opera hoje, o que dói e o que precisa? |
| [DISCOVERY_BRIEF_VERTICE_SERVICOS.md](DISCOVERY_BRIEF_VERTICE_SERVICOS.md) | Como a empresa de serviços opera hoje, o que dói e o que precisa? |
| [STAKEHOLDER_MAP.md](STAKEHOLDER_MAP.md) | Quem decide, quem usa, quem bloqueia e como engajar cada um? |
| [REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md) | Cada necessidade vira qual capacidade, com qual prioridade e qual verificação? |
| [SOLUTION_DESIGN.md](SOLUTION_DESIGN.md) | Como o tenant de cada organização é configurado e integrado? |
| [INTEGRATION_MATRIX.md](INTEGRATION_MATRIX.md) | Quais sistemas conversam, com qual protocolo, autenticação e tratamento de falha? |
| [ONBOARDING_PLAN.md](ONBOARDING_PLAN.md) | Qual é o passo a passo até o go-live de cada organização? |
| [HOMOLOGATION_PLAN.md](HOMOLOGATION_PLAN.md) | Como a plataforma é homologada antes do aceite? |
| [UAT_PLAN.md](UAT_PLAN.md) | Quais casos o cliente executa para aceitar a solução? |

Ordem de leitura recomendada: discovery briefs → stakeholder map → rastreabilidade → solution
design → matriz de integração → onboarding → homologação → UAT.

## 4. Como os artefatos se ligam aos requisitos do produto

```mermaid
flowchart LR
    D[Discovery briefs<br/>LUME-FR / VERT-FR] --> T[Rastreabilidade<br/>necessidade → capacidade]
    T --> P[PRD e backlog<br/>docs/product]
    T --> S[Solution design<br/>configuração do tenant]
    S --> O[Onboarding]
    T --> U[UAT<br/>UAT-LUME / UAT-VERT]
    U --> H[Homologação<br/>HML]
    P --> A[Arquitetura e ADRs]
```

- Cada requisito de cliente tem identificador (`LUME-FR-NN`, `LUME-NFR-NN`, `VERT-FR-NN`,
  `VERT-NFR-NN`) e aponta para um **código de capacidade** do produto.
- Códigos de capacidade usados: `IAM` (identidade e autenticação), `ORG` (organizações e
  provisionamento), `ISO` (isolamento de tenant), `ACC` (memberships, papéis e convites), `PRJ`
  (projetos), `TSK` (tarefas), `ENT` (planos, assinaturas e quotas), `AUD` (auditoria), `WEB`
  (frontend), `PAY` (pagamentos), `API` (contratos REST e integração M2M), `OBS` (observabilidade
  e operação), `IMP` (importação CSV), `WHK` (webhooks de integração), `FLG` (feature flags).
- Requisitos funcionais e não funcionais do produto: [`../product/PRD.md`](../product/PRD.md).
- Jornadas: [`../product/USER_JOURNEYS.md`](../product/USER_JOURNEYS.md).
- Matriz de permissões: [`../product/ACCESS_CONTROL_MATRIX.md`](../product/ACCESS_CONTROL_MATRIX.md).
- Arquitetura e decisões: [`../architecture/ARCHITECTURE.md`](../architecture/ARCHITECTURE.md) e
  [`../adr/README.md`](../adr/README.md).

## 5. Premissas válidas para todos os artefatos

1. Planos: FREE com até 5 projetos ativos; PRO com até 50. Preço fictício do PRO: R$ 49,90 por 30
   dias, pagamento único antecipado, sem renovação automática (aprovado para desenvolvimento e
   homologação, `GOV-38`; sem cobrança real).
2. Somente o OWNER contrata o PRO; o plano só é ativado depois de confirmação financeira
   verificada no servidor.
3. Pagamentos ocorrem exclusivamente em **sandbox**. Nenhuma cobrança real.
4. Detalhes do PagBank (endpoints, cabeçalhos, estados, cartões de teste) foram conferidos na
   documentação oficial ([ADR-007](../adr/ADR-007-payment-integration-strategy.md)) e **não foram provados
   em sandbox**.
5. Importação CSV, webhooks de saída e feature flags são P1; SSO por tenant e ABAC são P2.
6. Critérios de sucesso são **metas**. Status de UAT e de homologação: **não executado**.

## 6. Lacunas mais relevantes encontradas no discovery

Resumo das necessidades que o P0 não cobre (detalhe e contorno em
[REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md#4-necessidades-não-atendidas-no-p0)):

| Lacuna | Organização | Impacto | Contorno no P0 |
|---|---|---|---|
| Papel financeiro que contrata o plano sem ser OWNER | Vértice | Controller depende do diretor para pagar | Checkout feito pelo OWNER com a controller presente |
| Auditor com leitura da trilha sem privilégios de ADMIN | Vértice | Segregação de funções incompleta | Consulta acompanhada por ADMIN; avaliar com ABAC (P2) |
| Importação da planilha existente | Ambas | Migração manual | Migração assistida apenas dos itens ativos |
| SSO com o provedor de identidade corporativo | Vértice | Segunda credencial para os usuários | Contas no Keycloak do Nexus |
| Alerta de atraso de tarefa (o prazo por tarefa é atendido, `GOV-13`) | Lume | Ninguém é avisado do atraso | Acompanhar as tarefas atrasadas no painel |
| Criação de tarefas pelo sistema interno: metade de VERT-FR-07, não atendida no P0 (`GOV-34`; confirmação do responsável pendente em `GOV-45`) | Vértice | Ordens de serviço continuam digitadas no Nexus | Coordenador cria a tarefa; o sistema interno consulta o estado |
| Notificação de mudança para o sistema interno | Vértice | Integração por consulta periódica | Polling pela API M2M até os webhooks P1 |
