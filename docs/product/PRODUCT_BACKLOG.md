# Product Backlog — Nexus SaaS

> **Summary (EN):** Backlog grouped by business capability with priority (P0/P1/P2), value, risk,
> effort (S/M/L) and dependencies, plus the prioritisation rationale and the recommended delivery
> order. Dates quoted are indicative windows given by the project owner, not commitments. Effort
> is a relative estimate, not a measurement. What is implemented is recorded in the project
> checklist, not here.

Status: **proposta inicial.** O estado de execução, as evidências e os testes de cada microtarefa
ficam em [`docs/PROJECT_CHECKLIST.md`](../PROJECT_CHECKLIST.md); este backlog responde "o quê" e
"em que ordem", do ponto de vista de produto.

Relacionados: [PRD](PRD.md) · [Visão](PRODUCT_VISION.md) · [Riscos](PRODUCT_RISKS.md) ·
[Arquitetura](../architecture/ARCHITECTURE.md) · [ADRs](../adr/README.md)

## 1. Como ler

| Coluna | Significado |
|---|---|
| Prioridade | `P0`, `P1`, `P2` — exclusivamente prioridade de produto |
| Valor | Contribuição para a proposta de valor: Alto, Médio, Baixo |
| Risco | Risco de errar (segurança, dinheiro, consistência) ou incerteza de execução: Alto, Médio, Baixo |
| Esforço | Estimativa relativa: S (pequeno), M (médio), L (grande). Não é medição |
| Depende de | Itens ou capacidades que precisam estar aprovados antes |

Os itens deste backlog usam sufixo de letra (`FND-A`, `PAY-B`) e representam **blocos de valor**.
As microtarefas de engenharia usam sufixo numérico (`FND-01`, `PAY-03`) e estão em
[`../PROJECT_CHECKLIST.md`](../PROJECT_CHECKLIST.md) e [`../DELIVERY_PLAN.md`](../DELIVERY_PLAN.md).
Um bloco de valor é entregue por uma ou mais microtarefas da mesma capacidade.

## 2. Racional de priorização

Critérios, nesta ordem:

1. **Risco estrutural primeiro.** O que, se errado, compromete tudo (isolamento, autorização,
   consistência financeira) é feito cedo, quando corrigir é barato.
2. **Dependência.** Nada é iniciado antes do que o sustenta (ver seção 6).
3. **Valor para a jornada principal.** Onboarding → equipe → projetos → limite → upgrade.
4. **Esforço.** Entre itens equivalentes, o menor primeiro, para obter retorno e evidência cedo.
5. **Reversibilidade.** Decisões difíceis de desfazer (modelo de dados, modelo de permissões)
   exigem aprovação antes da implementação.

Consequências práticas:

- Tenant Isolation tem prioridade sobre qualquer funcionalidade visível, apesar de não aparecer
  para o usuário.
- O frontend acompanha as capacidades de backend, mas a aprovação de cada capacidade é dada pelos
  testes de backend; a interface nunca é a única barreira.
- Payment Processing fica depois de Plans & Quotas e de Audit Trail porque depende de ambos e
  concentra a maior incerteza externa (contrato do provedor validado só em documentação; as
  provas em sandbox continuam pendentes).
- Capacidades P1 só começam após aprovação dos requisitos críticos do P0.

## 3. Backlog P0

### 3.1 Engineering Foundation (sustenta todas as capacidades)

| Item | Descrição | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| FND-A | Build reproduzível, estrutura modular, verificação arquitetural, formatação | Alto (habilitador) | Médio | M | Decisão sobre a baseline de versões |
| FND-B | Conjunto core do Compose (aplicação, PostgreSQL, Keycloak) executável em 4 GB | Alto | Médio | M | FND-A |
| FND-C | Pipeline com gates e scanners | Alto | Baixo | M | FND-A |
| FND-D | Health checks, métricas e logs estruturados básicos (FR-OBS-01, 02, 04) | Médio | Baixo | S | FND-A |

