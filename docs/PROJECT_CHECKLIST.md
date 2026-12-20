# Checklist do projeto

> **Summary (EN):** Single source of truth for project status: capabilities, microtasks,
> acceptance criteria, dependencies, risks, executed tests, evidence and open decisions. Updated
> in every delivery. As of the last update there is no application code in the repository.

**Última atualização:** 2026-12-20 · **Estado do repositório:** somente documentação e governança;
nenhum código de aplicação, build ou pipeline.

Ordem e recorte de PRs: [`DELIVERY_PLAN.md`](DELIVERY_PLAN.md) · Requisitos:
[`product/PRD.md`](product/PRD.md) · Decisões: [`adr/README.md`](adr/README.md).

## Legenda de status

| Status | Significado |
|---|---|
| `Pendente` | Não iniciado |
| `Em andamento` | Iniciado, Definition of Done não demonstrada |
| `Entregue para revisão` | Produzido e verificado pelo autor; aguarda aceite do responsável |
| `Concluído` | Definition of Done demonstrada e aceita |
| `Aguardando decisão` | Depende de decisão do responsável pelo projeto |
| `Bloqueado` | Depende de fator externo identificado |

Um item só passa a `Concluído` com evidência registrada na coluna correspondente. "Teste
escrito" não é evidência; "teste executado, com resultado" é.

## Decisões abertas