### 3.2 IAM — Identity and Access Management

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| IAM-A | Realm reproduzível, clients e usuários sintéticos (FR-IAM-10) | Alto | Médio | M | FND-B |
| IAM-B | Login pelo BFF, sessão segura, logout, proteção CSRF e de fixação (FR-IAM-01..06) | Alto | Alto | M | IAM-A |
| IAM-C | API de integração com JWT validado e scopes (FR-IAM-07, 08) | Médio | Alto | M | IAM-A |
| IAM-D | Vínculo de service principal com tenant (FR-IAM-09) | Médio | Alto | S | IAM-C, ISO |

### 3.3 ORG — Organizations & Tenant Provisioning

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| ORG-A | Provisionamento atômico com idempotência e slug único (FR-ORG-01..03, 07) | Alto | Alto | M | IAM-B |
| ORG-B | Listar minhas organizações; identidade em várias organizações (FR-ORG-04) | Alto | Médio | S | ORG-A |
| ORG-C | Ciclo de vida ACTIVE/SUSPENDED (FR-ORG-05) | Médio | Médio | S | ORG-A |
| ORG-D | Configurações permitidas (FR-ORG-06) | Baixo | Baixo | S | ORG-A, ACC |

### 3.4 ISO — Tenant Isolation

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| ISO-A | Resolução e validação do contexto de tenant (FR-ISO-01, 08) | Alto | Alto | M | ORG-A |
| ISO-B | RLS forçada, políticas de leitura e escrita, contexto transacional, fail-closed (FR-ISO-02..04) | Alto | Alto | L | ORG-A |
| ISO-C | Roles de banco segregadas e integridade referencial por tenant (FR-ISO-05, 06) | Alto | Alto | M | ISO-B |
| ISO-D | Lookups restritos anteriores ao contexto (FR-ISO-07) | Alto | Alto | M | ISO-B |
| ISO-E | Suíte adversarial de isolamento em PostgreSQL real (NFR-SEC-01) | Alto | Alto | M | ISO-B, ISO-C, ISO-D |

### 3.5 ACC — Memberships, Roles & Invitations

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| ACC-A | Matriz centralizada deny-by-default (FR-ACC-01), conforme a [matriz](ACCESS_CONTROL_MATRIX.md), decidida (`GOV-16`, `GOV-25`) | Alto | Alto | M | ISO-A |
| ACC-B | Listagem de membros (FR-ACC-02) | Médio | Baixo | S | ACC-A |
| ACC-C | Convites: criação, aceite, revogação, concorrência (FR-ACC-03..07, 12) | Alto | Alto | L | ACC-A, ISO-D |
| ACC-D | Alteração de papel, remoção, último OWNER, anti-escalada (FR-ACC-08..11) | Alto | Alto | M | ACC-A |

### 3.6 ENT — Plans, Subscriptions & Quotas

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| ENT-A | Catálogo FREE/PRO e atribuição do FREE no provisionamento (FR-ENT-01, 02); preço fictício decidido (`GOV-38`) | Alto | Médio | S | ORG-A |
| ENT-B | Quota atômica e rejeição explícita (FR-ENT-03, 04), com teste de concorrência | Alto | Alto | M | ENT-A, ISO-B |
| ENT-C | Consulta de plano, limite, consumo e validade (FR-ENT-05) | Médio | Baixo | S | ENT-A |
| ENT-D | Expiração do PRO preservando dados (FR-ENT-07, 08) | Médio | Médio | M | ENT-A, PAY |

### 3.7 PRJ — Project Management

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| PRJ-A | Criação com quota e atribuição automática de quem cria (FR-PRJ-01, 02) | Alto | Alto | M | ACC-A, ENT-B |
| PRJ-B | Listagem por cursor e consulta com visibilidade por papel (FR-PRJ-03, 04) | Alto | Médio | M | PRJ-A |
| PRJ-C | Atualização com ETag/If-Match (FR-PRJ-05) | Médio | Médio | S | PRJ-A |
| PRJ-D | Atribuição de membros (FR-PRJ-06) | Alto | Médio | S | PRJ-A, ACC-B |
| PRJ-E | Arquivamento liberando quota; restrições de projeto arquivado (FR-PRJ-07, 08) | Médio | Médio | S | PRJ-A, ENT-B |
| PRJ-F | Histórico básico (FR-PRJ-09) — **ainda não implementado**, microtarefa `PRJ-06` | Baixo | Baixo | S | AUD-A |

### 3.8 TSK — Task Management

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| TSK-A | Criação, listagem e consulta (FR-TSK-01, 02) | Alto | Baixo | M | PRJ-A |
| TSK-B | Máquina de estados (FR-TSK-05), conforme as [regras](DOMAIN_RULES.md), decididas (`GOV-05`) | Alto | Médio | S | TSK-A |
| TSK-C | Atribuição de responsável e atualização com ETag (FR-TSK-03, 04) | Alto | Médio | M | TSK-A, PRJ-D |
| TSK-D | Restrições do MEMBER e de projeto arquivado (FR-TSK-06, 07) | Médio | Alto | S | TSK-C |

### 3.9 AUD — Audit Trail

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| AUD-A | Registro append-only, imutável, sem dados sensíveis (FR-AUD-01, 03, 04) | Alto | Médio | M | ISO-B |
| AUD-B | Consulta paginada e autorizada (FR-AUD-02) | Médio | Baixo | S | AUD-A, ACC-A |

O registro de auditoria é introduzido cedo (junto ao provisionamento) e consumido por todas as
capacidades seguintes.

### 3.10 PAY — Payment Processing

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| PAY-0 | **Verificação do contrato do provedor na documentação oficial** (estados, autenticidade de notificações, idempotência, 3DS, sandbox) e confirmação da conta sandbox | Alto (habilitador) | Alto | S | Acesso à documentação e à conta |
| PAY-A | Domínio de pagamentos, máquina de estados, porta `PaymentGateway`, adapter simulado (FR-PAY-01..03, 18) | Alto | Alto | M | ENT-A, AUD-A, PAY-0 |
| PAY-B | Idempotência persistida e prevenção de cobrança duplicada (FR-PAY-08, 09) | Alto | Alto | M | PAY-A |
| PAY-C | Pix ponta a ponta (FR-PAY-04, 10, 17) | Alto | Alto | M | PAY-B |
| PAY-D | Crédito à vista (FR-PAY-06, 07) | Alto | Alto | M | PAY-B |
| PAY-E | Débito com 3DS (FR-PAY-05, 07) | Alto | Alto | L | PAY-D |
| PAY-F | Notificações financeiras autenticadas e confirmação por consulta (FR-PAY-12..14) | Alto | Alto | M | PAY-A |
| PAY-G | Ativação única e transacional do PRO (FR-PAY-15, FR-ENT-06) | Alto | Alto | M | PAY-F, ENT-A |
| PAY-H | Reconciliação de resultado desconhecido (FR-PAY-16) | Alto | Alto | M | PAY-F |
| PAY-I | Histórico de pagamentos (FR-PAY-11) | Médio | Baixo | S | PAY-A |
| PAY-J | Homologação em sandbox dos três meios, separada das suítes normais | Alto | Alto | M | PAY-C, PAY-D, PAY-E, PAY-G |

Ordem interna recomendada: Pix (menor superfície de dados sensíveis) → crédito → débito com 3DS
(maior incerteza).

### 3.11 API — REST Standards & Contracts

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| API-A | Problem Details, códigos HTTP, correlation ID (FR-API-02, 03) | Alto | Médio | S | FND-A |
| API-B | Paginação por cursor (FR-API-04) | Médio | Médio | S | PRJ-B |
| API-C | ETag/If-Match e Idempotency-Key como contrato padrão (FR-API-05) | Alto | Médio | S | ORG-A, PRJ-C |
| API-D | OpenAPI 3.1 fiel ao comportamento, com verificação automática (FR-API-06) | Alto | Médio | M | Primeiros endpoints |
| API-E | Paridade BFF × API de integração (FR-API-01); no P0, só leitura (`GOV-34`) | Médio | Médio | M | IAM-C, PRJ, TSK |

Aplicada desde o primeiro endpoint; a consistência é revalidada ao integrar as jornadas.