| ID | Decisão | Recomendação | Impacto se não decidir | Status |
|---|---|---|---|---|
| GOV-01 | Disponibilizar o **Blueprint v3.1** no repositório (ex.: `docs/blueprint/`) e conciliá-lo com esta documentação | Versionar o arquivo; revisar ADRs, PRD e checklist contra ele | Requisitos e decisões podem divergir da referência normativa | `Bloqueado` — arquivo não recebido |
| GOV-02 | Patch do Spring Boot: 4.1.3 ou 4.1.4 | 4.1.4 ([ADR-000](adr/ADR-000-version-baseline.md)) | Bloqueia `FND-01` | `Aguardando decisão` |
| GOV-03 | Pacote base Java (`<base>.nexus`) | `io.github.<usuário-github>.nexus`, por não depender de domínio registrado | Bloqueia `FND-02` | `Aguardando decisão` |
| GOV-04 | Preço e período fictícios do PRO | R$ 49,90 por 30 dias, pagamento único, sem renovação automática | Bloqueia `ENT-01` e `PAY-01` | `Aguardando decisão` |
| GOV-05 | Matriz RBAC, máquina de estados de tarefas e de pagamentos | Propostas em [`product/ACCESS_CONTROL_MATRIX.md`](product/ACCESS_CONTROL_MATRIX.md), [`product/DOMAIN_RULES.md`](product/DOMAIN_RULES.md) e [ADR-005](adr/ADR-005-contextual-rbac.md) | Bloqueia `ACC-01`, `TSK-01`, `PAY-01` | `Aguardando decisão` |
| GOV-11 | Aceite dos ADRs 001 a 012 | Aceitar ou devolver com ajustes, um a um | Implementação sem decisão registrada | `Aguardando decisão` |
| GOV-12 | Prazo × escopo do P0 | Manter o escopo e tratar as datas como metas ([plano](DELIVERY_PLAN.md#4-caminho-crítico-e-riscos-de-prazo)) | Pressão de prazo sobre os gates de qualidade | `Aguardando decisão` |
| GOV-13 | Lacunas de produto encontradas no discovery simulado: prazo por tarefa (`due_date`), papel financeiro, auditor somente leitura | Avaliar no backlog; prazo por tarefa é candidato a P0 | Jornada da agência fictícia fica com contorno manual | `Aguardando decisão` |
| GOV-14 | Regras de nova contratação com PRO vigente e de reativação de projeto arquivado | Propostas no [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md) | Bloqueia `ENT-04` | `Aguardando decisão` |

## Pendências e bloqueios externos

| ID | Pendência | Necessário para | Dono |
|---|---|---|---|
| EXT-01 | Blueprint v3.1 não anexado | Conciliação normativa (`GOV-01`) | Responsável pelo projeto |
| EXT-02 | Documentação oficial do PagBank inacessível pela rede da sessão de trabalho | `PAY-00` | Liberação de rede ou envio do material |
| EXT-03 | Conta e token de sandbox do PagBank | `PAY-07` a `PAY-11` | Responsável pelo projeto (por variável de ambiente, nunca no repositório) |
| EXT-04 | URL pública temporária para receber notificações do sandbox | `PAY-05`, `PAY-11` | A definir |
| EXT-05 | `docs.spring.io`, `spring.io`, `keycloak.org` e `quay.io` inacessíveis pela rede da sessão | Leitura de release notes e documentação de referência | Liberação de rede |
| EXT-06 | Proteção da branch principal e segredos do GitHub Actions | `FND-08`, `FND-09` | Responsável pelo repositório |

## Restrições permanentes

- Sem microsserviços no P0; sem JPA/Hibernate ORM, MongoDB, Kafka, Undertow, React, Angular, Vue
  ou TypeScript.
- Sem JWT em `localStorage`/`sessionStorage`; Redis nunca é autoridade.
- Sem imagens `latest`, versões `SNAPSHOT` ou dinâmicas.
- Sem cobrança real, operação em produção ou recurso faturável sem autorização explícita.
- Máquina de desenvolvimento de referência com 4 GB de RAM.
- Sem rótulos de trabalho por ordem cronológica numerada; `P0`/`P1`/`P2` apenas como prioridade.
- Dados sintéticos e empresas fictícias; nada é apresentado como experiência com cliente real.

## Microtarefas por capacidade

### Governance & Discovery (`GOV`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| GOV-06 | Instruções permanentes e diretrizes | `CLAUDE.md` e 12 arquivos em `.junie/`; tabela de consulta por tipo de trabalho | — | `Entregue para revisão` | Arquivos no repositório; verificação de nomenclatura executada |
| GOV-07 | Documentação de produto | Visão, personas, PRD, jornadas, casos de uso, hipóteses e métricas, backlog, riscos | — | `Entregue para revisão` | [`docs/product/`](product/) |
| GOV-08 | Discovery de cliente (simulado) | Duas organizações fictícias: briefs, stakeholders, requisitos, onboarding, homologação, UAT | — | `Entregue para revisão` | [`docs/fde/`](fde/README.md) |
| GOV-09 | Arquitetura inicial e ADRs | Visão de arquitetura, C4, sequências, modelos de dados, ADR-000 a ADR-012 | — | `Entregue para revisão` | [`docs/architecture/`](architecture/ARCHITECTURE.md), [`docs/adr/`](adr/README.md); diagramas Mermaid validados por parser |
| GOV-10 | Estratégias e plano | Testes, segurança, modelo de ameaças, CI/CD, plano de PRs | — | `Entregue para revisão` | [`testing/`](testing/TEST_STRATEGY.md), [`security/`](security/SECURITY_STRATEGY.md), [`operations/`](operations/CI_CD_STRATEGY.md), [`DELIVERY_PLAN.md`](DELIVERY_PLAN.md) |

### Engineering Foundation (`FND`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| FND-01 | Build: Gradle Wrapper, Kotlin DSL, Version Catalog, Dependency Locking, toolchain Java 21, Spotless, `versions.lock` | `./gradlew clean check` executa; lockfiles gerados; formatação verificada; `STACK.md` atualizado com o build real | GOV-02, GOV-03 | `Pendente` | — |
| FND-02 | Aplicação mínima e esqueleto dos módulos | Contexto Spring sobe; health responde; pacotes dos módulos criados | FND-01 | `Pendente` | — |
| FND-03 | Regras ArchUnit | Domínio puro, direção de camadas, fronteiras de módulos, ausência de ciclos, dependências proibidas; uma violação proposital falha o build | FND-02 | `Pendente` | — |
| FND-04 | PostgreSQL, roles, Liquibase, HikariCP e anotações de teste | Roles `nexus_migrator`, `nexus_app`, `nexus_lookup`; migrations com a role correta; runtime conecta como `nexus_app`; teste com PostgreSQL real | FND-02 | `Pendente` | — |
| FND-06 | Dockerfile multi-stage e Compose `core` | Imagem não-root; healthchecks; limites de memória; digests fixados; `.env.example` sem segredos; containers inicializam | FND-04 | `Pendente` | — |
| FND-07 | Higiene do repositório | `.gitignore`, `SECURITY.md`, `.editorconfig`, README inicial | — | `Em andamento` | `.gitignore` e README inicial criados; `SECURITY.md` pendente |
| FND-08 | Pipeline de PR | Build, testes, ArchUnit, formatação e nomenclatura como gates; execução real conferida | FND-03, FND-04 | `Pendente` | — |
| FND-09 | Scanners e SBOM | CodeQL, Gitleaks, Trivy e CycloneDX executando; achados triados | FND-08 | `Pendente` | — |

### REST Standards & Contracts (`API`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| API-01 | Problem Details (RFC 9457) e correlation id | `type`, `title`, `status`, `detail`, `instance`, `code`, `correlationId`; nenhum stack trace ou SQL na resposta | FND-02 | `Pendente` | — |
| API-02 | Paginação por cursor | Ordenação determinística, limite padrão e máximo, cursor opaco e validado, sem vazamento entre tenants | API-01 | `Pendente` | — |
| API-03 | OpenAPI 3.1 e verificação de deriva | Contrato versionado em `openapi/`; gate que compara o gerado com o versionado | PRJ, TSK, AUD | `Pendente` | — |
| API-04 | `ETag`/`If-Match` e `Idempotency-Key` | Suporte compartilhado; `412` em versão divergente; comportamento de chave repetida conforme ADR-006 | API-01 | `Pendente` | — |
| API-05 | Auditoria de consistência dos contratos | Códigos HTTP, erros e paginação coerentes entre BFF e API de integração | Jornadas completas | `Pendente` | — |

### Identity and Access Management (`IAM`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| IAM-01 | Realm de desenvolvimento reproduzível | Clients BFF e M2M, issuer, audience, scopes, redirect URIs, logout, usuários sintéticos; sem segredos reais no repositório | FND-06 | `Pendente` | — |
| IAM-02 | BFF com sessão | Authorization Code + PKCE; cookie `HttpOnly`/`SameSite=Lax`; CSRF em mutações; rotação de sessão; logout; nenhum token acessível ao JavaScript | API-01, IAM-01 | `Pendente` | — |
| IAM-03 | Resource Server | Assinatura, expiração, issuer, audience e scopes validados | API-01, IAM-01 | `Pendente` | — |
| IAM-04 | Registro de identidade (`iss` + `sub`) | Identidade criada no primeiro acesso; endpoint de sessão atual | IAM-02, ISO-02 | `Pendente` | — |
| IAM-05 | Vínculo service principal ↔ tenant | Token sem vínculo registrado é negado, mesmo com claim de tenant | IAM-03, ACC-01 | `Pendente` | — |
| IAM-06 | Suíte de segurança de autenticação | Todos os cenários de sessão, CSRF e JWT da estratégia de testes | IAM-02, IAM-03 | `Pendente` | — |

### Tenant Isolation (`ISO`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ISO-01 | `TenantTransactionRunner` | `set_config('app.tenant_id', ?, true)` como primeiro comando; repositório fora de transação com tenant falha | FND-04 | `Pendente` | — |
| ISO-02 | Linha de base de RLS | `ENABLE` + `FORCE`, policy `USING`/`WITH CHECK`, grants mínimos; testes de catálogo | ISO-01 | `Pendente` | — |
| ISO-03 | Lookups restritos | Funções `SECURITY DEFINER` de escopo mínimo; sem `BYPASSRLS`; sem acesso genérico | ISO-02 | `Pendente` | — |
| ISO-04 | Proteção das tabelas globais | `identities`, `plans`, `provisioning_requests` com grants e policies definidos e testados | ISO-02 | `Pendente` | — |
| ISO-05 | Suíte adversarial | Todos os cenários obrigatórios; nenhum acesso cruzado obtém ou modifica dados; `EXPLAIN ANALYZE` das policies | ORG-02 | `Pendente` | — |
| ISO-06 | `TenantAccessResolver` | Tenant da rota validado por membership ativa e organização ativa; `404` nos demais casos | ISO-03, IAM-04 | `Pendente` | — |

### Organizations & Tenant Provisioning (`ORG`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ORG-01 | Aggregate e ciclo de vida | Tenant id UUID v4, slug único, `ACTIVE`/`SUSPENDED` | ISO-02 | `Pendente` | — |
| ORG-02 | Provisionamento atômico | Organização, identidade, membership OWNER, plano FREE, consumo e auditoria em uma transação; `Idempotency-Key` | ORG-01, AUD-01, ENT-01, ISO-06 | `Pendente` | — |
| ORG-03 | Consultas e configurações | Listar organizações da identidade; ler; alterar configurações permitidas | ACC-02 | `Pendente` | — |
| ORG-04 | Suspensão | Organização suspensa nega operações conforme regra definida | ORG-03 | `Pendente` | — |
| ORG-05 | Testes de concorrência e rollback | Duplicada, concorrente, falha parcial com rollback, idempotência | ORG-02 | `Pendente` | — |

### Memberships, Roles & Invitations (`ACC`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ACC-01 | Matriz de permissões | Centralizada, deny-by-default, teste que fixa todas as combinações | GOV-05, ISO-06 | `Pendente` | — |
| ACC-02 | Memberships | Listar, alterar papel, remover; último OWNER protegido sob concorrência | ACC-01, ORG-02 | `Pendente` | — |
| ACC-03 | Convites | Token CSPRNG com hash persistido, expiração, revogação, auditoria | ACC-02 | `Pendente` | — |
| ACC-04 | Aceite de convite | Uso único, destinatário verificado, tenant correto, aceite concorrente com um vencedor | ACC-03 | `Pendente` | — |
| ACC-05 | Suíte de autorização | Escalada, IDOR/BOLA, acesso horizontal e vertical | ACC-04 | `Pendente` | — |

### Plans, Subscriptions & Quotas (`ENT`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ENT-01 | Catálogo, assinaturas e consumo | `plans`, `subscriptions`, `usage`; FREE no provisionamento | GOV-04, ISO-02 | `Pendente` | — |
| ENT-02 | Reserva e liberação de quota | Lock em `usage`, ordem de locks, arquivamento libera | ENT-01 | `Pendente` | — |
| ENT-03 | Teste de concorrência de quota | 5 vagas, 20 simultâneas → 5 sucessos, 15 rejeições, contador consistente | ENT-02, PRJ-01 | `Pendente` | — |
| ENT-04 | Plano vigente e expiração | Cálculo por vigência com relógio injetável; dados preservados | GOV-14, ENT-02 | `Pendente` | — |
| ENT-05 | Consulta de plano e consumo | Endpoints para a área de planos e limites | ENT-04 | `Pendente` | — |

### Project Management (`PRJ`) e Task Management (`TSK`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| PRJ-01 | Criação com quota e auditoria | Transação única conforme ADR-006 | ENT-02, ACC-02, API-04 | `Pendente` | — |
| PRJ-02 | Listagem e leitura | Cursor; escopo por papel e atribuição | PRJ-01, API-02 | `Pendente` | — |
| PRJ-03 | Atualização | `If-Match`; `412` em versão divergente | PRJ-02 | `Pendente` | — |
| PRJ-04 | Arquivamento | `DELETE` arquiva, preserva histórico, libera quota | PRJ-03 | `Pendente` | — |
| PRJ-05 | Atribuição de membros e escopo | Somente membros ativos; política de acesso por projeto | PRJ-02 | `Pendente` | — |
| TSK-01 | Aggregate e máquina de estados | Transições inválidas rejeitadas no domínio | GOV-05, PRJ-05 | `Pendente` | — |
| TSK-02 | Criação, listagem e leitura | Tarefa pertence ao projeto e ao tenant | TSK-01 | `Pendente` | — |
| TSK-03 | Atualização, atribuição e status | `If-Match`; responsável é membro autorizado | TSK-02 | `Pendente` | — |
| TSK-04 | Projeto arquivado e regressão de isolamento | Operações incompatíveis negadas; suíte de isolamento reexecutada | TSK-03 | `Pendente` | — |

### Audit Trail (`AUD`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| AUD-01 | Trilha append-only | Sem grants de `UPDATE`/`DELETE`; RLS; use case de registro | ISO-02 | `Pendente` | — |
| AUD-02 | Eventos por capacidade | Cada ação relevante registra evento na mesma transação | Cada capacidade | `Pendente` | — |
| AUD-03 | Consulta | `GET /organizations/{tenantId}/audit` paginado e autorizado | AUD-01, API-02 | `Pendente` | — |
| AUD-04 | Ausência de dados sensíveis | Teste que inspeciona metadados registrados | AUD-02 | `Pendente` | — |

### Web Frontend (`WEB`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| WEB-01 | Projeto Vite, lint e testes | `npm ci`, lint, testes de módulos e build executam | FND-01 | `Pendente` | — |
| WEB-02 | Cliente HTTP e componentes compartilhados | CSRF, Problem Details, componentes reutilizáveis | WEB-01, IAM-02 | `Pendente` | — |
| WEB-03 | Landing e apresentação do produto | Responsivas e acessíveis | WEB-01 | `Pendente` | — |
| WEB-04 | Autenticação, onboarding e seletor de organização | Jornada de primeiro acesso completa | WEB-02, ORG-03 | `Pendente` | — |
| WEB-05 | Dashboard | Somente dados reais do backend | WEB-07, ENT-05 | `Pendente` | — |
| WEB-06 | Membros e convites | Conforme matriz; autorização efetiva no backend | WEB-04, ACC-04 | `Pendente` | — |
| WEB-07 | Projetos, detalhes e tarefas | CRUD, estados, conflitos de versão tratados | WEB-04, TSK-03 | `Pendente` | — |
| WEB-08 | Planos, consumo e limites | Comparação FREE × PRO; consumo real | WEB-04, ENT-05 | `Pendente` | — |
| WEB-09 | Checkout, acompanhamento e histórico | Três meios; retomada após recarga; sem envio duplicado | WEB-08, PAY-10 | `Pendente` | — |
| WEB-10 | Auditoria, configurações e estados de erro | Acesso negado e erros compreensíveis | WEB-04, AUD-03 | `Pendente` | — |
| WEB-11 | CSP, headers e acessibilidade | CSP sem inline; revisão de acessibilidade | WEB-10 | `Pendente` | — |
| WEB-12 | E2E Playwright | Desktop e mobile; jornadas principais e negativas | WEB-09 | `Pendente` | — |

### Payment Processing (`PAY`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| PAY-00 | Verificação do contrato oficial do provedor | Os 11 itens não verificados do ADR-007 respondidos com fonte; limitações de sandbox registradas | EXT-02, EXT-03 | `Bloqueado` | — |
| PAY-01 | Domínio de pagamentos | `Payment`, `Money`, estados e transições testados | GOV-04, GOV-05 | `Pendente` | — |
| PAY-02 | Persistência | RLS, constraints, idempotência, cobrança única em aberto | PAY-01, ISO-02 | `Pendente` | — |
| PAY-03 | Criação de cobrança (gateway simulado) | Três passos sem transação aberta em HTTP; somente OWNER | PAY-02 | `Pendente` | — |
| PAY-04 | Confirmação e ativação | Transação única; ativação idempotente | PAY-03, ENT-04 | `Pendente` | — |
| PAY-05 | Notificações financeiras | Autenticidade oficial; lookup restrito; consulta autenticada antes de ativar | PAY-04, PAY-00 | `Pendente` | — |
| PAY-06 | Reconciliação | Resultado desconhecido resolvido por consulta; sem cobrança duplicada | PAY-04 | `Pendente` | — |
| PAY-07 | Adapter PagBank — Pix | QR Code, copia e cola, validade, status | PAY-05, PAY-00 | `Pendente` | — |
| PAY-08 | Adapter PagBank — crédito | Aprovação, recusa, consulta após timeout | PAY-07 | `Pendente` | — |
| PAY-09 | Adapter PagBank — débito com 3DS | Desafio, recusa, alternativa de método | PAY-08 | `Pendente` | — |
| PAY-10 | Histórico de pagamentos | Consulta autorizada ao OWNER | PAY-04 | `Pendente` | — |
| PAY-11 | Homologação em sandbox | Três meios homologados; evidências; limitações reais | PAY-09, EXT-03, EXT-04, autorização | `Pendente` | — |

### Observability & Operations (`OBS`), Security (`SEC`), Homologation (`VAL`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| OBS-01 | Actuator, logs estruturados, correlation id | Health com liveness/readiness; logs JSON com redação | FND-02 | `Pendente` | — |
| OBS-02 | Métricas técnicas e de negócio | RED, pool, quota, pagamentos; sem labels de alta cardinalidade | PAY-04 | `Pendente` | — |
| OBS-03 | Pipeline de telemetria | Collector, Prometheus, Tempo e Loki no profile `observability` | OBS-02 | `Pendente` | — |
| OBS-04 | Dashboards Grafana | Versionados no repositório | OBS-03 | `Pendente` | — |
| OBS-05 | Runbooks | Lista de `.junie/guidelines_observability.md` coberta | OBS-04 | `Pendente` | — |
| SEC-01 | Modelo de ameaças mantido | Atualizado a cada capacidade | — | `Em andamento` | Versão inicial em [`security/threat-model/`](security/threat-model/README.md) |
| SEC-02 | Headers, limites de corpo e rate limiting | Verificados por teste | WEB-10 | `Pendente` | — |
| SEC-03 | Campanha adversarial | Findings classificados e corrigidos | WEB-12 | `Pendente` | — |
| SEC-04 | Triagem de scanners | Sem achado alto ou crítico aberto sem justificativa | FND-09 | `Pendente` | — |
| VAL-01 | Homologação E2E | Os 24 cenários e os negativos do [plano de homologação](fde/HOMOLOGATION_PLAN.md) | WEB-12, SEC-03, PAY-11 | `Pendente` | — |
| VAL-02 | Performance (k6) | Medição documentada; metas tratadas como hipótese | VAL-01 | `Pendente` | — |
| VAL-03 | Backup e restore | Restore em ambiente isolado; RLS validado; RTO e RPO medidos | VAL-01 | `Pendente` | — |
| VAL-04 | UAT simulado | Casos de [`fde/UAT_PLAN.md`](fde/UAT_PLAN.md) executados e registrados | VAL-01 | `Pendente` | — |

### Documentação de entrega (`DOC`) e Release (`REL`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| DOC-01 | Consolidação de produto | Métricas com dados medidos; modelo de custos; plano de adoção | VAL-01 | `Pendente` | — |
| DOC-02 | Entregáveis de cliente | Troubleshooting, handoff operacional, plano de piloto, retrospectiva | VAL-04 | `Pendente` | — |
| REL-01 | README de portfólio | PT-BR com resumo em inglês; evidências reais; limitações | VAL-01 | `Pendente` | — |
| REL-02 | Estudo de caso técnico | Decisões, trade-offs, resultados reais | REL-01 | `Pendente` | — |
| REL-03 | Roteiro de demonstração e de entrevista | Aproximadamente quatro minutos; 12 pontos da narrativa | REL-01 | `Pendente` | — |
| REL-04 | Release | Revisões, smoke, E2E, tag mediante autorização, riscos residuais | VAL-02, VAL-03 | `Pendente` | — |

### Evoluções P1

| ID | Capacidade | Pré-condição | Status |
|---|---|---|---|
| MSG | Transactional Outbox, relay, consumers, DLQ, replay | P0 aprovado; ADR-008 aceito | `Pendente` |
| CCH | Cache Redis tenant-scoped | P0 aprovado; ADR-009 aceito; medição que justifique | `Pendente` |
| IMP | Importação CSV | `MSG`; ADR de atomicidade | `Pendente` |
| WHK | Webhooks de integração | `MSG`; ADR de segurança de saída | `Pendente` |
| FLG | Feature flags por organização | P0 aprovado | `Pendente` |
| OBS+ | Observabilidade ampliada (filas, DLQ, Redis) | `MSG`, `CCH` | `Pendente` |

### Evoluções P2

| ID | Capacidade | Pré-condição | Status |
|---|---|---|---|
| ENX-01 | SSO por tenant | ADR específico | `Pendente` |
| ENX-02 | ABAC avançado | Necessidade real + ADR | `Pendente` |
| ENX-03 | Amazon S3 | ADR; sem recurso faturável sem autorização | `Pendente` |
| ENX-04 | Terraform | ADR; sem provisionamento sem autorização | `Pendente` |
| ENX-05 | Kubernetes (experimento) | ADR; não é requisito do ambiente local | `Pendente` |

## Riscos do projeto

| ID | Risco | Probabilidade | Impacto | Mitigação | Status |
|---|---|---|---|---|---|
| R-01 | Divergência entre esta documentação e o Blueprint v3.1 | Média | Alto | `GOV-01` antes da fundação | Aberto |
| R-02 | Integração com o provedor de pagamento diferente do previsto; limitação de sandbox para débito com 3DS | Alta | Alto | `PAY-00` imediato; gateway simulado; contingência de checkout hospedado | Aberto |
| R-03 | Prazo incompatível com o escopo e os gates | Alta | Alto | `GOV-12`; datas como metas | Aberto |
| R-04 | Majors recentes na base (Boot 4.1, JUnit 6, Testcontainers 2, Jackson 3, google-java-format 2) | Média | Médio | Validar no primeiro build | Aberto |
| R-05 | Ambiente `core` não caber em 4 GB | Média | Médio | Limites de memória; app e Vite fora de container; CI para suítes pesadas | Aberto |
| R-06 | Erro em função `SECURITY DEFINER` expor vínculos | Baixa | Alto | Escopo mínimo; revisão dedicada; testes | Aberto |
| R-07 | Frontend sem framework acumular duplicação | Média | Médio | Componentes compartilhados; lint; revisão | Aberto |
| R-08 | Estorno e chargeback sem automação | Certa (no P0) | Médio | Runbook manual; risco declarado no release | Aceito para o P0 |
| R-09 | Licença FSL do Liquibase 5 | Baixa | Baixo | Registrado em `STACK.md` | Aceito |

## Registro de testes e verificações executados

| Data | Escopo | O que foi executado | Resultado | Ambiente |
|---|---|---|---|---|
| 2026-12-20 | Compatibilidade de versões | Consultas somente leitura a Maven Central, Gradle, npm e Docker Hub | Baseline compatível por metadados; ver [`STACK.md`](architecture/STACK.md) | Sessão remota, Linux, Java 21.0.13, Node 22.23.5 |
| 2026-12-20 | Diagramas | `mermaid.parse` e `mermaid.render` em Chromium headless sobre todos os blocos Mermaid do repositório | 57 blocos, 57 aprovados com Mermaid 13.0.0, após a correção de 2 blocos que falharam na primeira execução. A versão usada pelo GitHub não foi verificada | Sessão remota |
| 2026-12-20 | Nomenclatura | Busca pela expressão regular de `.junie/guidelines_git.md` em todo o repositório | Nenhuma ocorrência | Sessão remota |
| 2026-12-20 | Links internos | Script que resolve links relativos e âncoras de todos os arquivos Markdown | 360 links verificados, nenhum quebrado | Sessão remota |
| 2026-12-20 | Segredos e dados reais | Busca por padrões de credenciais e por domínios de e-mail | Nenhuma credencial; apenas endereços no domínio reservado `example.com` | Sessão remota |

Nenhum build, teste automatizado, container ou pipeline foi executado: ainda não existe código.

## Referências

- [`CLAUDE.md`](../CLAUDE.md) · [`.junie/`](../.junie/)
- [`architecture/ARCHITECTURE.md`](architecture/ARCHITECTURE.md) · [`architecture/STACK.md`](architecture/STACK.md)
- [`adr/README.md`](adr/README.md)
- [`product/PRD.md`](product/PRD.md) · [`fde/README.md`](fde/README.md)
- [`testing/TEST_STRATEGY.md`](testing/TEST_STRATEGY.md) · [`security/SECURITY_STRATEGY.md`](security/SECURITY_STRATEGY.md)
- [`operations/CI_CD_STRATEGY.md`](operations/CI_CD_STRATEGY.md) · [`DELIVERY_PLAN.md`](DELIVERY_PLAN.md)