### 3.12 WEB — Web Frontend

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| WEB-A | Estrutura, componentes compartilhados, cliente do BFF com CSRF, CSP (FR-WEB-10, 11) | Alto | Médio | M | IAM-B, API-A |
| WEB-B | Landing, apresentação, login e onboarding (FR-WEB-01, 02) | Alto | Baixo | M | WEB-A, ORG-A |
| WEB-C | Dashboard e seletor de organização (FR-WEB-03, 04) | Alto | Médio | M | WEB-A, ORG-B, ENT-C |
| WEB-D | Membros e convites (FR-WEB-05) | Alto | Baixo | M | ACC-C, ACC-D |
| WEB-E | Projetos, detalhes e tarefas (FR-WEB-06) | Alto | Médio | L | PRJ, TSK |
| WEB-F | Planos, consumo e limites (FR-WEB-07) | Alto | Baixo | S | ENT-C |
| WEB-G | Checkout, acompanhamento e histórico (FR-WEB-08) | Alto | Alto | L | PAY-C, PAY-D, PAY-E |
| WEB-H | Auditoria e configurações (FR-WEB-09) | Médio | Baixo | S | AUD-B, ORG-D |
| WEB-I | Testes de interface desktop e mobile das jornadas (NFR-UX-01) | Alto | Médio | M | Telas correspondentes |

### 3.13 OBS — Observability & Operations (básico)

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| OBS-A | Métricas de negócio (FR-OBS-03) | Médio | Baixo | S | Capacidades correspondentes |
| OBS-B | Runbooks P0 (FR-OBS-05) | Médio | Médio | M | ISO, PAY |
| OBS-C | Pipeline de telemetria, dashboards do P0 e tracing (FR-OBS-06) | Médio | Baixo | M | OBS-A |

### 3.14 Homologação do núcleo P0

| Item | Descrição | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| VAL-A | Jornadas ponta a ponta com duas organizações (criação, convites, projetos, tarefas, troca de contexto, acesso cruzado negado, revogação, limite FREE, contratação nos três meios, ETag, auditoria) | Alto | Alto | L | Todas as capacidades P0 |
| VAL-B | Medição de desempenho com k6 contra a hipótese de laboratório (NFR-PERF-01) | Médio | Médio | M | VAL-A |
| VAL-C | Backup e restore reais com RLS validada e RTO/RPO medidos (NFR-REL-04) | Alto | Médio | M | ISO, dados de VAL-A |
| VAL-D | UAT simulada com as organizações fictícias Lume Digital e Vértice Serviços | Médio | Baixo | M | VAL-A |

## 4. Backlog P1

Não iniciar antes da aprovação dos requisitos críticos do P0.

| Item | Requisitos | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| MSG-A | Outbox transacional e relay com confirmação do broker (FR-MSG-01, 02) | Alto | Alto | L | P0 aprovado |
| MSG-B | Consumers idempotentes, DLQ e replay autorizado (FR-MSG-03, 04) | Alto | Alto | L | MSG-A |
| CCH-A | Cache de leitura tenant-scoped com fallback e métricas (FR-CCH-01..04) | Médio | Alto | M | P0 aprovado; justificativa por medição |
| IMP-A | Importação CSV com dry-run, quota e relatório seguro (FR-IMP-01..04) | Médio | Médio | L | PRJ, TSK, ENT; MSG-A se assíncrona |
| WHK-A | Webhooks de integração assinados, com proteção SSRF, retry e DLQ (FR-WHK-01..03) | Médio | Alto | L | MSG-B |
| FLG-A | Feature flags por organização, auditadas (FR-FLG-01, 02) | Baixo | Médio | M | AUD |
| OBS-D | Painéis de Redis, RabbitMQ, backlog e DLQ (FR-OBS-07) | Médio | Baixo | S | OBS-C, MSG-A |
| ENT-E | Tratamento implementado de estorno, cancelamento e chargeback | Alto | Alto | M | PAY aprovado — **bloqueia prontidão para produção** |

Ordem recomendada: MSG-A → MSG-B → WHK-A / IMP-A → FLG-A; CCH-A somente se a medição do P0
indicar necessidade; ENT-E antes de qualquer discussão de uso real.

## 5. Backlog P2

Cada item exige ADR específico, critérios de aceite e experimento isolado.

| Item | Requisito | Valor | Risco | Esforço | Depende de |
|---|---|---|---|---|---|
| ENX-A | SSO por tenant (FR-ENX-01) | Médio | Alto | L | IAM estável; ADR |
| ENX-B | ABAC avançado (FR-ENX-02) | Baixo | Alto | L | Necessidade real demonstrada; ADR |
| ENX-C | Armazenamento S3 com isolamento por tenant (FR-ENX-03) | Médio | Médio | M | ADR; autorização para recursos faturáveis |
| ENX-D | Terraform (FR-ENX-04) | Baixo | Médio | M | ADR; sem provisionamento faturável sem autorização |
| ENX-E | Experimento Kubernetes (FR-ENX-05) | Baixo | Médio | M | ADR |

## 6. Ordem de entrega recomendada (P0)

```mermaid
flowchart LR
    FND[Engineering Foundation] --> IAM[Identity and Access Management]
    IAM --> ORG[Tenant Provisioning]
    ORG --> ISO[Tenant Isolation]
    ISO --> ACC[Memberships, Roles & Invitations]
    ORG --> ENT[Plans & Quotas]
    ISO --> AUD[Audit Trail]
    ACC --> PRJ[Project Management]
    ENT --> PRJ
    PRJ --> TSK[Task Management]
    ENT --> PAY[Payment Processing]
    AUD --> PAY
    TSK --> WEB[Web Frontend completo]
    PAY --> WEB
    WEB --> VAL[Homologação do núcleo P0]
```

O frontend é construído de forma incremental junto a cada capacidade; o nó "Web Frontend
completo" representa o fechamento das telas e dos testes de interface.

## 7. Janelas indicativas

Janelas do Blueprint v3.1, que as define como "metas condicionadas a gates": **metas
indicativas, não compromissos**. A qualidade tem prioridade sobre a data.

| Janela indicativa | Conteúdo |
|---|---|
| 21–24 dez 2026 | Discovery, PRD, ADRs, bootstrap, schema e Keycloak |
| 25–29 dez 2026 | Tenant resolver, RLS, RBAC, convites e testes adversariais |
| 30 dez 2026–4 jan 2027 | Projetos e tarefas, quotas, auditoria, interface e checkout PRO |
| 5–8 jan 2027 | E2E, performance (k6), restore, piloto e runbooks |
| 9–10 jan 2027 | Release, estudo de caso, vídeo e publicação no LinkedIn |

**Avaliação crítica:** a terceira janela concentra projetos, tarefas, quotas, auditoria, toda a
interface e o checkout com três meios em seis dias. O escopo P0 completo é grande para o
intervalo e a capacidade de pagamentos carrega incerteza externa (contrato e sandbox do
provedor). Recomendação: manter a ordem de dependências, medir o progresso por
capacidade aprovada e replanejar datas em vez de reduzir testes (risco R-04 em
[Riscos](PRODUCT_RISKS.md)).

## 8. Decisões que destravam o backlog

| Decisão | Destrava | Documento |
|---|---|---|
| Divergências com o Blueprint v3.1 (`GOV-15`, `GOV-16`) — **decididas em 2026-12-20** | ENT-A, ACC-A | [Rastreabilidade](../BLUEPRINT_TRACEABILITY.md) |
| Dados do pagador (`GOV-19`) e política de conteúdo do checkout (`GOV-20`) — **decididas em 2026-12-20**; lista de origens do provedor a validar em sandbox | PAY-C, PAY-D, PAY-E, WEB-G | [ADR-007](../adr/ADR-007-payment-integration-strategy.md), seções 10 e 11 |
| Baseline de versões da stack | FND-A | ADR de baseline |
| Matriz de permissões — **decidida (`GOV-16`, 2026-12-20; `GOV-25`, 2026-12-22)** | ACC-A e tudo que depende de autorização | [Matriz](ACCESS_CONTROL_MATRIX.md) |
| Máquinas de estado — **tarefas decididas em 2026-12-25 (`GOV-05`); estados de pagamento aprovados em 2026-12-27** | TSK-B, PAY-A | [Regras de domínio](DOMAIN_RULES.md) |
| Preço e período fictícios do PRO — **decididos em 2026-12-27 (`GOV-38`)** | ENT-A, PAY-A | [Regras de domínio](DOMAIN_RULES.md) |
| Conta sandbox (**pendente**) e leitura da documentação do provedor (**feita em 2026-12-20, reconferida em 2026-12-29**) | PAY-0 em diante | [ADR-007](../adr/ADR-007-payment-integration-strategy.md) |
