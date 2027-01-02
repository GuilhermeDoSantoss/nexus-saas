# Auditoria do backend contra o Blueprint v3.1

> **English summary.** Audit of the backend at `main` `06b8f2c` (2026-12-26) against every
> section of the Nexus SaaS Blueprint v3.1, verified against code, migrations, CI and GitHub, not
> only against documents. Of 114 P0 microtasks, 42 are accepted (36.8%); within the 88 that are
> backend work, 42 are accepted (47.7%), 12 are delivered awaiting acceptance and 8 are partial.
> The browser API covers every Blueprint operation except payments; the partner API (`/api/v1`)
> has its security model but no business route, and no microtask schedules them. Mandatory items
> before the frontend are listed in section 7.

> **Depois desta auditoria:** `R-17` resolvido e aceite em lote `D-B` (10 itens concluídos, `FND-08`
> e `FND-09` bloqueados por `EXT-06` e `EXT-07`), ambos registrados no
> [checklist](PROJECT_CHECKLIST.md); `D-A` decidido (`GOV-34`) e implementado no `API-07`
> ([API de integração](architecture/INTEGRATION_API.md)); `D-C` implementado no `ORG-04`
> ([suspensão](architecture/ORGANIZATION_SUSPENSION.md)). A revisão independente de todo o código do
> backend, feita depois disso, está na [seção 9](#9-revisão-independente-do-código-2026-12-26), e
> os percentuais atualizados na seção 1.2. A **revisão final do backend**, com verificação refeita
> do zero, percentuais recalculados, o que falta por dependência e o parecer, está na
> [seção 10](#10-revisão-final-do-backend-2026-12-26-main-em-1ca7125). Os aceites e as correções de
> encerramento, com os percentuais, estão na [seção 11](#11-correções-de-encerramento-2026-12-26). A
> verificação depois do merge está na [seção 12](#12-encerramento-verificado-na-main-2026-12-27).
> Os **aceites de 2026-12-27, os percentuais atuais** e o início do frontend estão na
> [seção 13](#13-aceites-de-2026-12-27-e-início-do-frontend).

**Base:** `main` em `06b8f2c` (merge do PR 80), CI 51908908696 e CodeQL 51908908838 verdes.
Blueprint lido integralmente nesta auditoria (SHA-256 conferido com o `CLAUDE.md`). Cada achado
foi conferido no código, nas migrations, no pipeline ou na API do GitHub; o que vem só de documento
está marcado assim.

## 1. Percentual de conclusão

Critério: a legenda do [checklist](PROJECT_CHECKLIST.md#legenda-de-status). Só `Concluído` conta
como concluído; `Entregue para revisão` aguarda o aceite do responsável; `Em andamento` é parcial.
Contagem das linhas da seção "Microtarefas por capacidade"; decisões (`GOV-01` a `GOV-33` fora
dessa seção), pendências externas e incidentes não entram.

| Escopo | Total | Concluído | Entregue para revisão | Em andamento | Pendente |
|---|---|---|---|---|---|
| P0 completo | 114 | 42 (36,8%) | 18 (15,8%) | 9 (7,9%) | 45 (39,5%) |
| Backend do P0 (sem `WEB`, `DOC`, `REL` e os documentos de discovery `GOV-06` a `GOV-10`, `GOV-17`) | 88 | 42 (47,7%) | 12 (13,6%) | 8 (9,1%) | 26 (29,5%) |
| P1 e P2 | 10 | 0 | 0 | 0 | 10 |

Leitura correta dos números:

- **Dos 12 itens `Entregue para revisão` do backend, 11 estão em uso há dias** (`FND-01` a
  `FND-04`, `FND-06` a `FND-09`, `FND-11`, `FND-12`, `SEC-06`): toda entrega posterior depende
  deles e o CI os exercita em cada PR. Falta só o aceite formal. O décimo segundo é o `API-03`,
  integrado hoje. Aceitos os 12, o backend sobe para 54 de 88 (61,4%).
- **O que falta é concentrado:** 11 das 26 pendências do backend são o módulo de pagamentos
  (`PAY-01` a `PAY-11`), e 11 são operação e segurança (`OBS`, `SEC`, `VAL`).
- O percentual mede microtarefas, não esforço: `PAY` e `WEB` são as maiores fatias restantes.

### 1.2 Percentuais atualizados (2026-12-26, depois do `ORG-04`)

Mesmo critério (só `Concluído` conta), contado no checklist da `main` em `32e3744`:

| Escopo | Concluído / total | % | Também em revisão |
|---|---|---|---|
| Backend funcional (`ORG`, `ACC`, `IAM`, `ISO`, `ENT`, `PRJ`, `TSK`, `AUD`, `API`) | 41 / 48 | 85,4% | `ORG-04`, `API-07` |
| Infraestrutura e segurança (`FND`, `SEC`, `OBS`, `VAL`, `REL`) | 11 / 34 | 32,4% | `FND-08` e `FND-09` bloqueados |
| P0 completo (seção "Microtarefas por capacidade") | 52 / 115 | 45,2% | 8 |
| Projeto inteiro (P0 + 6 evoluções P1 + 5 P2) | 52 / 126 | 41,3% | 8 |

Quantidade de testes, commits ou linhas não entra no percentual.

### 1.1 Itens parciais do backend

| Item | O que existe | O que falta |
|---|---|---|
| `AUD-02` | 21 ações em 5 capacidades, cada uma na transação da mudança; mais as de pagamento (`PAY-03`, `PAY-04`, `PAY-06`) e as do PRO: ativação (`PAY-04`), interrupção e vencimento (`PAY-06`) | Aceite: com o vencimento do PRO (decisão D2, seção 13.18), toda ação existente está coberta |
| `ISO-04` | Tabelas globais classificadas e verificadas | Fechar quando a última tabela global (pagamentos) existir |
| `ISO-05` | Cenários adversariais de todas as tabelas de negócio existentes | Tabelas de pagamento |
| `PAY-00` | Contrato do PagBank lido e conciliado em documento | Prova em sandbox (`EXT-03`, `EXT-04`) |
| `OBS-01` | Actuator com probes, logs JSON no formato ECS, `correlationId` e, desde 2026-12-26, redação de dados sensíveis em todo valor de log | Aceite (entregue para revisão) |
| `OBS-05` | 14 runbooks executados contra o Compose, cobrindo todas as capacidades existentes (revisão final, seção 10) | Os de pagamentos, webhooks, Redis, RabbitMQ e rollback de release (`OBS-06`) |
| `SEC-01` | Modelo de ameaças | Revisão com pagamentos e frontend |
| `SEC-04` | Trivy, Gitleaks e CodeQL no CI; desde 2026-12-26 também as imagens de PostgreSQL e Keycloak, com VEX | Acompanhamento de `commons-lang3` (MEDIUM, classpath de build), dos achados residuais das imagens de observabilidade e fechamento dos alertas do CodeQL (`EXT-07`) |

## 2. Conformidade por seção do Blueprint

Legenda: **Atendido** (implementado e provado), **Parcial**, **Ausente**, **Divergência**
(implementado diferente do Blueprint).

### 2.1 Seções 01 e 02: escopo, stack e restrições

| Requisito | Situação | Evidência |
|---|---|---|
| Java 21, Spring Boot 4.1.x, Gradle 8.14 com catálogo e locking | Atendido | Boot 4.1.4 (`GOV-02`, patch acima da baseline 4.1.3, registrado no ADR-000); `versions.lock`; modo estrito do locking |
| OpenAPI 3.1, springdoc 3.x, Bean Validation, RFC 9457 | Atendido | `API-01`, `API-03` |
| JUnit, Mockito, Testcontainers, ArchUnit, Spotless | Atendido | 2.614 testes no gate; regras ArchUnit em todo build |
| Keycloak 26, Actuator | Atendido | Realm reproduzível (`IAM-01`) |
| Micrometer, OpenTelemetry Collector, Prometheus, Grafana, Tempo, Loki | Atendido | Profile `observability` com os cinco serviços, métricas e traces por OTLP, logs e traces redigidos antes de sair, 5 dashboards e 17 alertas ([observabilidade](operations/OBSERVABILITY.md)) |
| Trivy, Gitleaks, CodeQL, SBOM CycloneDX, imagens por digest | Atendido | Jobs do CI; `InfrastructureImagePinningTest` |
| MVC, Tomcat 11, OAuth2 Client e Resource Server, JdbcClient, PostgreSQL 17, Liquibase, HikariCP | Atendido | Código e lockfile |
| Proibições (microsserviços, MongoDB, Kafka, ORM, JWT no `localStorage`, Undertow) | Atendido | Lockfile sem esses artefatos; sessão por cookie sem JWT (`IAM-02`) |
| UI HTML/CSS/JS com Vite 7 e Playwright | Ausente | Não há diretório `frontend/` (`WEB-*`) |
| Compose: app, PostgreSQL, Keycloak, UI no mesmo origin | Parcial | Conjunto core existe; UI ainda não |

### 2.2 Seção 03: arquitetura e fronteiras

| Requisito | Situação | Evidência |
|---|---|---|
| Monólito modular, um PostgreSQL, schema compartilhado | Atendido | Uma aplicação; RLS forçada |
| Domínio sem Spring, use cases e portas na aplicação, adapters, controllers finos | Atendido | ArchUnit em todo build |
| Nenhum módulo lê tabela de outro | Atendido | ArchUnit; comunicação por `application.usecase`/`dto` e `shared` |
| Fluxo navegador → BFF → tenant resolver → módulos | Atendido | `IAM-02`, `ISO-06` |
| Fluxo parceiro M2M → `/api/v1` com JWT → **mesmos use cases** | Atendido para leitura | Desde o `API-07` (PR 83): 4 rotas `GET` de projetos e tarefas em `/api/v1`, com scope exato e vínculo do service principal; escrita não foi autorizada (`D-A`) |
| Módulo `payments` com porta `PaymentGateway` | Parcial | Domínio (`PAY-01`), persistência (`PAY-02`, seção 13.13), a porta com o provedor simulado (`PAY-03`, seção 13.14) e a confirmação (`PAY-04`, seção 13.15); o adaptador do PagBank para Pix (`PAY-07`) e cartões de crédito (`PAY-08`) e de débito (`PAY-09`, desligado) existe e espera a homologação (`EXT-03`) |
| ADRs: monólito, shared schema/RLS, autorização, quotas/cache/assíncrono | Atendido | `docs/adr/` (ADR-000 a ADR-017) |

### 2.3 Seção 04: modelo de dados e contratos

| Requisito | Situação | Evidência |
|---|---|---|
| `tenants`: UUID, slug único, `ACTIVE`/`SUSPENDED` | Atendido | Suspensão e reativação pelo operador da plataforma no `ORG-04` (PR 84) e `GOV-35` (PR 86); os 7 motivos aguardam aprovação |
| `identities`: `UNIQUE(issuer, subject)` | Atendido | `IAM-04` |
| `memberships` PK composta e papel; convites com hash, expiração e consumo único | Atendido | `ORG-06`, `ACC-03`, `ACC-04` |
| `projects`/`tasks`: PK composta, FK composta, `version` para ETag | Atendido | `PRJ-01`, `TSK-01`, `API-04` |
| Planos FREE 5 / PRO 50, quota com row lock, assinatura `ACTIVE`/`SUSPENDED`, PRO só com pagamento | Parcial | Catálogo, lock e vigência prontos (`ENT-01` a `ENT-05`); a ativação do PRO existe desde o `PAY-04` (seção 13.15), só pela confirmação de um pagamento, que a reconciliação dispara (`PAY-06`, seção 13.16); não há atalho administrativo, por decisão |
| Auditoria com tenant, ator, ação, recurso, instante e `correlation_id`, sem payload sensível | Atendido | `AUD-01`, `AUD-04` |
| Outbox com `event_id` único | Ausente (P1) | — |
| `POST /organizations` com `Idempotency-Key` | Atendido | `ORG-02` |
| Convites e aceite único | Atendido | `ACC-03`, `ACC-04` |
| Projetos: lista por cursor, criação com quota, `If-Match`, arquivar em vez de excluir | Atendido | `PRJ-01` a `PRJ-04` |
| Tarefas: autorização por projeto, responsável membro, status válido | Atendido | `TSK-01` a `TSK-04` |
| `GET /usage`, `/audit`, `/subscription` | Atendido | `ENT-05`, `AUD-03` |
| `POST`/`GET /payments` | Parcial | Criar, consultar e listar cobranças, com o provedor simulado (`PAY-03` e `PAY-10`, seções 13.14 e 13.19), e receber as notificações do provedor real (`PAY-05`, seção 13.20); falta integrá-lo |
| Erros 400/401/403/404/409/412 | Atendido | Catálogo de erros e contrato |
| Erro **429** (limite) | Atendido | `SEC-02`, ADR-019: limitação por chamador, `429 request.rate_limited` com `Retry-After`; branch `feat/http-abuse-protection` |
| Rotas equivalentes em `/api/v1` para parceiros | Atendido para leitura | `API-07` (PR 83); escrita não autorizada (`D-A`) |

### 2.4 Seção 05: segurança, isolamento e testes

| Requisito | Situação | Evidência |
|---|---|---|
| Tenant da rota + membership ativa no servidor; nunca header, slug ou claim | Atendido | `ISO-06`; suíte `ACC-05` |
| Lookup restrito com role mínima, sem superusuário | Atendido | `ISO-03` (ADR-013) |
| `set_config` parametrizado na mesma conexão, RLS `USING`/`WITH CHECK`, `FORCE`, runtime sem `BYPASSRLS`, role de migrations separada, sem contexto nega, FKs compostas | Atendido | `ISO-01`, `ISO-02`, verificador de catálogo |
| BFF com PKCE, cookie HttpOnly/Secure/SameSite=Lax, CSRF, sem JWT em cookie | Atendido | `IAM-02`, `IAM-06` |
| M2M com client credentials, scopes e vínculo a tenant | Atendido | Mecanismo e 4 rotas de leitura (`API-07`) |
| RBAC de 5 papéis, operador sem acesso implícito, revogação a cada operação | Atendido | `ACC-01`, `ISO-06` |
| Último OWNER protegido | Atendido | `ACC-02`, inclusive sob concorrência |
| Quota com lock na mesma transação | Atendido | `ENT-03`, `ENT-04` (relógio lido depois do lock) |
| Webhook HMAC + timestamp, allowlist, dedup | Parcial | Recebimento das notificações do provedor: `PAY-05` (seção 13.20), com o mecanismo oficial dele, que não usa HMAC nem traz instante; a repetição não tem efeito. Webhooks de saída são P1 |
| Teste: 20 criações com quota 5 → 5 sucessos | Atendido | `ENT-03` |
| Teste: convite concorrente → um consumo | Atendido | `ACC-04` |
| Integração PG: A não lê/altera B, insert falso, FK cruzada, sem contexto, pool A/B, sem bypass | Atendido | `ISO-02`, `ISO-05` |
| E2E: onboarding A/B, troca de contexto, revogação, IDOR, CSRF, JWT inválido, ETag | Parcial | Provado em HTTP de integração (`ACC-05`, laboratórios); E2E de navegador depende de `WEB-12` |
| Carga 50 req/s por 10 min, p95 | Atendido em laboratório: p95 de leitura de 3,5 a 3,8 ms, 0 falhas ([performance](testing/PERFORMANCE.md)) | `VAL-02` |
| Recuperação: banco fora, restore isolado | Atendido | `VAL-03` (27 verificações); runbooks de indisponibilidade |

### 2.5 Seção 06: qualidade, operação e release

| Requisito | Situação | Evidência |
|---|---|---|
| PR: `clean check`, unitários, integração, ArchUnit, formatação, SAST, dependências, segredos, SBOM, imagem | Atendido | CI com 6 jobs e CodeQL; gate pré-push local desde o PR 80 |
| **Gates vermelhos bloqueiam merge** | **Divergência** | O ruleset `main-protection` está **desabilitado** e a `main` não é protegida (conferido na API: `protected=false`). Hoje o bloqueio depende de disciplina (`EXT-06`) |
| Main: repetir gates, imagem por SHA, smoke HTTP | Atendido | Job de imagem e smoke |
| Main: E2E com serviços reais e teste de upgrade de migration | Parcial | Upgrade com dados no gate de todo PR e da `main` (`FND-14`); E2E depende de `WEB-12` |
| Release tag | Ausente | `REL-04` |
| Compose core limitado, profiles, secrets externos, `.env.example`, healthchecks, backup/restore | Atendido | `FND-06`, `VAL-03`; medição na máquina de 4 GB pendente (`FND-10`); simulada com limite de cgroup: pico residente de 2,1 GiB dentro de 4 GiB e de 2,75 GiB, sem OOM |
| Entregáveis do repositório | Parcial | Existem README, C4, sequências, STACK, ADRs, PRD, threat model, testing, runbooks, checklist, `SECURITY.md`, `compose.yaml`, workflows, scripts, `openapi/`. Nomes diferentes do Blueprint: discovery e métricas em `docs/fde/DISCOVERY_BRIEF_*` e `docs/product/HYPOTHESES_AND_METRICS.md`; onboarding em `docs/fde/ONBOARDING_PLAN.md`. **Sem documento de handoff** (`DOC-02`) |
| Dashboard RED por rota, rejeições de autorização, pool, quota, backlog | Atendido | 5 dashboards e 17 alertas (`OBS-02` a `OBS-04`, PR 90; os sete de pagamento com o `PAY-06`); o painel de backlog depende de mensageria (P1) |
| Runbooks: cross-tenant, noisy neighbor, quota, migração, restauração; RTO/RPO | Atendido para as capacidades existentes | Cross-tenant, noisy neighbor, quota, migração e restauração escritos e validados; RTO e RPO medidos só no laboratório de restauração |

### 2.6 Seção 08: checkout PRO

Nada implementado no backend: domínio, persistência, `PaymentGateway`, adaptador PagBank, webhook,
conciliação e rotas `/payments` estão em `PAY-01` a `PAY-11`. O contrato oficial foi lido e
conciliado (`PAY-00`), sem prova em sandbox.

## 3. Arquitetura, segurança e isolamento multi-tenant

**Pontos fortes, provados:**

- Isolamento em três camadas independentes: rota + membership no servidor (`ISO-06`), RLS forçada
  com contexto por transação (`ISO-01`, `ISO-02`) e FKs compostas por tenant. Um defeito numa
  camada é contido pelas outras, e as suítes provam cada uma isoladamente.
- Autorização centralizada e fechada: matriz única (`ACC-01`), suíte de 16 rotas × 12 chamadores
  (`ACC-05`), contrato conferido contra a matriz (27 de 27).
- Catálogos verificados no build: tabelas com RLS, lookups aprovados, ações de auditoria, rotas M2M,
  imagens fixadas. Uma regra nova sem declaração falha o build.
- Superfície mínima em produção: nenhum gerador de documentação, nenhuma rota M2M declarada, nenhum
  endpoint administrativo de plano.

**Riscos de segurança abertos:**

| Risco | Severidade | Situação |
|---|---|---|
| `main` sem proteção (`EXT-06`) | Alta | Um merge com CI vermelho é tecnicamente possível. Ação do responsável, documentada |
| Sem rate limiting nem limite de corpo (`SEC-02`) | Média | Exposição a abuso e a vizinho barulhento; o Blueprint exige `429` |
| Triagem do CodeQL inacessível pela API (`EXT-07`) | Média | Três alertas de CSRF nas cadeias stateless, classificados como intencionais em documento; falta o fechamento na interface |
| Sem `statement_timeout` (`R-17`) | Média | Uma consulta lenta segura conexão e lock sem limite; só a reserva de quota tem `lock_timeout` |
| Retenção da auditoria indefinida (D6) | Baixa agora, alta antes de produção | Crescimento sem limite e LGPD |

## 4. Performance, observabilidade e resiliência

| Tema | Estado | Evidência ou lacuna |
|---|---|---|
| Consultas com `EXPLAIN ANALYZE` | Medido por capacidade | Planos de listagens, policies, auditoria (índices: de 481–546 para 3–56 buffers) |
| Carga | Medido em laboratório: 50 req/s por 10 min, p95 de leitura de 3,5 a 3,8 ms, 0 falhas; capacidade máxima não medida | `VAL-02` ([performance](testing/PERFORMANCE.md)) |
| Métricas técnicas e de negócio | Ausente | Só o padrão do Actuator; nenhum contador de quota, rejeição ou pool exposto como métrica de negócio |
| Tracing e logs centralizados | Ausente | Sem OpenTelemetry Collector, Tempo ou Loki |
| Timeouts | Parcial | Provedor de identidade com limites (`SEC-06`); `lock_timeout` na quota; sem `statement_timeout` nem timeout de transação |
| Resiliência do banco | Provado | Runbooks de banco fora e readiness; restore isolado |

## 5. Testes e recuperação

- **Gate:** 2.614 testes (1.402 unitários, 1.212 de integração com PostgreSQL real), 0 falhas,
  0 ignorados, na `main` atual.
- **Mutações:** cada capacidade desde `ACC-01` tem mutações reprovadas, registradas no checklist.
- **Laboratórios HTTP:** 8 roteiros contra a imagem empacotada (299 verificações).
- **Recuperação:** 27 verificações no banco restaurado, incluindo RLS, papéis e trilha de auditoria.
- **Lacunas:** E2E de navegador, carga, teste de upgrade de migration no CI e homologação de
  pagamentos.

## 6. Dívidas técnicas e decisões que esta auditoria levanta

| ID | Tema | Por que importa | Recomendação |
|---|---|---|---|
| D-A | Rotas de negócio M2M em `/api/v1` | O Blueprint desenha parceiros usando os mesmos use cases; hoje são zero rotas e nenhuma microtarefa as agenda | Decidir o escopo P0 mínimo (proposta: leitura de projetos e tarefas, com os scopes `projects:read` e `tasks:read` que o realm já emite) e criar a microtarefa. Extensão proposta, pendente de aprovação |
| D-B | Aceite das 12 entregas do backend em `Entregue para revisão` | Status desatualizado distorce o percentual e o risco | Aceite em lote, ou indicação do que falta em cada uma |
| D-C | `ORG-04` (suspensão) | O modelo e a resolução de acesso já tratam organização suspensa, mas não há como suspender | **Feito**: `ORG-04` integrado (PR 84); privilégio do operador em decisão (`GOV-35`) |
| D-D | `R-17` `statement_timeout` | Pagamentos vão introduzir transações com mais etapas | **Feito**: 8 s no pool de runtime, aceito em 2026-12-26 |
| D-E | Teste de upgrade de migration no CI | Exigido pelo Blueprint para a `main`; protege dados existentes | Job que aplica as migrations da última tag sobre a `main` |
| D-F | `ISO-04`/`ISO-05`/`AUD-02` | Fecham só quando as tabelas de pagamento existirem | `ISO-04` e `ISO-05`: tabelas de pagamento cobertas no `PAY-02`, para o aceite do responsável. `AUD-02` continua: criação, recusa e cancelamento da cobrança com o `PAY-03`; confirmação, divergência, expiração da cobrança e ativação com o `PAY-04`; tratamento operacional e vencimento do PRO com o `PAY-06` (seções 13.17 e 13.18). Nada mais falta: aguarda o aceite |
| `EXT-06`, `EXT-07` | Ação administrativa do responsável | Ver seção 3 | Passo a passo já documentado no checklist |

## 7. Pendências obrigatórias antes do frontend

O frontend consome a API do navegador, que já cobre todos os fluxos P0 exceto pagamentos. Portanto,
o que bloqueia de fato o início do `WEB-01` é pouco; o restante bloqueia telas específicas.

| Item | Bloqueia | Motivo |
|---|---|---|
| `EXT-06` (proteger a `main`) | Todo o frontend | Um novo pipeline (npm, lint, Playwright) entra no gate; sem proteção ele não bloqueia nada |
| `SEC-02` (headers, limite de corpo, `429`) | `WEB-11` e publicação | CSP e headers do mesmo origin são desenhados juntos |
| `ORG-04` (suspensão) | Nada mais | Integrado; a UI recebe `403 tenant.suspended` e o estado `SUSPENDED` na listagem |
| Destino depois do login e arquivos estáticos (seção 9, C1 e C2) | `WEB-01` | **Resolvido no `WEB-01`** (integrado no PR 97): o login termina em `/home`, destino fixo, e uma cadeia própria libera só as páginas do catálogo e `/assets/**` (seção 13) |
| `PAY-01` a `PAY-10` | `WEB-09` (checkout) | As demais telas não dependem |
| D-A (decisão) | Nada no frontend | Bloqueia só a demonstração de parceiros |

Não bloqueiam o início do frontend: `OBS`, `VAL-02`, `R-17`, D6, retenção, teste de upgrade de
migration.

## 8. Estado de `EXT-06`, `EXT-07`, `ISO-04`, `ISO-05`, `VAL-03` e `R-17`

| Item | Estado conferido em 2026-12-26 | Próximo passo |
|---|---|---|
| `EXT-06` | Ruleset `main-protection` com `enforcement: disabled`; `main` com `protected=false` | Responsável ativa o ruleset com os 6 jobs do CI e o CodeQL como checks obrigatórios |
| `EXT-07` | API de code scanning responde `403 Resource not accessible by integration`; triagem feita em documento | Responsável fecha os três alertas como intencionais na interface |
| `ISO-04` | Em andamento: tabelas globais existentes classificadas e verificadas | Fecha com a tabela global de pagamentos, se houver |
| `ISO-05` | Em andamento: todas as tabelas de negócio existentes cobertas | Fecha com as tabelas de pagamento |
| `VAL-03` | Concluído; reexecutado com a suspensão (29 PASS) e agora com saída de erro quando alguma verificação falha | Repetir com as tabelas de pagamento |
| `R-17` | **Fechado** em 2026-12-26: 8 s no pool de runtime, cobertura confirmada (leitura, escrita, M2M, fora do executor; administrador e migrations sem limite) | Nenhum |

## 9. Revisão independente do código (2026-12-26)

**Cobertura.** Seis revisores independentes, cada um sem as conclusões dos outros, leram **por
inteiro** e listaram, arquivo por arquivo:

| Escopo | Arquivos |
|---|---|
| `bootstrap` e `shared` | 92 classes + `application.yaml` |
| `access`, `entitlements`, `audit`, `integrations`, `payments` | 113 |
| `organizations` | 182 |
| `projects` (projetos, participantes, tarefas, API de integração) | 140 |
| Migrations (27 arquivos), provisionamento de roles, Compose, Dockerfile, CI, CodeQL, realm do Keycloak, scripts de operação | 43 |
| Contratos HTTP: as 9 interfaces `*API`, seus DTOs, o OpenAPI versionado, catálogo de erros, PRD e jornadas | — |

Total do código de produção Java: **527 de 527 arquivos**. Os testes (280 arquivos) não foram lidos
linha a linha: foram cobertos pela execução completa e pelas mutações de cada entrega.

**Resultado:** nenhum defeito crítico ou alto. Autorização deny-by-default reconferida sob lock, RLS
`ENABLE` + `FORCE` com política idêntica em `USING` e `WITH CHECK` nas 15 tabelas, toda função
`SECURITY DEFINER` com `search_path` fixo, SQL sempre parametrizado, sem N+1, sem chamada externa em
transação, imagens e actions fixadas por digest, tokens de convite só como hash.

### 9.1 Corrigidos

| ID | Severidade | Achado | Correção | Prova |
|---|---|---|---|---|
| R1 | Média | No Tomcat real, a inatividade respondia `401 auth.authentication_required`, sem `auth.session_expired` e sem apagar o cookie: o contêiner descartava a sessão antes do filtro (mesmo prazo, contado do fim da requisição) | Timeout do contêiner = limite absoluto; inatividade só no filtro (`nexus.session.idle-timeout`); a subida recusa contêiner abaixo do limite absoluto | Teste unitário; reprodução no Compose com 1 min de inatividade, antes e depois |
| R2 | Baixa | O `401` de sessão expirada saía sem os headers de segurança (filtro antes do `HeaderWriterFilter`) | Filtro depois do `HeaderWriterFilter`, ainda antes de CSRF e logout | `BrowserSessionLifetimeIntegrationTest` confere `nosniff` e `no-store` |
| R3 | Média | Prazo de tarefa aceitava ano estendido (`+1000000-01-01`), gravado como veio; os maiores davam `500` | Só `AAAA-MM-DD` com ano de 1000 a 9999 | `TaskHttpIntegrationTest` com 5 formas novas |
| R4 | Média | Filtro `resourceId` da trilha mais largo que o banco: `abc` respondia `200` vazio em vez de `400` | Formato do domínio igual à restrição do banco (UUID ou par) | `AuditEventTest`, `AuditHttpIntegrationTest` |
| R5 | Média | Ordem de locks escrita sem `invitations`, e exceção de tarefas antes de participações não registrada | ADR-006, guideline, `TASKS.md` e 4 comentários corrigidos; o código já seguia a ordem | Revisão do fluxo de cada lock |
| R6 | Baixa | Códigos devolvidos e ausentes do contrato: aceite (`tenant.suspended`, `organization.membership_already_exists`), convites (`organization.membership_changed_concurrently`), troca de papel (`organization.membership_already_revoked`), remoção de participante (`project.member_not_found`) | Declarados; contrato regenerado | `OpenApiContractTest` |
| R7 | Baixa | Item de `details` do Problem sem `message` no contrato | Declarado | Contrato regenerado |
| R8 | Baixa | Duas leituras de projetos em transação de escrita | `read`: o banco garante que nada é gravado | Teste unitário exige a transação somente leitura |
| R9 | Baixa | Recuperação: impressão digital sem o schema `identity_profile`; laboratório saía com `0` com verificação falha; sonda de RLS quebrava com uma organização | Schema incluído; saída `1` com a contagem; identificador substituto | `recovery-lab.sh` |
| R10 | Baixa | `toString` de `CreateOrganizationInput` imprimia o slug, dado do cliente | Removido | Revisão |
| R11 | Baixa | Cerca de 40 comentários e trechos de documentação falsos ou desatualizados | Corrigidos | Revisão do diff |
| R12 | Média | `ORG-04`: autor da auditoria e regras do procedimento | Corrigido antes do merge (PR 84) | [Suspensão](architecture/ORGANIZATION_SUSPENSION.md) |
| R13 | Baixa | Encontrado na execução do gate: o teste de dados sensíveis da trilha procurava `4111` e `99999`, trechos que aparecem por acaso em UUIDs aleatórios (cerca de 1 execução em 100 falharia sem defeito) | Sentinelas que não ocorrem em identificadores nem instantes (`4111 1111`, o número completo, `99999-0000`), sem perder a detecção de vazamento | `AuditTrailSensitiveDataHttpIntegrationTest` |

### 9.2 Pendentes, com dono

| ID | Severidade | Achado | Por que não foi corrigido aqui | Próximo passo |
|---|---|---|---|---|
| P1 | Média | O runbook de suspensão rodava como superusuário e o operador era declarado por argumento | — | **Resolvido**: `GOV-35` integrado (PR 86), operador identificado pelo login |
| P2 | Média | O processo da aplicação recebia a senha da role de migrations (dona das tabelas) para rodar o Liquibase na subida | — | **Resolvido**: job de migração separado (`GOV-36`, [ADR-018](adr/ADR-018-separate-migration-job.md)) |
| C1 | Alta para o frontend | Depois do login o navegador cai num JSON (`/app/api/v1/session`) | Destino dependia do frontend | **Resolvido no `WEB-01`** (integrado no PR 97): o destino é a página de início, um caminho fixo do catálogo de páginas |
| C2 | Média | `/app/**` exige sessão para tudo: nem estáticos nem página pública | Idem | **Resolvido no `WEB-01`** (integrado no PR 97): páginas e arquivos ficam fora de `/app/**`, numa cadeia pública de leitura, sem sessão e sem credencial |
| C3 | Média | Schemas de resposta sem `required` nem nulidade; limites de formulário do contrato diferentes do domínio | — | **Resolvido** no `API-05` (em revisão): obrigatoriedade, nulidade, formatos, enums e limites do domínio, validados contra respostas reais |
| C4 | Média | Sessão sem nome de exibição; tarefas e participantes só com identificadores; listas sem versão por item | Decisão de produto | Antes das telas correspondentes |
| L1 | Baixa | Fingerprints do backup e o dump em snapshots diferentes (falso negativo em sistema vivo) | Sem impacto no laboratório | `VAL-02` |
| L2 | Baixa | A runtime pode escrever qualquer valor em `tenants.version` | Precisa de trigger e migração nova | Próxima mudança em `tenants` |
| L3 | Baixa | Endurecimento do realm (reuso de refresh token, política de senha) nos padrões do Keycloak | **Resolvido em 2026-12-26** ([endurecimento do provedor](security/IDENTITY_PROVIDER_HARDENING.md)), em revisão | `SEC-03` |
| L4 | Baixa | Trivy não varre as imagens de PostgreSQL e Keycloak | **Resolvido em 2026-12-26**: job `Infrastructure image scan`, Keycloak 26.8.4, VEX do PostgreSQL ([triagem](architecture/STACK.md), seção 7.6), em revisão | `SEC-04` |
| L5 | Baixa | Senhas das roles passam por argumento do `psql` na inicialização do cluster | Só dentro do contêiner, na criação | `SEC-04` |
| L6 | Média | Teste automatizado de upgrade de migration | **Resolvido em 2026-12-26** no `FND-14` | D-E |
| L7 | Baixa | Duplicações pequenas (extração do tenant da rota, `lock_timeout` em três adaptadores, mapeamentos de enum) e código morto de teste | Refatoração sem defeito | Quando o código for tocado |

## 10. Revisão final do backend (2026-12-26, `main` em `1ca7125`)

Revisão de encerramento pedida antes de frontend, pagamentos e processamento assíncrono. Foi feita
sobre o código integrado, com o ambiente recriado do zero, e não sobre os relatórios das entregas.

### 10.1 O que mudou desde a auditoria

Doze PRs integrados desde a base `06b8f2c` (311 arquivos):

| PR | Entrega | Estado |
|---|---|---|
| 81 | Esta auditoria | Integrado |
| 82 | `R-17`: `statement_timeout` de 8 s | Concluído |
| 83 | `API-07`: leitura M2M de projetos e tarefas | Concluído |
| 84 | `ORG-04`: suspensão e reativação | Em revisão; motivos aguardam aprovação |
| 85 | Correções da revisão independente (seção 9) | Integrado |
| 86 | `GOV-35`: operador identificado pelo login | Integrado |
| 87 | `GOV-36`: job de migração separado ([ADR-018](adr/ADR-018-separate-migration-job.md)) | Integrado |
| 88 | `SEC-02`: limites de taxa, corpo e cabeçalhos | Em revisão; ADR-019 aguarda aprovação |
| 89 | `API-05` e `API-06`: contrato para o frontend, resposta interrompida | Em revisão |
| 90 | `OBS-01` a `OBS-07`: observabilidade | Em revisão |
| 91 | `SEC-03` (parte do backend), `SEC-05`, `L3`, `L4` | Em revisão; VEX do PostgreSQL aguarda aprovação |
| 92 | `VAL-02` e `FND-10` (simulação) | Em revisão |

**Migrations:** 4 arquivos novos (operadores da plataforma, suspensão, leitura do histórico de
migração e o registro no master), com 553 linhas acrescentadas e **nenhuma alterada ou removida**:
nenhum changeset aplicado foi editado.

### 10.2 Verificação refeita

| Verificação | Como | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` nesta branch (`main` mais os documentos e a correção do laboratório) | 2.738 testes (1.444 unitários e de arquitetura, 1.294 de integração com PostgreSQL real), 0 falhas, 0 ignorados |
| CI e CodeQL da `main` | Execuções do merge do PR 92 | Verdes: os 7 jobs do CI (inclusive a varredura das imagens de infraestrutura) e a análise do CodeQL |
| Ambiente do zero | `docker compose --profile observability down --volumes` e subida | Job de migração aplicou **70 changesets** e terminou com 0; 8 serviços em execução |
| Laboratórios | Os 12, nesta ordem, contra o mesmo ambiente | Smoke 34, onboarding 24, organização 27, membros 31, convites 71, quota 45, projetos e tarefas 54, integração 27, vínculo de service principal 14, observabilidade 16, campanha adversarial 63, abuso 28. Total: **434 verificações, 0 falhas** |
| Recuperação (`VAL-03`) | `recovery-lab.sh` com a imagem da `main` | 29 verificações; restore em 3 s, verificação em 14 s; os 14 cenários de recusa (backup corrompido, truncado ou cortado, destino errado ou não provisionado, restauração adulterada) recusaram |
| Segredos | Gitleaks sobre um clone novo do GitHub, histórico inteiro (313 commits) | Nenhum vazamento |
| Imagens e dependências | Trivy: imagem da aplicação, PostgreSQL com VEX, Keycloak, repositório | 0 achados HIGH/CRITICAL corrigíveis em todos |
| Contrato HTTP | `OpenApiResponseConformanceIntegrationTest` e geração do contrato no gate; campanha ADV-43 e ADV-44 | Contrato gerado igual ao versionado; respostas reais conformes; erros do próprio Tomcat no formato do contrato |
| Carga | `VAL-02`, três execuções | p95 de leitura de 2,7 a 3,8 ms a 50 req/s; 0 falhas |

### 10.3 Achados desta revisão

| ID | Severidade | Achado | Tratamento |
|---|---|---|---|
| F-R1 | Média | Duas verificações do laboratório de abuso (`Retry-After` e código na recusa por pessoa) só rodavam se a requisição de conferência encontrasse o balde vazio. Nesta revisão não rodaram (25 de 27), e o laboratório terminou verde sem provar a garantia | Corrigido: o laboratório envia requisições seguidas até observar uma recusa (no máximo 40) e verifica os cabeçalhos dela. 28 verificações, sempre executadas. Nenhum outro laboratório tem verificação condicional |
| F-R2 | Média | Os runbooks de problemas de autorização e de falha de quota estavam marcados como "dependem de capacidades futuras", mas as capacidades (`ACC-01`, `ISO-06`, `ENT-02`) existiam havia dias | Escritos e validados com `403`, `404` e `409` reais; `OBS-05` coberto para as capacidades existentes |
| F-R3 | Baixa | O índice de runbooks listava backup e restore como pendentes, embora o runbook de recuperação os cubra e esteja validado | Corrigido no índice |
| F-R4 | Baixa | A seção 1.1 desta auditoria ainda dava como faltantes a redação de logs (`OBS-01`) e o scan das imagens de infraestrutura, e seis linhas da seção 2 ainda davam como ausentes ou parciais entregas já integradas (M2M, suspensão, dashboards, runbooks) | Atualizadas |
| F-R5 | Alta para o parecer | O teste automatizado de upgrade de migrations, exigido pelo Blueprint na `main`, não existe e nenhuma microtarefa o agenda. A primeira versão deste parecer afirmava que não faltava trabalho técnico | Parecer corrigido; implementado em seguida no `FND-14` |

### 10.4 Percentuais (mesmo critério da seção 1: só `Concluído` conta)

Contados no checklist, já com a microtarefa `FND-14`, criada depois da revisão (o total do P0 passou de
115 para 116, por isso os percentuais atuais caem um pouco):

| Escopo | Concluído / total | % | Se as entregas em revisão forem aceitas |
|---|---|---|---|
| Backend funcional (`ORG`, `ACC`, `IAM`, `ISO`, `ENT`, `PRJ`, `TSK`, `AUD`, `API`) | 42 / 48 | 87,5% | 45 / 48 (93,8%) |
| Infraestrutura e segurança (`FND`, `SEC`, `OBS`, `VAL`, `REL`) | 11 / 35 | 31,4% | 21 / 35 (60,0%) |
| Backend do P0 (sem `WEB`, `DOC`, `REL` e documentos de discovery) | 53 / 90 | 58,9% | 66 / 90 (73,3%) |
| P0 completo | 53 / 116 | 45,7% | 72 / 116 (62,1%) |
| Projeto inteiro (P0 mais 11 evoluções P1 e P2) | 53 / 127 | 41,7% | 72 / 127 (56,7%) |

O salto entre a coluna atual e a da direita é aceite, não trabalho: 13 itens do backend (19 do P0)
estão implementados, validados e integrados à espera do aceite do responsável.

### 10.5 O que falta no backend, por nome e pelo que depende

Os 37 itens do backend do P0 que não estão `Concluído`:

| Depende de | Itens | Observação |
|---|---|---|
| **Só do aceite do responsável** (implementados, validados, integrados) | `API-05`, `API-06`, `OBS-01`, `OBS-02`, `OBS-03`, `OBS-04`, `OBS-05`, `OBS-07`, `SEC-05`, `VAL-02`, `FND-14` | Prontos para decisão. O `OBS-07` tem duas lacunas declaradas: lock preso da tabela do Liquibase sem alerta próprio, e a pilha de observabilidade sem vigilância de si mesma |
| **Aceite e uma decisão do responsável** | `ORG-04` (os 7 motivos), `SEC-02` (ADR-019) | Os dois funcionam; a decisão pode pedir ajuste |
| **Ação administrativa do responsável no GitHub** | `FND-08` (`EXT-06`: ativar o ruleset), `FND-09` (`EXT-07`: dispensar os 3 alertas do CodeQL) | Passo a passo em [CI/CD](operations/CI_CD_STRATEGY.md), seção 6.3.2; a API recusa a sessão |
| **Pagamentos (`PAY`)** | `PAY-00` (prova em sandbox, `EXT-03` e `EXT-04`), `PAY-01` a `PAY-11`, `ISO-04` e `ISO-05` (fecham com as tabelas de pagamento), `AUD-02` (eventos de assinatura e pagamento), `SEC-01` (revisão do modelo de ameaças com pagamentos e frontend) | 16 itens; o módulo não começou, por decisão |
| **Frontend (`WEB`)** | `SEC-03` (ataques às páginas, `WEB-12`), `VAL-01` (homologação E2E: `WEB-12`, `SEC-03`, `PAY-11`), `VAL-04` (UAT, depende do `VAL-01`) | 3 itens |
| **Ambiente externo** | `FND-10` (medição no notebook de 4 GB; a simulação passou) | Só o responsável tem a máquina |
| **Capacidades futuras e acompanhamento contínuo** | `OBS-06` (runbooks de `PAY`, `WHK`, `CCH`, `MSG`, `REL-04`), `SEC-04` (triagem contínua: alertas do CodeQL, achados residuais das imagens de observabilidade, `commons-lang3`) | Andam com as capacidades |

Nenhum desses 37 itens é trabalho técnico que o backend atual ainda precise fazer. A revisão tinha
encontrado um requisito do Blueprint sem microtarefa e sem implementação, o teste automatizado de
upgrade de migrations (`BP-QLT-04`); ele foi implementado em seguida, no `FND-14`.

Dívidas registradas, que não bloqueiam (seções 6 e 9.2):

| Dívida | O que é |
|---|---|
| L2 | Escrita livre de `tenants.version` |
| L5 | Senhas das roles como argumento do `psql` na inicialização |
| L7 | Duplicações pequenas |
| C4 | Nome de exibição em tarefas e participantes |
| O-04 da campanha | `Idempotency-Key` só na criação de organização |
| Autovigilância da observabilidade | Pendência do `OBS-07`: a queda do Tempo não dispara alerta |

### 10.6 Parecer

**CONDITIONAL GO** para encerrar o backend atual e iniciar a próxima grande entrega.

O critério do responsável é não declarar GO com requisito obrigatório do backend atual sem
implementação ou validação. A revisão encontrou um caso, o teste de upgrade de migrations, resolvido
no `FND-14`. Com ele integrado, o que o backend atual deve fazer está implementado e validado.

As condições que restam para o GO são do responsável:

1. Aceitar as 13 entregas em revisão e decidir os 7 motivos do `ORG-04`, o ADR-019 e o VEX do
   PostgreSQL.
2. Ativar o ruleset da `main` (`EXT-06`) antes que o pipeline do frontend entre no gate. Sem ele,
   nenhum check bloqueia merge.
3. Dispensar os 3 alertas do CodeQL (`EXT-07`) pela aba Security, com o texto da revisão de
   2026-12-26.

## 11. Correções de encerramento (2026-12-26)

O responsável aceitou 12 das 13 entregas em revisão, os sete motivos do `ORG-04` e o ADR-019 (uma
instância, com revisão obrigatória antes de escalar). O `OBS-07` e o VEX do PostgreSQL ficaram para
depois das correções abaixo, todas na branch `fix/backend-closure`.

### 11.1 O que foi corrigido

| Ressalva | Correção | Prova |
|---|---|---|
| Alerta de ausência de telemetria levava mais de 8 min | O collector esquece séries 1 min depois do último envio; a regra deixou de somar a própria janela | Disparo medido em 193 s, contra 496 s antes |
| Primeira rajada de recusas depois da subida não contava | Contadores registrados em zero na subida | Disparo medido em 77 s logo depois de reiniciar; antes, nunca |
| A pilha de observabilidade não se vigiava | Prometheus coleta os cinco componentes; alertas de componente parado e de telemetria perdida; runbook próprio | Tempo parado de verdade: 127 s e 321 s |
| Alerta de saturação do pool oscilava (achado pela própria medição) | Média de 1 min no lugar do valor instantâneo | 145 s, contra 236 s antes; continua ativo até a recuperação |
| Lock do Liquibase preso sem alerta | Função restrita que devolve só um booleano, medidor na aplicação e alerta em 5 min | Lock preso de verdade: 320 s; privilégios cobrados pelo inventário |
| Laboratório de observabilidade dependia de outro | Cria a própria pessoa, a sessão e a organização | 22 verificações sobre volume novo, antes de qualquer outro laboratório |
| Limite de criação de organizações afrouxado para os laboratórios (30 e 60 por hora) | Rajada de 5 e 10 por hora; cada laboratório cria e apaga as próprias pessoas | `ProductionRateLimitsIntegrationTest` (5), com os valores empacotados; laboratório de abuso com o limite real |
| VEX afirmava que o `gosu` não era executado | Corrigido: é executado como root em cada subida; as 31 CVEs foram reavaliadas uma a uma, com prazo de reavaliação | [Evidência](../infra/security/vex/README.md); Trivy sem VEX: 33 achados; com VEX: 0, os mesmos 33 listados como suprimidos |
| 64.897 requisições ao lado de "49,2 req/s" | Conta explicada: soma de duas execuções com o aquecimento | [Performance](testing/PERFORMANCE.md), seção 3.3 |
| Modelo de ameaças e estratégia de segurança descreviam o backend como não implementado | Revisados contra o código; cinco ameaças novas (T-30 a T-34) | [Modelo de ameaças](security/threat-model/README.md): cada controle cita o teste |
| Procedimento de proteção da `main` com seis checks | Oito checks atuais | [CI/CD](operations/CI_CD_STRATEGY.md), seção 6.3.1 |

### 11.2 Percentuais (só `Concluído` conta)

| Escopo | Antes | Agora | Com o aceite do `OBS-07` |
|---|---|---|---|
| Backend funcional | 42 / 48 (87,5%) | 45 / 48 (93,8%) | 45 / 48 (93,8%) |
| Infraestrutura e segurança | 11 / 35 (31,4%) | 20 / 35 (57,1%) | 21 / 35 (60,0%) |
| Backend do P0 | 53 / 90 (58,9%) | 65 / 90 (72,2%) | 66 / 90 (73,3%) |
| P0 completo | 53 / 116 (45,7%) | 65 / 116 (56,0%) | 66 / 116 (56,9%) |
| Projeto inteiro | 53 / 127 (41,7%) | 65 / 127 (51,2%) | 66 / 127 (52,0%) |

### 11.3 As sete pendências conferidas

| Item | O que falta | Depende de quê |
|---|---|---|
| `SEC-01` | Ameaças de páginas, de pagamentos e do P1 | `WEB`, `PAY` e P1. Havia também trabalho atual pendente: o modelo estava desatualizado, corrigido nesta entrega |
| `SEC-04` | Triagem dos três alertas do CodeQL | **Só do responsável** (`EXT-07`), não de funcionalidade futura |
| `OBS-06` | Runbooks de pagamento, webhook, Redis, RabbitMQ e rollback | `PAY`, `WHK`, `CCH`, `MSG`, `REL-04` |
| `ISO-04`, `ISO-05` | Classificação e cenários adversariais das tabelas de pagamento | `PAY-02`; as tabelas atuais estão cobertas |
| `AUD-02` | Aceite | O vencimento do PRO entrou na trilha com o `PAY-06` (seção 13.18): toda ação existente está coberta, incluídas as de pagamento |
| `FND-10` | Execução no notebook de 4 GB | **Só do responsável**; a simulação passou |

### 11.4 Limites que continuam

- Alerta disparado não é notificação entregue: nenhum canal está configurado, e a queda do próprio
  Prometheus não é avisada.
- Os limites de taxa vivem na memória de uma instância: reiniciar devolve o orçamento a todos, e uma
  segunda instância o dobraria (ADR-019).
- O Trivy sem o VEX continua apontando 33 achados: nenhuma imagem oficial corrigida existia na data.

## 12. Encerramento verificado na `main` (2026-12-27)

O PR 95 foi integrado (`463af92`). Tudo abaixo foi executado de novo sobre esse commit, com a imagem
construída dele e o ambiente recriado do zero; o gate rodou já com as correções da seção 12.2, que não
tocam o código da aplicação. Comandos e saídas:
[checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-95).

### 12.1 Resultado

| Verificação | Resultado |
|---|---|
| `CI` e `CodeQL` do commit de merge | Oito checks verdes |
| Gate completo | 2.752 testes (1.447 unitários e de arquitetura, 1.305 de integração), 0 falhas, 0 ignorados |
| 12 laboratórios | 446 verificações, 0 falhas |
| Disparo real dos alertas | Os 10 dispararam e limparam dentro do esperado; dois defeitos achados e corrigidos (12.2) |
| Recuperação do banco | 29 verificações, 14 recusas esperadas |
| Gitleaks, clone limpo | 234 commits, nenhum segredo |
| Trivy, imagem da aplicação | 0 achados altos ou críticos com correção |
| Trivy, PostgreSQL | Sem VEX: 33 achados; com VEX: 0, com os 33 listados |

### 12.2 O que mudou desde a seção 11

A repetição achou dois defeitos, corrigidos na branch `test/backend-closure-verification`, junto deste
registro:

- **Regras de alerta:** as recusas por limite (`429`) entravam no cálculo da taxa de erros e da
  latência, e um cliente insistente poderia esconder uma queda do banco. As duas regras e os dois
  painéis deixaram de contá-las.
- **Laboratório de alertas:** na recuperação, os leitores passavam do limite da própria pessoa, e a
  verificação final dependia de sorte. Agora ficam abaixo dele; o limite de produção não mudou.

A `main` está protegida (`EXT-06`): PR obrigatório, oito checks, branch atualizada e nenhuma exceção.
Com isso o `FND-08` deixou de estar bloqueado e aguarda aceite. Do `EXT-06` falta só habilitar o relato
privado de vulnerabilidades.

### 12.3 Percentuais

Nenhum item foi aceito desde a seção 11, então nada muda ainda. O aceite do `OBS-07` e do `FND-08` levaria a:

| Escopo | Hoje | Com os dois aceites |
|---|---|---|
| Backend funcional | 45 / 48 (93,8%) | 45 / 48 (93,8%) |
| Infraestrutura e segurança | 20 / 35 (57,1%) | 22 / 35 (62,9%) |
| Backend do P0 | 65 / 90 (72,2%) | 67 / 90 (74,4%) |
| P0 completo | 65 / 116 (56,0%) | 67 / 116 (57,8%) |
| Projeto inteiro | 65 / 127 (51,2%) | 67 / 127 (52,8%) |

### 12.4 O que resta, só do responsável

| Item | Ação | Trava o frontend? |
|---|---|---|
| `OBS-07`, `FND-08` e VEX do PostgreSQL | Aceitar ou recusar | Sim, por decisão do responsável de encerrar o backend antes |
| `EXT-07` | Triar os três alertas do CodeQL na aba Security; a API recusa a leitura à sessão, então o estado atual não foi conferido | Sim: `FND-09` e `SEC-04` dependem disso |
| ADR-010 (frontend) | Decidir | Sim: o frontend parte dele |
| `EXT-06`, parte final | Habilitar o relato privado de vulnerabilidades | Não |
| `FND-10` | Medir no notebook de 4 GB | Não; a simulação passou |
| ADR-008 e ADR-009 | Decidir antes do processamento assíncrono e do cache | Não |

### 12.5 Parecer de prontidão para o frontend

**CONDITIONAL GO.** Nenhum requisito do backend atual está sem implementação ou validação, e nenhum
defeito bloqueador é conhecido. As condições são as três primeiras linhas da tabela acima, todas de
decisão ou ação do responsável; nenhuma exige código. Pagamentos, frontend e processamento assíncrono
seguem sem autorização.

## 13. Aceites de 2026-12-27 e início do frontend

Registro dos aceites dados pelo responsável depois da seção 12 e do efeito deles nos indicadores.
Nada nesta seção altera código do backend além do que o `WEB-01` precisou para servir a interface
(seção 13.3), do que o `WEB-04` precisou para identificar a pessoa e servir as páginas novas
(seção 13.6), das páginas que o `WEB-06`, o `WEB-07`, o `WEB-08` e o `WEB-10` acrescentaram ao
catálogo (seções 13.7, 13.8, 13.10 e 13.11) e da rota de resumo que o `WEB-05` criou para o dashboard
(seção 13.9).

### 13.1 Aceites e decisões

| Item | Decisão | Condição ou limite registrado |
|---|---|---|
| `OBS-07` | Aceito | Três limitações continuam documentadas: sem notificação externa, sem vigilância do próprio Prometheus, recuperação do alerta de reinício não medida |
| `FND-08` | Aceito, condicionado à prova de que as regras estão aplicadas à `main` | Condição cumprida: confirmado pela API em 2026-12-27 (ruleset ativo, sem exceção, quatro regras, oito checks, branch atualizada exigida). O bloqueio por um check vermelho de verdade ainda não foi observado |
| VEX do PostgreSQL | Aceito de forma condicionada | Só para o digest analisado; reavaliação até 2027-01-25; mudança de digest, vulnerabilidade nova ou evidência divergente exige nova avaliação. Achado suprimido não é vulnerabilidade corrigida. O `SEC-04` continua em andamento por causa do `EXT-07` |
| ADR-010 | Aceito | Dois refinamentos de implementação registrados no próprio ADR |
| ADR-008 | Aceito como direção | Implementação só depois do aceite do P0 |
| ADR-009 | Aceito com condição | Só com necessidade medida; nunca como autoridade |
| Regras comerciais e divergências financeiras | Decididas (`GOV-38`, `GOV-39`) | Sem cobrança real; retenção definitiva pendente antes de produção; débito com 3DS condicionado a `GOV-22` |
| Reconciliação no P0 e resumo do dashboard | Autorizados (`GOV-40`, `GOV-41`) | Agendador dentro da aplicação, com proteção no banco |

### 13.2 Indicadores (só `Concluído` conta)

| Indicador | Seção 12 | Agora, com `OBS-07` e `FND-08` aceitos | Se o `WEB-01` for aceito | Se `WEB-01` e `WEB-02` forem aceitos | Se `WEB-01`, `WEB-02` e `WEB-03` forem aceitos |
|---|---|---|---|---|---|
| Backend funcional | 45 / 48 (93,8%) | 45 / 48 (93,8%) | 45 / 48 (93,8%) | 45 / 48 (93,8%) | 45 / 48 (93,8%) |
| Backend do P0 | 65 / 90 (72,2%) | 67 / 90 (74,4%) | 67 / 90 (74,4%) | 67 / 90 (74,4%) | 67 / 90 (74,4%) |
| P0 completo | 65 / 116 (56,0%) | 67 / 116 (57,8%) | 68 / 116 (58,6%) | 69 / 116 (59,5%) | 70 / 116 (60,3%) |
| Projeto completo | 65 / 127 (51,2%) | 67 / 127 (52,8%) | 68 / 127 (53,5%) | 69 / 127 (54,3%) | 70 / 127 (55,1%) |

As três últimas colunas são projeção, não resultado. O `WEB-01`, o `WEB-02`, o `WEB-03` e o
`WEB-04` foram integrados na `main` pelo responsável em 2026-12-27 (PRs 97 a 100, merges `6915497`,
`9bbfc1a`, `1c53173` e `54a1647`), mas o aceite formal de nenhum dos quatro foi registrado: nenhum
conta ainda. Com o aceite também do `WEB-04`, o P0 completo iria a 71 / 116 (61,2%) e o projeto
completo a 71 / 127 (55,9%). Os pipelines dos três primeiros merges ficaram verdes; no do quarto,
um teste de navegador falhou por um defeito do verificador de acessibilidade dos próprios testes,
e não de uma tela (causa e correção no
[checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-100)), corrigido pelo PR 101,
cujo merge (`2b479b9`) tem o pipeline verde. Dentro do backend
do P0, infraestrutura e segurança passaram de 20 para 22 de 35 (62,9%). Os três itens funcionais que
faltam (`ISO-04`, `ISO-05` e `AUD-02`) fecham com as tabelas e os eventos de pagamentos.

### 13.3 O que o `WEB-01` mudou no backend

| Mudança | Por quê | Prova |
|---|---|---|
| Cadeia de segurança das páginas (ordem 4), pública e só de leitura | C2: a interface precisa de uma página que abra sem sessão | 52 testes de entrega; revisão de CSRF na [seção 5.3 das cadeias HTTP](security/HTTP_SECURITY_CHAINS.md) |
| Destino fixo depois do login (`/home`) | C1 | `BrowserLoginIntegrationTest`; teste de navegador com o Keycloak real |
| Catálogo fechado de páginas, com verificação de integridade na subida | A aplicação não deve subir com a interface pela metade, nem servir arquivo fora do build | `WebFrontendConfigurationTest`, `StaticPageHandlerTest` |
| Regras de alerta e painéis sem as páginas no total | As páginas diluiriam a taxa de erro e a latência | Cenários do `promtool` e teste de guarda |

Os contratos da API do navegador e da API de integração não mudaram, e o arquivo
`openapi/nexus-api.yaml` não foi tocado.

### 13.4 O que o `WEB-02` mudou no backend

Nada. A entrega é só de interface e de documentação: nenhuma classe, migration, configuração ou
arquivo de contrato foi alterado. O cliente HTTP foi escrito sobre os contratos que já existiam e
provado contra a aplicação real, sem simulação
([registro](PROJECT_CHECKLIST.md#cliente-http-e-componentes-compartilhados-web-02)): o token CSRF
emitido pela aplicação é aceito nas alterações, a leitura devolve `ETag` forte, a versão antiga
recebe `412 organization.version_mismatch`, a falta de versão recebe
`428 request.precondition_required`, a lista de auditoria é percorrida por cursor, o cursor
recusado recebe `400` com o código da lista, a organização alheia recebe `404 tenant.not_found` e a
requisição sem sessão recebe `401 auth.authentication_required`. Nenhuma divergência entre o
contrato e o comportamento apareceu.

### 13.5 O que o `WEB-03` mudou no backend

Nada. A landing page é um documento estático que a aplicação já servia em `/`: o endereço estava
no catálogo de páginas desde o `WEB-01`, e a política de conteúdo, o cache e as cadeias de
segurança são os mesmos. Nenhuma classe, migration, configuração ou arquivo de contrato foi
alterado, e a página não chama a API para um visitante sem sessão. O que ela afirma sobre o
backend (limites dos planos, papéis, convites, auditoria e separação por organização) foi
conferido contra as fontes listadas na [interface web](architecture/WEB_FRONTEND.md), seção 3.1.

### 13.6 O que o `WEB-04` mudou no backend

Duas coisas, ambas pequenas, e nenhuma regra de negócio.

| Mudança | Por quê | Onde |
|---|---|---|
| `GET /app/api/v1/session` passa a publicar `displayName` (texto ou `null`) | O cabeçalho da interface identifica a pessoa pelo nome. O valor é o que a plataforma gravou no login (`GOV-27`, ADR-015), já validado e limitado pelo domínio; não é a claim crua, e a resposta continua sem token, sem subject e sem e-mail | `RegisteredIdentity`, `DefaultRegisterIdentityUseCase`, `AuthenticatedBrowserUser`, `SessionResponse`, `SessionController`, `openapi/nexus-api.yaml` |
| Quatro páginas novas no catálogo de páginas estáticas: `/organizations`, `/new-organization`, `/overview` e `/invitation` | A aplicação só serve página que está no catálogo, com a mesma política de conteúdo, o mesmo cache e a mesma cadeia de segurança das existentes; ela recusa subir se o build não trouxer alguma | `StaticPage`, fixtures em `backend/src/test/resources/web-fixture/` |

O nome viaja dentro do principal guardado na sessão, e por isso vale pelo login: mudou no provedor,
aparece no login seguinte. A versão de serialização do principal mudou, o que não tem efeito
prático porque a sessão fica na memória da instância e não sobrevive a um reinício (ADR-004).

Nenhuma migration, nenhuma tabela, nenhuma permissão e nenhuma rota de negócio nova. Os seletores
das regras de alerta e do painel, que deixam as páginas estáticas fora das taxas de erro e de
latência da API, ganharam os quatro endereços. O destino depois do login continua fixo em `/home`:
quem decide para onde a pessoa vai é a página de início, com o que a API responde.

**O risco `R-19` nas duas telas que gravam.** As telas foram desenhadas antes da correção, para não
depender dela (corrigido depois: seção 13.23):

- **Criação de organização.** O pedido leva `Idempotency-Key`. Se a resposta se perder depois de
  um `COMMIT` que na verdade ocorreu, o reenvio com a mesma chave devolve a organização já criada,
  em vez de criar outra. A tela orienta a enviar de novo sem alterar os dados.
- **Aceite de convite.** Não há chave de idempotência, e não precisa: o convite é de uso único. Se
  o aceite foi gravado e a resposta se perdeu, a nova tentativa recebe `409 invitation.not_pending`,
  e a tela diz que, se a pessoa já aceitou, a organização está na lista dela.

Nos dois casos a pessoa chegava ao estado certo, mas depois de uma mensagem de erro que não
precisaria existir.

### 13.7 O que o `WEB-06` mudou no backend

Uma página a mais no catálogo, e nada além disso. A tela de membros e convites usa os contratos
que o backend já publicava (`ACC-02`, `ACC-03`, `ACC-04` e `GOV-33`), sem nenhuma alteração neles.

| Mudança | Por quê | Onde |
|---|---|---|
| `/members` no catálogo de páginas estáticas | A aplicação só serve página que está no catálogo, com a mesma política de conteúdo, o mesmo cache e a mesma cadeia de segurança das existentes, e recusa subir se o build não trouxer `members.html` | `StaticPage`, fixture `web-fixture/members.html`, `StaticPageDeliveryIntegrationTest` (de 77 para 88 testes), `WebFrontendConfigurationTest` |
| `/members` nos seletores que separam página estática de tráfego de negócio | As taxas de erro e de latência da API não contam a entrega de páginas | `infra/observability/prometheus/alerts.yml`, painel `nexus-overview.json`, com o teste de guarda que confere os dois contra o catálogo |
| `/members` na lista de páginas do smoke test | A imagem empacotada sem a página nova não passa | `scripts/smoke-test.sh` (seção da interface: de 16 para 18 verificações) |

Nenhuma migration, nenhuma tabela, nenhuma permissão, nenhuma rota e nenhuma mudança no contrato
OpenAPI. O que a página oferece segue o papel lido da API, mas quem decide cada pedido continua
sendo o backend: a matriz de permissões, a proteção do último proprietário, a revogação de convites
na perda de autoridade e a desatribuição de tarefas não foram tocadas.

**O risco `R-19` nas alterações da tela de membros.** Nenhuma delas leva `Idempotency-Key`, e a tela
não repete nenhuma sozinha. Depois de qualquer falha de uma alteração, as listas são lidas de novo
(quando o diálogo fecha, ou na hora, para os botões de uma linha), que é como a pessoa descobre o
que aconteceu. O que a protege é a releitura e a recusa de uma repetição. Desde a correção do `R-19`
(seção 13.23) a tela também diz o que a leitura mostrou.

- **Alterar papel e remover.** Se a alteração foi gravada e a resposta se perdeu, a lista
  relida mostra o papel novo ou a pessoa entre os removidos. Repetir a remoção responde
  `409 organization.membership_already_revoked`, e a tela diz que a pessoa já foi removida.
- **Revogar convite.** A lista relida mostra "Revogado"; repetir responde `409 invitation.not_pending`.
- **Criar convite.** É o caso com custo real: se o convite foi gravado e a resposta se perdeu, o
  link, que o backend entrega uma única vez, não chega a ninguém. O convite aparece como pendente na
  lista relida, uma nova criação para o mesmo e-mail responde `409 invitation.already_pending`, e o
  caminho é revogar e criar outro. Nada fica inconsistente, mas a pessoa refaz o trabalho.

Uma observação desta entrega, sem mudança de código: no ambiente real, a repetição idempotente de
uma criação de organização foi contada pelo limite de criações como qualquer tentativa
([limites](security/RATE_LIMITING.md)). Com o limite esgotado, quem reenvia com a mesma chave
depois de uma resposta perdida recebe `429` em vez da organização já criada, e precisa esperar para
repetir. Os testes contra o ambiente real passaram a tratar essa recusa como caso previsto, sem
relaxar o limite.

### 13.8 O que o `WEB-07` mudou no backend (primeira parte: projetos)

Duas páginas a mais no catálogo, e nada além disso. As telas de projetos usam os contratos que o
backend já publicava (`PRJ-01` a `PRJ-05`, `ENT-05` e a lista de pessoas de `ACC-02`), sem nenhuma
alteração neles.

| Mudança | Por quê | Onde |
|---|---|---|
| `/projects` e `/project` no catálogo de páginas estáticas | O mesmo motivo da seção 13.7: só é servida a página do catálogo, com a política, o cache e a cadeia de segurança das existentes | `StaticPage`, fixtures `web-fixture/projects.html` e `web-fixture/project.html`, `StaticPageDeliveryIntegrationTest` (de 88 para 106 testes), `WebFrontendConfigurationTest` |
| Os dois endereços nos seletores que separam página estática de tráfego de negócio | As taxas de erro e de latência da API não contam a entrega de páginas | `infra/observability/prometheus/alerts.yml`, painel `nexus-overview.json`, com o teste de guarda que confere os dois contra o catálogo |
| Os dois endereços na lista de páginas do smoke test | A imagem empacotada sem as páginas novas não passa | `scripts/smoke-test.sh` (seção da interface: de 18 para 22 verificações) |

Nenhuma migration, nenhuma tabela, nenhuma permissão, nenhuma rota e nenhuma mudança no contrato
OpenAPI. A cota, a versão, a visibilidade do projeto e quem pode alterá-lo continuam decididas no
backend; a tela nunca impede uma criação pelos números que mostra.

**O risco `R-19` nas alterações de projeto.** Uma alteração pode ter sido gravada e a resposta se
perder. A tela não repete nada sozinha, lê de novo depois de qualquer falha, e o que acontece se a
pessoa repetir depende da operação:

- **Editar e arquivar** levam a versão (`If-Match`). Se a primeira foi gravada, a repetição sobre a
  versão antiga responde `412`, e a tela mostra a versão atual. Nada é aplicado duas vezes.
- **Adicionar e remover participante** são idempotentes: repetir responde `204` e não muda nada.
- **Criar** é o caso com custo real: a rota não aceita chave de idempotência, e uma repetição depois
  de uma gravação confirmada cria um segundo projeto, que ocupa outra vaga do plano. Desde a
  correção do `R-19` (seção 13.23) o diálogo procura o projeto antes de a pessoa decidir. Um segundo
  projeto criado por engano pode ser arquivado, o que devolve a vaga.

**Segunda parte, tarefas.** Nenhuma mudança no backend: nem no catálogo de páginas, porque as
tarefas ficam na página do projeto. A tela usa os contratos de `TSK-01` a `TSK-04` como estão. O que o
`R-19` significa em cada operação sobre uma tarefa:

- **Editar, atribuir e mudar a situação** levam a versão. Repetir sobre a versão antiga responde `412`
  (ou `409 task.invalid_transition`), e a tela mostra a versão atual. Nada é aplicado duas vezes.
- **Criar** tem o mesmo problema da criação de projeto, sem o custo de uma vaga do plano: uma repetição
  depois de uma gravação confirmada cria uma segunda tarefa igual. As tarefas são lidas de novo quando o
  diálogo fecha, e a duplicada, que não pode ser apagada, pode ser cancelada.

### 13.9 O que o `WEB-05` mudou no backend

Uma rota de leitura nova, autorizada em 2026-12-27 (`GOV-41`):
`GET /app/api/v1/organizations/{tenantId}/summary?today=AAAA-MM-DD`. É a primeira rota de negócio
criada desde o encerramento do backend. Contrato, decisões e medições:
[resumo da organização](architecture/ORGANIZATION_SUMMARY.md).

| Condição do `GOV-41` | Como é cumprida | Prova |
|---|---|---|
| Respeitar tenant e permissões | A organização vem da rota e é conferida pela membership; o recorte dos projetos é decidido pela matriz e usa o mesmo predicado SQL da lista de projetos | Matriz de chamadores (28 rotas × 12 chamadores: 336 combinações, eram 324), organização alheia nunca contada, inclusive para quem pertence às duas |
| Consultas eficientes, sem N+1 e sem carregar páginas | Uma instrução conta projetos e tarefas, outra os membros, na mesma transação de leitura; o número de instruções não depende do número de projetos | `EXPLAIN` com 1.053.500 tarefas: até 17,6 ms no maior caso; teste que limita as linhas examinadas às da própria organização |
| Não revelar projeto sem autorização | Quem lê só os próprios projetos recebe totais só deles, e a resposta diz qual foi o recorte; o leitor recebe `null` no número de membros | Testes por papel em PostgreSQL real; 19 de 19 mutações do código detectadas |
| Contrato atualizado | `openapi/nexus-api.yaml` regenerado, com o teste de conformidade da resposta | `OpenApiContractIntegrationTest`, `OpenApiResponseConformanceIntegrationTest` |

Nenhuma migration, nenhuma tabela, nenhum índice e nenhuma permissão nova. O índice
`tasks (tenant_id, status)`, que o modelo relacional propunha para estes totais, foi medido e não
criado, porque o planejador não o usa em três dos quatro casos. `organizations` ganhou o caso de uso
`CountCollaboratorsUseCase`: `projects` pede o número e continua sem ler a tabela de memberships. A API
de integração não muda. O gate passou de 2.893 para 2.953 testes (26 unitários e 34 de integração a
mais).

O `R-19` não se aplica à rota, que só lê. O dashboard também não grava nada: os atalhos levam à página
dona da criação.

### 13.10 O que o `WEB-08` mudou no backend

Uma página a mais no catálogo de páginas e um teste a mais no de planos. A tela de plano e consumo usa
as duas rotas do `ENT-05`, sem nenhuma alteração nelas.

| Mudança | Por quê | Onde |
|---|---|---|
| `/plan` no catálogo de páginas estáticas | Só é servida a página do catálogo, com a política, o cache e a cadeia de segurança das existentes (seções 13.7 e 13.8) | `StaticPage`, fixture `web-fixture/plan.html`, `StaticPageDeliveryIntegrationTest` (de 106 para 116 testes), `WebFrontendConfigurationTest` |
| `/plan` nos seletores que separam página estática de tráfego de negócio | As taxas de erro e de latência da API não contam a entrega de páginas | `infra/observability/prometheus/alerts.yml`, painel `nexus-overview.json`, com o teste de guarda que confere os dois contra o catálogo |
| `/plan` na lista de páginas do smoke test | A imagem empacotada sem a página nova não passa | `scripts/smoke-test.sh` (seção da interface: de 22 para 24 verificações) |
| Os limites que as telas apresentam são comparados com o catálogo gravado | Nenhuma rota publica o catálogo, então a interface tem a própria cópia. Uma migration que mude um limite sem mudar a tela passa a falhar o gate | `PlanCatalogIntegrationTest` (de 4 para 5 testes); `frontend/src/shared/utils/plans.js` declarado como entrada de `integrationTest` |

Nenhuma migration, nenhuma tabela, nenhuma permissão, nenhuma rota e nenhuma mudança no contrato
OpenAPI. A página só lê: o `R-19` não se aplica a ela, e nenhuma ação dela ativa um plano.

Uma observação sobre o contrato, sem mudança de código: as duas rotas do `ENT-05` respondem pela mesma
regra, mas são duas requisições, e um período PRO que termina entre elas aparece como PRO numa e como
FREE na outra. A tela compara as duas e pede uma nova leitura quando diferem
([planos e limites](architecture/ENTITLEMENTS.md), seção 3.4).

### 13.11 O que o `WEB-10` mudou no backend

**Primeira parte (PR 107): só o catálogo de páginas.** A auditoria e as configurações da interface usam as
rotas do `AUD-03` e do `ORG-03`, sem nenhuma alteração nelas.

| Mudança | Por quê | Onde |
|---|---|---|
| `/audit` e `/settings` no catálogo de páginas estáticas | Só é servida a página do catálogo, com a política, o cache e a cadeia de segurança das existentes (seção 13.10) | `StaticPage`, fixtures `web-fixture/audit.html` e `settings.html`, `StaticPageDeliveryIntegrationTest` (de 116 para 136 testes), `WebFrontendConfigurationTest` |
| Os dois endereços nos seletores que separam página estática de tráfego de negócio | As taxas de erro e de latência da API não contam a entrega de páginas | `infra/observability/prometheus/alerts.yml`, painel `nexus-overview.json`, com o teste de guarda que confere os dois contra o catálogo |
| Os dois endereços na lista de páginas do smoke test | A imagem empacotada sem uma das páginas não passa | `scripts/smoke-test.sh` (seção da interface: de 24 para 28 verificações) |

Nenhuma migration, nenhuma tabela, nenhuma permissão, nenhuma rota e nenhuma mudança no contrato OpenAPI.

O `R-19` alcança a alteração do nome, com efeito menor que nas criações: se a resposta de um nome já gravado
se perde, um segundo envio leva a versão antiga e recebe `412`. Nada é gravado duas vezes. Desde a correção
(seção 13.23) a tela lê a organização e, se ela já tem o nome digitado, dá a alteração como feita.

**Segunda parte: a mesma recusa, em dois formatos.** A falha no retorno do login, o endereço fora do
catálogo e a indisponibilidade respondiam Problem Details em JSON também a quem está navegando. Agora quem
abre o endereço num navegador recebe uma página; status, cabeçalhos da falha, cookies, log e métrica são os
mesmos ([catálogo de erros](api/ERROR_CATALOG.md), seção 1).

| Mudança | Por quê | Onde |
|---|---|---|
| Escolha do formato, num ponto só, depois de a recusa estar decidida | Nenhuma cadeia, matcher ou regra de autorização muda. As APIs e os endereços operacionais continuam só em JSON | `ProblemRepresentation`, `BrowserNavigation`, chamados por `GlobalProblemHandler` e `ContainerErrorController` |
| Os três documentos lidos do build da interface na subida e mantidos em memória | A página de indisponibilidade não pode depender de nada que também esteja falhando; faltando um deles, a aplicação recusa subir | `ErrorPage`, `ErrorPages`, `BuiltInterface` |
| Cabeçalhos de segurança nas recusas anteriores às cadeias | **Defeito que já existia:** a recusa do firewall HTTP e a do limite de corpo (`413`) saíam sem nenhum deles, em JSON inclusive | `ApiResponseHeaders.addMissingTo`, chamado por `ContainerErrorController` e `ProblemTranslationFilter` |
| O método que o cliente enviou, também durante o dispatch de erro | **Defeito que já existia:** o log de uma recusa do firewall dizia sempre `method=GET` | `OriginalRequest`, usado por `ProblemLogger`, `ProblemDetailFactory` e `BrowserNavigation` |

Nenhuma migration, tabela, permissão ou rota nova, e nenhuma mudança no contrato OpenAPI, que descreve as
APIs.

### 13.12 O que a abertura dos pagamentos mudou no backend (`PAY-00`, `PAY-01`)

| Mudança | Por quê | Onde |
|---|---|---|
| Preço, moeda e período em `plans`, legíveis pela role da aplicação e ainda sem nenhuma escrita | O preço é decidido pelo servidor (`GOV-38`). O banco recusa um plano pago sem as três condições e um plano grátis com qualquer uma delas | Changeset `entitlements/plan-price-and-period.sql`, `Plan`, `PaidTerms`, `JdbcPlanCatalog`, `PlanCatalogIntegrationTest` |
| Espera por lock limitada na migration | Alterar uma tabela lida pela quota de projetos poderia parar as criações atrás de uma transação longa | O mesmo changeset; regra para as próximas em `.junie/guidelines_database.md`, seção 3 |
| `Money` em centavos inteiros, com a moeda | Nunca `float` ou `double`; um valor em outra moeda é diferente, e não igual por engano | `shared.domain.money` |
| Domínio da cobrança | Máquina de estados fechada, regras próprias do Pix e dos cartões, um único caminho para `CONFIRMED` e nenhum dinheiro recebido descartado | `payments.domain.payment`, `PaymentRulesTest` |

Só o domínio e o catálogo: nenhuma tabela de pagamentos, rota, permissão ou chamada ao provedor, e nenhuma
mudança no contrato OpenAPI. O código `payment.invalid_transition` está no catálogo de erros, sem rota que
o devolva. Os indicadores não mudam: nenhum item foi concluído.

### 13.13 O que a persistência de pagamentos mudou no backend (`PAY-02`)

| Mudança | Por quê | Onde |
|---|---|---|
| Três tabelas novas, todas com RLS habilitado e forçado: `payments`, `payment_status_changes`, `payment_divergences` | Um pagamento existe aqui antes de o provedor ser chamado; o histórico e o dinheiro que não cabe na cobrança não podem depender da memória da aplicação | Changeset `payments/payments.sql`, [pagamentos](architecture/PAYMENTS.md) |
| Idempotência e cobrança única em aberto por organização como constraints | Só o banco vê todas as requisições simultâneas | `payments_idempotency_key_once`, `payments_one_open_per_organization`, `PaymentStoreIntegrationTest` |
| Desfecho definitivo, só transições que existem e nada financeiro apagado, por trigger | O dano seria dinheiro: uma confirmação desfeita, uma segunda cobrança liberada ou uma evidência perdida | `payments_guard_change`, `payments_protect_records` |
| Chave de idempotência e impressão da requisição em `shared.domain.idempotency` | Criar organização e comprar o PRO usam a mesma regra; duas cópias divergiriam. O código de erro publicado e as impressões já gravadas não mudaram | `IdempotencyKey`, `RequestFingerprint`, `ProvisioningFingerprint`, `PurchaseFingerprint` |
| **Defeito que já existia, em teste:** dois limites de `RuntimeQueryPlansIntegrationTest` dependiam da ordem das suítes | O dataset fazia de ler a tabela inteira um plano sensato; o pipeline podia ficar vermelho sem defeito no produto | [Garantia de isolamento](architecture/ISOLATION_ASSURANCE.md), seção 3 |

Nenhuma rota, permissão, evento de auditoria ou chamada ao provedor, e nenhuma mudança no contrato OpenAPI.
Os indicadores não mudam: nenhum item foi concluído.

### 13.14 O que a contratação mudou no backend (`PAY-03`)

| Mudança | Por quê | Onde |
|---|---|---|
| Duas rotas novas, só para o Proprietário: contratar e consultar uma cobrança | A jornada de compra começa aqui; o plano ainda não muda | `PaymentAPI`, `DefaultCreatePaymentUseCase`, [pagamentos](architecture/PAYMENTS.md), seção 2 |
| A chamada ao provedor fica fora de qualquer transação | Um provedor lento esgotaria as conexões de todas as organizações | `PaymentCreationIntegrationTest`, com mais contratações do que conexões |
| Porta `PaymentGateway` com cinco respostas possíveis, e um provedor simulado que a aplicação recusa em endereço público | Vender sem cobrar é o pior engano possível aqui: a trava não depende de alguém lembrar de um profile | `PaymentsConfiguration`, `LaboratoryAddress`, `PaymentProviderSelectionTest` |
| `entitlements` publica o preço sob o lock do plano e a pergunta "há período pago em vigor?" | O preço e a vigência continuam com um dono só | `LockProPlanOfferUseCase`, `IsPaidPlanInForceUseCase` |
| **A consulta geral da auditoria deixou de poder mostrar eventos financeiros** | Ela também é do Administrador, que não vê nada financeiro. Os eventos são gravados e filtrados na instrução SQL | `AuditAction.financial()`, `JdbcAuditTrailQueries`, [auditoria](architecture/AUDIT.md), seção 5.1 |
| Nono limite de requisições: contratações por pessoa | Contratar em massa é o jeito de testar cartões roubados | `payment-creation`, [limitação](security/RATE_LIMITING.md) |
| Métrica por chamada ao provedor, aviso quando ninguém sabe se a cobrança existe, e a referência de cada cobrança no log antes de o banco gravá-la | A dúvida bloqueia a organização e pede alguém; e o provedor só responde por essa referência | `ObservedPaymentGateway`, [observabilidade](operations/OBSERVABILITY.md) |

O contrato OpenAPI ganhou as duas rotas; nas existentes, só a descrição da auditoria mudou. Nenhuma migration.
Ficou um risco a resolver antes do provedor real, o `R-20`: trocar de meio sem perguntar se o Pix acabou de ser pago. A
correção foi aprovada em 2026-12-30 (`GOV-43`) e está na seção 13.21.
Os indicadores não mudam: nenhum item foi concluído.

### 13.15 O que a confirmação mudou no backend (`PAY-04`)

| Mudança | Por quê | Onde |
|---|---|---|
| Uma rotina que confirma um pagamento: pergunta ao provedor sem transação aberta e aplica a resposta numa transação só | Pagamento confirmado sem plano, ou plano sem pagamento, seriam os dois piores estados possíveis | `DefaultConfirmPaymentUseCase`, `PaymentConfirmationIntegrationTest`, [pagamentos](architecture/PAYMENTS.md), seção 3 |
| A porta do provedor recusa uma chamada feita com transação aberta | Uma transação esperando o provedor seguraria conexão e locks, e a transação do tenant é compartilhada em silêncio por quem roda dentro dela: um comentário não bastava | `NoOpenTransaction`, `ObservedPaymentGateway` |
| Quem chama não diz que foi pago: só entrega o identificador | A notificação, a reconciliação e a página poderão disparar a mesma rotina sem que nenhuma precise ser confiável | `ConfirmPaymentCommand` |
| `entitlements` ativa o período PRO, e só a pedido da confirmação | O plano continua com um dono só. Uma fonte única do período: 30 dias a partir da hora da confirmação | `ActivateSubscriptionUseCase`, `subscriptions.payment_id` |
| Um período por pagamento, da mesma organização, sempre com pagamento e com fim, como constraints | Se os locks falharem um dia, o banco recusa o segundo período | Changeset `entitlements/paid-period-of-a-payment.sql`, `PaidPeriodPersistenceIntegrationTest` |
| Dinheiro que não corresponde ao esperado (duplicado, tardio, de outro valor) nunca ativa nada e nunca se perde | Decisão do responsável (`GOV-39`): registrar e encaminhar para devolução | `payment_divergences`, evento `payment.divergence_detected`, `WARN` depois do commit |
| **A trilha de auditoria passou a ter um autor que não é uma pessoa: a plataforma** (`SYSTEM`) | Ninguém da organização confirma um pagamento; atribuir a confirmação a quem contratou seria registrar algo que a pessoa não fez | Changeset `audit/audit-events-system-actor.sql`: o banco marca o autor pela ausência de identidade; a aplicação não pode escolhê-lo |
| O verificador de recuperação procura pagamento sem período e período sem pagamento | Um restore que perdesse um dos dois deixaria um cliente que pagou sem o plano | `verify-restored-database.sh`, `recovery-lab.sh` |

Nenhuma rota nova. No contrato OpenAPI, só a trilha de auditoria mudou: o autor `SYSTEM` e a ação
`subscription.activated`, visível para Proprietário e Administrador, que diz que o plano mudou e nunca qual
pagamento o mudou. Três changesets, em dois arquivos novos. Os indicadores não mudam: nenhum item foi concluído.

### 13.16 O que a reconciliação mudou no backend (`PAY-06`, primeira parte)

| Mudança | Por quê | Onde |
|---|---|---|
| **A aplicação passou a ter uma rotina agendada**, a primeira: a cada 10 s pergunta ao provedor pelos pagamentos cuja consulta venceu | Uma resposta perdida ou uma notificação que não chega não podem deixar o cliente que pagou sem o plano. Decisão do responsável (`GOV-40`): agendador mínimo no P0, sem RabbitMQ | `PaymentReconciliationJob`, `DefaultReconcilePaymentUseCase`, [pagamentos](architecture/PAYMENTS.md), seção 4 |
| A fila é uma tabela, e a proteção contra concorrência é o lock da linha | Vale com duas instâncias, sem lock em memória. A próxima consulta é gravada antes da chamada: uma queda adia o pagamento, nunca o perde | `payment_checks`, changesets de `payments/payment-checks.sql`, `PaymentReconciliationIntegrationTest` |
| **Um contexto de organização sem pessoa** | Só um membro ativo obtinha um contexto, e a rotina não é ninguém. Vem sem papel e sem permissão, só para a rotina, que só o agendador chama, por duas regras ArchUnit | `SystemTenantAccess`, [contexto de tenant](architecture/TENANT_TRANSACTION_CONTEXT.md), seção 4 |
| **Duas funções restritas leem mais de uma organização**: a que lista identificadores do que está vencido e a que conta pagamentos sem desfecho | A rotina precisa descobrir em quais organizações há trabalho sem que a role de runtime atravesse o RLS. Emenda ao ADR-013, **a confirmar pelo responsável** | `lookup.payments_to_check`, `lookup.overdue_payments`, [ADR-013](adr/ADR-013-lookup-function-ownership.md) |
| O Pix que ninguém pagou vence dois minutos depois do prazo e libera a organização; por mais 24 h a rotina ainda pergunta por ele | Sem isso a organização ficaria presa. Dinheiro tardio não pode passar sem ser visto (`GOV-39`) | `Payment.expire`, `PaymentCheck` |
| Ler um pagamento em aberto antecipa a consulta dele; a leitura nunca chama o provedor | Quem acabou de pagar vê a confirmação em segundos, sem que o navegador confirme nada nem dite o ritmo das chamadas | `DefaultGetPaymentUseCase` |
| Dois alertas, painéis e runbook | Dinheiro sem dono precisa de alguém avisado antes do cliente reclamar | `alerts.yml`, [runbook](operations/runbooks/payment-without-outcome.md) |
| O verificador de recuperação exige que todo pagamento sem desfecho tenha consulta marcada | Um restore que perdesse a fila deixaria pagamentos que ninguém mais consulta | `verify-restored-database.sh`, `recovery-lab.sh` |

Nenhuma rota nova e nenhuma mudança de contrato. Cinco changesets, num arquivo novo. Os indicadores não mudam: o
`PAY-06` só termina com o tratamento operacional e a auditoria do fim do PRO.

### 13.17 O que o tratamento operacional mudou no backend (`PAY-06`)

| Mudança | Por quê | Onde |
|---|---|---|
| **Uma pessoa pode registrar o que fez de um pagamento**: dinheiro que não conferiu, devolução, contestação, qual é a cobrança de um cartão cuja resposta se perdeu, ou que ele não foi cobrado | Decisão do responsável: procedimento operacional auditado no P0, sem autorização para movimentar dinheiro. Sem tela e sem rota: são funções versionadas do banco, chamadas com o login do próprio operador | `payments/payment-treatments.sql`, [runbook](operations/runbooks/payment-treatment.md), `PaymentTreatmentIntegrationTest` |
| **Duas roles novas**, separadas das do ciclo de vida das organizações | Suspender uma organização e tratar o dinheiro dela são autorizações diferentes. O dono das funções só consegue gravar `CANCELED` num pagamento e `SUSPENDED` num período: nem um defeito nelas confirma um pagamento ou inicia um plano | `infra/postgres/init/10-provision-roles.sh`, [garantia de isolamento](architecture/ISOLATION_ASSURANCE.md) |
| Devolução e contestação interrompem o período na hora | O plano vigente é o do período pago. A trilha da organização mostra que o plano foi interrompido, sem o motivo nem nada do pagamento | `record_payment_reversal`, `subscription.suspended`, [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md) |
| A cobrança informada pelo operador é uma hipótese, e a aplicação a confere no provedor | Um identificador digitado errado não pode confirmar um pagamento nem esconder a cobrança certa. Vale também para a cobrança que o pagamento já conhece, quando o dinheiro só aparece depois da última pergunta | `payment_checks.located_charge`, `DefaultConfirmPaymentUseCase` |
| **Mais uma função restrita lista linhas de várias organizações**, que a aplicação não executa | O operador trabalha para a plataforma e precisa saber onde há dinheiro parado. Entra na mesma confirmação pendente da emenda ao ADR-013 | `lookup.payments_to_treat`, [ADR-013](adr/ADR-013-lookup-function-ownership.md) |
| O Pix encerrado sem pagamento passa a ser consultado ao menos uma vez por hora, até a última pergunta | A espera dobrava sem limite. O dinheiro tardio podia levar oito horas para aparecer, e o alerta das consultas que falham, que olha três horas para trás, não veria a repetição | `PaymentCheck` |
| Dois alertas e um painel | Dinheiro parado sem tratamento, e respostas do provedor que não puderam ser aplicadas | `alerts.yml`, `PaymentsAwaitingAttentionGauges` |

Nenhuma rota nova. No contrato OpenAPI, só a ação `subscription.suspended` da trilha. Quatorze changesets, num arquivo
novo; um banco que já existe precisa das duas roles antes ([runbook](operations/runbooks/migration-failure.md)). Os
indicadores não mudam: falta a auditoria do fim do PRO.

### 13.18 O que a auditoria do fim do PRO mudou no backend (`PAY-06`)

| Mudança | Por quê | Onde |
|---|---|---|
| **O fim de um período PRO passa a ser registrado na trilha**, uma vez, normalmente até um minuto depois | Decisão D2 do ADR-012. O limite de projetos muda sem que ninguém faça nada, e a organização precisava ver quando e por quê. O plano continua mudando no instante exato, pelo cálculo de sempre: a rotina só registra | `PlanExpirationJob`, `DefaultRecordPlanExpirationUseCase`, `subscription.expired`, [planos e limites](architecture/ENTITLEMENTS.md), seção 3.3 |
| A marca do registro é uma coluna do período, gravada com o evento na mesma transação | É o que garante um evento por período com qualquer número de instâncias, sem lock em memória, e um registro que falhou volta a ser tentado | `subscriptions.expiration_recorded_at`, changesets de `entitlements/plan-expiration.sql`, `PlanExpirationIntegrationTest` |
| Quem contrata de novo registra o fim do período anterior | Sem isso, uma compra feita antes de a rotina passar deixaria a trilha fora de ordem | `RecordEndedPeriodsUseCase`, `DefaultCreatePaymentUseCase` |
| **Mais uma função restrita devolve identificadores de várias organizações** | A rotina precisa descobrir onde há trabalho sem atravessar o RLS. Só o identificador da organização sai. Entra na mesma confirmação pendente da emenda ao ADR-013 | `lookup.expirations_to_record`, [ADR-013](adr/ADR-013-lookup-function-ownership.md) |
| A role da aplicação ganhou `UPDATE` de uma coluna de `subscriptions` | Só a da marca. Plano, datas e situação continuam fora do alcance dela, e uma constraint recusa uma marca anterior ao fim do período | `EffectivePrivilegeInventoryIntegrationTest` |
| As regras de arquitetura das rotinas valem para duas rotinas, cada uma com o seu agendador | A segunda rotina também trabalha em qualquer organização sem perguntar quem pede | `ArchitectureRules` |
| O verificador de recuperação exige que todo fim registrado tenha voltado com o seu evento | Um restore que perdesse o evento manteria a marca, e o fim nunca mais seria gravado | `verify-restored-database.sh`, `recovery-lab.sh` |

Nenhuma rota nova. No contrato OpenAPI, só a ação `subscription.expired` da trilha. Três changesets, num arquivo novo,
sem role nova: um banco que já existe só precisa do job de migração. Com isto o `PAY-06` e o `AUD-02` não têm mais nada a
implementar. Os indicadores não mudam: só o aceite do responsável conclui um item.

### 13.19 O que o histórico de pagamentos mudou no backend (`PAY-10`)

| Mudança | Por quê | Onde |
|---|---|---|
| **O Proprietário lista as contratações da organização**, da mais recente para a mais antiga, por cursor | Decisão do responsável: só o Proprietário, sem dados sensíveis. O código que paga fica de fora: para retomar uma cobrança, lê-se aquele pagamento | `GET /app/api/v1/organizations/{tenantId}/payments`, `DefaultListPaymentsUseCase`, `JdbcPaymentHistory` |
| Cada pagamento traz o dinheiro que chegou e não comprou nada, e o que voltou | O desfecho é definitivo e engana sozinho: um Pix pago tarde continua vencido, e um pagamento devolvido, confirmado | [pagamentos](architecture/PAYMENTS.md), seção 2.6 |
| **A role da aplicação passa a ler colunas de `payment_divergences` e `payment_treatments`** | Só as que o Proprietário vê. A referência no provedor, o operador e o chamado continuam fora do alcance dela, e ela continua sem escrever um tratamento | `payments/payment-history.sql`, `EffectivePrivilegeInventoryIntegrationTest`, `BusinessTablesIsolationIntegrationTest` |
| Um índice na ordem da lista | Uma página lê 51 linhas de 500, em qualquer posição | `payments_history`, `RuntimeQueryPlansIntegrationTest` |
| A impressão digital que amarra um cursor à organização virou uma classe só | Eram quatro cópias do mesmo cálculo, e esta seria a quinta. O formato dos cursores não mudou | `CursorScope` |

**Extensão proposta, pendente de aprovação:** mostrar o tratamento das divergências, as devoluções e as contestações vai
além da lista literal do pedido (situação, meio, valor, data e identificadores). Sem isso o histórico enganaria; com isso,
a role da aplicação lê seis colunas de `payment_treatments`.

Uma rota nova no contrato OpenAPI, com o erro `payment.invalid_cursor`. Três changesets, num arquivo novo, sem role
nova. A tela veio depois, com o `WEB-09`. Os indicadores não mudam: só o aceite do responsável conclui um item.

### 13.20 O que as notificações do provedor mudaram no backend (`PAY-05`)

| Mudança | Por quê | Onde |
|---|---|---|
| **Um endereço recebe o que o provedor avisa**, sem sessão nem token, e só aceita o que traz a prova oficial de origem, conferida sobre os bytes que chegaram, por um mecanismo só, nomeado na configuração | O aviso acelera a confirmação e, para uma cobrança cuja criação ficou sem resposta, é o único caminho automático | `PagBankNotificationController`, `PagBankAuthenticity`, sexta cadeia de segurança |
| **A mensagem não decide nada.** Dela saem dois identificadores; a cobrança é anotada e a próxima consulta, antecipada | Um aviso forjado ou velho consegue, no máximo, uma pergunta. O endereço não chama o provedor | `DefaultReceivePaymentNotificationUseCase`, [pagamentos](architecture/PAYMENTS.md), seção 4.8 |
| Uma tabela nova, por cobrança anunciada, e não por evento | A mensagem oficial não traz identificador de evento. A tabela `payment_events` planejada não existe mais no modelo | `payment_notifications`, `payments/payment-notifications.sql` |
| **Mais duas funções restritas** localizam o pagamento, pela cobrança ou pelo nosso identificador | A organização vem da associação gravada na compra, e nunca da mensagem. Entram na mesma confirmação pendente da emenda ao ADR-013 | `lookup.payment_of_charge`, `lookup.payment_by_identifier`, [ADR-013](adr/ADR-013-lookup-function-ownership.md) |
| Uma cobrança apontada por um operador ou pelo provedor passa a ser do pagamento com qualquer resposta que a mostre como dele, e não só quando está paga | Um cartão recusado cuja resposta se perdeu bloqueava a organização até alguém agir. Agora se encerra sozinho | `DefaultConfirmPaymentUseCase` |
| A falha de uma consulta não cala as outras do mesmo pagamento, e o estorno visto numa consulta vai para o log onde é encontrado | São perguntas sobre dinheiro diferente, e a resposta pode não se repetir | `DefaultReconcilePaymentUseCase` |
| **Um corpo `multipart` deixou de escapar do limite de 64 KB** | Defeito que já estava na `main`, em todo endereço aberto: até 10 MB por requisição iam para o disco antes de qualquer conferência, e um corpo sem `boundary` respondia `500`. Achado na revisão independente desta entrega | `spring.servlet.multipart.enabled: false`, `RequestBodyLimitHttpIntegrationTest` |

O endereço fica fora do contrato OpenAPI, que é dos nossos clientes. Cinco changesets, num arquivo novo, sem role nova.
**Nenhuma notificação verdadeira chegou:** falta a conta (`EXT-03`) e uma URL pública (`EXT-04`), e qual dos dois mecanismos
de origem a conta usa só se descobre lá. Os indicadores não mudam: só o aceite do responsável conclui um item.

### 13.21 O que a troca de meio de pagamento mudou no backend (`R-20`)

| Mudança | Por quê | Onde |
|---|---|---|
| **Escolher outro meio não cancela mais a cobrança aberta.** O provedor é consultado sobre ela, sem transação aberta, e a compra é decidida de novo sobre o que ficou gravado | O código de um Pix continua podendo ser pago no provedor. Cancelar só deste lado deixava a organização pagar duas vezes | `DefaultCreatePaymentUseCase`, [ADR-007](adr/ADR-007-payment-integration-strategy.md), seção 5 |
| "Pendente", sem resposta ou de outro valor recusa a troca (`409 payment.in_progress`) | "Pendente" não garante que a cobrança nunca será paga. O provedor não documenta como invalidar um Pix não pago, então a alternativa é esperar o vencimento confirmado | `PaymentMethodChangeIntegrationTest` |
| **Uma cobrança que o provedor anunciou e pela qual ainda não respondeu impede qualquer compra**, mesmo sem pagamento em aberto | Um pagamento pode ter mais de uma cobrança no provedor. A primeira recusada não diz nada sobre a segunda, que pode ter sido paga | `NotifiedCharges.unsettled`, `PaymentMethodChangeIntegrationTest` |
| Código novo `503 payment.purchase_not_decided` | Se o banco para de responder depois da consulta, o pagamento anterior pode já ter mudado. A resposta geral diria que nada foi alterado | `PurchaseNotDecidedException`, [catálogo de erros](api/ERROR_CATALOG.md) |
| O domínio perdeu a desistência (`giveUp`) | Ninguém encerra uma cobrança por vontade. `CANCELED` passa a ser só o que o provedor mostra ou prova | `Payment` |

Nenhuma migration e nenhuma rota nova; no contrato OpenAPI mudaram a descrição da criação e os códigos do `503` dela.
**A consequência é de produto:** quem gerou um Pix e mudou de ideia espera até cerca de 32 minutos. Nada foi provado no provedor real (`EXT-03`).

### 13.22 O que a auditoria de aderência mudou no backend (2026-12-30)

Os 128 requisitos do blueprint foram conferidos contra o código: 88 conformes, 24 parciais, 3 com divergência, 2 não
implementados, 3 bloqueados e 8 de versões posteriores ([matriz](BLUEPRINT_TRACEABILITY.md)). Nenhum defeito de
comportamento foi achado no backend além do `R-20`, tratado antes. As correções são de operação, evidência e documento.

| Mudança | Por quê | Onde |
|---|---|---|
| O diagnóstico de isolamento por SQL acusa sozinho o que ninguém aprovou | Conhecia três das oito roles e deixava para leitura humana as políticas, no meio de um incidente | [`tenant-isolation-checks.sql`](../infra/postgres/diagnostics/tenant-isolation-checks.sql), `TenantIsolationDiagnosticsIntegrationTest` |
| O Compose repassa as variáveis que desligam a reconciliação e o fim do PRO | Dois runbooks mandavam usá-las, e elas não chegavam à aplicação | [`compose.yaml`](../compose.yaml), `RunbookSettingsTest` |
| As jornadas de navegador com o Keycloak real rodam no pipeline | O blueprint pede E2E com serviços reais na `main` | [`ci.yml`](../.github/workflows/ci.yml) |
| Falhas do banco, do job de migrations e do Keycloak provocadas de novo | Parte dos runbooks descrevia o comportamento atual por dedução | [runbooks](operations/runbooks/README.md) |

**Revisão financeira.** O módulo de pagamentos inteiro foi lido, do domínio às funções do banco. Nenhum caminho cobra duas vezes
nem abre dois períodos. O que está pronto e o que não está:

| Capacidade | Estado |
|---|---|
| Domínio, persistência, idempotência, confirmação, ativação do PRO, reconciliação, divergências, histórico e tratamento por operador | Implementados e provados com PostgreSQL real e o **provedor simulado** |
| Recebimento de notificação | Implementado com o formato da documentação oficial. **Nenhuma mensagem verdadeira chegou** |
| Pix no PagBank | Adaptador implementado (`PAY-07`) e provado contra um servidor local. **Nenhuma chamada chegou ao PagBank:** depende da conta de sandbox (`EXT-03`) |
| Crédito no PagBank | Adaptador implementado (`PAY-08`) e provado contra o mesmo servidor local; a prova depende da mesma conta |
| Débito com 3DS no PagBank | Implementado, com a página, e **desligado por padrão** (`PAY-09`), provado contra o mesmo servidor local. Falta a política de conteúdo do desafio, que só o sandbox decide (`GOV-22`) |
| Boleto | Não implementado (`PAY-12`) |
| Tela de contratação | Implementada para Pix e crédito (`WEB-09`), provada com o provedor simulado e com o mesmo servidor local |
| Execução no sandbox | **Nenhuma** |

| # | Achado da revisão financeira | Encaminhamento |
|---|---|---|
| 1 | Um pagamento confirmado que o provedor passa a negar só gera log e métrica, sem alerta | Observabilidade financeira |
| 2 | Falha de conexão durante o `COMMIT` não era dita como dúvida, embora a mudança possa ter sido gravada (`R-19`) | Corrigido na entrega do `R-19` (seção 13.23) |
| 3 | A rodada de reconciliação pergunta um pagamento por vez: provedor lento atrasa os demais | Limitado no `PAY-07`: cada chamada dura no máximo 10 segundos, e uma rodada inteira com o provedor mudo, pouco mais de três minutos |
| 4 | O driver do PostgreSQL pode repetir valores de uma linha na mensagem de erro | Provar com valor sintético e desligar, na entrega de privacidade financeira |
| 5 | Uma cobrança localizada por operador para um pagamento já encerrado não segura uma compra nova até a rotina perguntar, em até um minuto | Limite conhecido: exige um erro humano anterior, e o dinheiro vira divergência, sem segundo período |

**Indicadores.** O `PRJ-06`, lacuna achada aqui, entra no total do P0 e baixa os percentuais. Nada deixou de estar pronto.

| Indicador | Antes | Agora | Com o boleto (`PAY-12`) no total |
|---|---|---|---|
| Backend funcional | 45 / 48 (93,8%) | 45 / 49 (91,8%) | 45 / 49 (91,8%) |
| Backend do P0 | 67 / 90 (74,4%) | 67 / 91 (73,6%) | 67 / 92 (72,8%) |
| P0 completo | 67 / 116 (57,8%) | 67 / 117 (57,3%) | 67 / 118 (56,8%) |
| Projeto completo | 67 / 127 (52,8%) | 67 / 128 (52,3%) | 67 / 129 (51,9%) |

### 13.23 O que o resultado desconhecido mudou no backend (`R-19`)

**A premissa registrada estava errada.** O risco dizia, por leitura de código, que uma falha durante o `COMMIT`
respondia `503`, "nada foi alterado". Com a conexão cortada de verdade, a resposta era `500 platform.internal_error`,
que não dizia nada sobre a gravação. E havia um segundo defeito, que ninguém tinha visto: uma conexão perdida
**antes** do `COMMIT` também respondia `500`, quando é certo que nada foi gravado.

| Mudança | Por quê | Onde |
|---|---|---|
| Código novo `500 platform.outcome_unknown`, só quando o `COMMIT` foi pedido e o banco não o recusou | É o único caso em que a aplicação não sabe. O `503` continua a prometer que nada mudou, e agora isso é provado | `JdbcTenantTransactionRunner`, `TransactionOutcomeUnknownException`, `GlobalProblemHandler` |
| Conexão perdida antes do `COMMIT` responde `503` | Depois de perder a conexão, o Spring entrega a falha do rollback no lugar da original, e a borda não a reconhecia | `JdbcTenantTransactionRunner` |
| O driver espera 15 s por uma resposta do banco (`socketTimeout`) | Uma conexão que emudecia prendia a requisição e uma vaga do pool até o TCP desistir | `application.yaml`, [STACK](architecture/STACK.md), seção 7.8 |
| O que roda depois da transação não derruba a resposta | Uma métrica que falhasse transformaria em erro uma alteração já gravada | `AfterCommit` |

As 16 operações de escrita da API do navegador (15 rotas) foram
exercitadas por HTTP com a conexão cortada antes e depois de o banco aplicar o `COMMIT`, e a repetição de cada uma foi
conferida (`UnknownWriteOutcomeHttpIntegrationTest`). Só duas duplicam:
criar projeto e criar tarefa, que não têm chave de idempotência nem versão. A interface procura o item antes de
deixar repetir. Aceitar `Idempotency-Key` nas duas é extensão proposta, pendente de aprovação.

As outras duas portas de entrada que gravam também foram cortadas:

- **Login.** O registro da identidade se confirma comando a comando, fora do executor de tenant. Perdida a resposta, a
  pessoa recebe `503` e entra de novo: a identidade é a mesma, e continua sendo uma só.
- **Notificação do provedor.** Responde `500`, e nunca `204`: o provedor envia de novo, e a cobrança é anotada uma vez.

**O que fica em aberto na compra.** Uma compra gravada sem resposta não é cobrada, nem na repetição. Um Pix se encerra
sozinho em cerca de 32 minutos; um cartão segura novas compras da organização até um operador agir
([pagamentos](architecture/PAYMENTS.md), seção 2.2). É o preço de nunca cobrar na dúvida, e já valia para a queda da
aplicação no mesmo ponto.

Nenhuma migration e nenhuma rota nova; no contrato OpenAPI, cada escrita ganhou o exemplo do código novo.

### 13.24 O que o histórico do projeto mudou no backend (`PRJ-06`)

A permissão `PROJECT_READ_HISTORY` existia na matriz e nenhum caso de uso a pedia. Agora uma rota a usa, sobre os eventos
que já eram gravados ([histórico do projeto](architecture/PROJECT_HISTORY.md)).

| Mudança | Por quê | Onde |
|---|---|---|
| `GET …/projects/{projectId}/history`, paginada por cursor | É o requisito FR-PRJ-09 do PRD, sem implementação até aqui | `DefaultListProjectHistoryUseCase`, `ProjectController` |
| O módulo `audit` responde pela trilha de um projeto por um caso de uso próprio, sem verificar permissão | A decisão depende de participar do projeto, que só `projects` sabe. O contrato diz que quem chama já autorizou | `ReadProjectTrailUseCase`, `JdbcProjectTrailQueries` |
| Uma hora que o banco não representa é `400`, e não `500` | Defeito anterior, achado na revisão independente: cinco listas aceitavam um cursor editado com um ano impossível, e os filtros `from` e `to` da auditoria também. O erro só aparecia na consulta, como falha do servidor. Não expunha dado nenhum | `ClientInstant`, usado por esses cinco cursores, pelo do histórico e pelos filtros |

Nenhuma migration, tabela ou privilégio novo.

### 13.25 O que a privacidade e a observabilidade financeira mudaram no backend (2026-12-31)

**Nenhum vazamento real foi encontrado.** As falhas abaixo foram provadas com dados sintéticos, antes de existir um
provedor real que mande CPF, Copia e Cola ou linha digitável de verdade.

| Mudança | Por quê | Onde |
|---|---|---|
| O log mascara CPF, CNPJ, Copia e Cola, linha digitável e código de barras, e segredos dentro de JSON, em variáveis com prefixo, em campos `camelCase`, no cabeçalho `Basic` e depois do primeiro cookie | Nada disso era mascarado: a última barreira tinha sido feita antes dos pagamentos | `SensitiveDataRedactor` |
| O mascaramento termina em milissegundos com 400 mil caracteres hostis | Os padrões de e-mail e de JWT levavam um tempo proporcional ao quadrado do texto, e o de e-mail estourava a pilha com um domínio de milhares de partes | `SensitiveDataRedactor` |
| Um UUID e o identificador de um trace saem sempre inteiros do log | O padrão de cartão apagava um pedaço de um em cada 450: justamente o identificador que se copia para procurar | `SensitiveDataRedactor` |
| O trace passa pelo mesmo mascaramento antes de sair | A instrumentação grava no span a mensagem e a pilha de cada exceção. O que o log escondia chegava ao Tempo pelo outro caminho | `RedactingSpanExporter` |
| O pagamento confirmado que o provedor passa a negar fica registrado e chama alguém | Era só uma linha de log: ninguém era avisado, e não havia como saber se alguém tinha apurado | `payment_contradictions`, `NexusPaymentContradicted`, [pagamentos](architecture/PAYMENTS.md), seções 4.6 e 5.7 |
| Indicadores de aprovação, recusa, expiração, tempo até a confirmação, pendentes, divergências e duplicidade | Só existiam contagens de eventos | `PaymentOutcomeMeters`, `PaymentsAwaitingAttentionGauges` |
| Os contadores de auditoria e de pagamentos existem em zero desde a subida, como já existiam os das recusas da plataforma | O Prometheus não tinha com o que comparar o primeiro valor: a primeira ativação do PRO depois de cada subida não contava | `JdbcAuditTrail`, `ObservedPaymentGateway` |

A migration cria uma tabela e duas funções de contagem, e acrescenta um ato ao operador (registrar que o pagamento
continua pago). A role da aplicação sabe que há uma contradição à espera, e não lê o que o provedor respondeu.

**Achado da revisão independente, corrigido antes da entrega.** O dinheiro de um pagamento em duplicidade é devolvido
pelo tratamento da divergência dele, e não por uma devolução. A primeira versão não sabia disso: depois de devolvido, a
resposta "cancelado" do provedor abria uma contradição que o operador só podia encerrar com um registro falso. Agora o
tratamento da duplicidade também explica o que o provedor passa a responder.

**O que o PRO faz numa contradição:** nada. Ele continua valendo até uma pessoa registrar a devolução ou a contestação,
como a regra aprovada determina.

### 13.26 O que o Pix pelo PagBank mudou no backend (`PAY-07`)

O primeiro provedor de verdade entra pela porta que já existia (`PaymentGateway`). Nenhuma chamada chegou ao PagBank: o
adaptador foi provado contra um servidor local que responde como a documentação oficial ([pagamentos](architecture/PAYMENTS.md), seção 2.7).

| Mudança | Por quê | Onde |
|---|---|---|
| Só é recusa o que o PagBank documenta como anterior à cobrança; o resto é dúvida, e bloqueia outra compra | Uma recusa errada deixaria a organização pagar duas vezes | `PagBankPaymentGateway` |
| O pedido devolvido precisa provar de qual pagamento é | O número gravado num pagamento é definitivo: o de um pedido alheio o prenderia para sempre | `PagBankOrder` |
| Uma segunda cobrança na resposta da criação é anotada e perguntada | Terminava em erro, e a cobrança se perdia | `DefaultCreatePaymentUseCase` |
| A compra pede CPF ou CNPJ, que vai ao provedor e não é guardado | O PagBank exige o documento de quem paga (`GOV-19`) | `PayerDocument` |
| Um meio que o provedor em uso não cobra é recusado antes de gravar qualquer coisa | Ofereceria o que não existe | `payment.method_unavailable` |
| A aplicação não sobe com o endereço de produção, sem token ou com um token que não caberia no cabeçalho | Nenhuma cobrança real está autorizada, e o JDK escreve inteiro no erro um cabeçalho que recusa | `PaymentSettings`, `PagBankHttp` |

**O que isto não prova:** que o PagBank se comporta como a documentação dele diz. Depende da conta de testes (`EXT-03`).

### 13.27 O que o cartão de crédito mudou no backend (`PAY-08`)

O mesmo adaptador passa a cobrar no crédito, à vista ([pagamentos](architecture/PAYMENTS.md), seção 2.8). Também sem nenhuma
chamada ao PagBank.

| Mudança | Por quê | Onde |
|---|---|---|
| A compra aceita um cartão já cifrado e o nome do portador, e mais nada dele | O número, a validade e o código nunca podem passar por aqui (`GOV-19`) | `EncryptedCardRequest`, `EncryptedCard` |
| A forma do cartão cifrado é conferida | Um número em claro no campo errado seria repassado e trataríamos como cifrado o que não é | `EncryptedCard` |
| Uma rota diz por quais meios se pode comprar agora, com a chave que cifra o cartão | A tela não pode oferecer o que será recusado, nem pedir um cartão que não tem como proteger | `DefaultListPaymentOptionsUseCase` |
| A chave fica em memória por uma hora, e uma falha por um minuto; sem confirmação por um dia, deixa de ser usada | Uma tela aberta não pode virar uma chamada ao provedor por pessoa, e um cartão cifrado com uma chave vencida poderia prender a organização | `RememberedCardPublicKey` |
| Uma compra por cartão em aberto é respondida sem o cartão | Quem recarrega a página não tem mais o que digitou (ADR-007, seção 5) | `DefaultCreatePaymentUseCase` |
| A chave dos cartões não conta no alerta de falhas do provedor | Sem ela o Pix continua, e as respostas dela esconderiam cobranças que falham | `alerts.yml` |
| Uma aprovação na criação não confirma nada | Só a consulta autenticada, com o valor conferido, ativa o PRO | `PagBankPaymentGateway` |
| O motivo da recusa do banco fica no log | Devolvê-lo ajudaria quem testa cartões roubados (T-40) | `PagBankPaymentGateway` |

### 13.28 O que a tela de contratação mudou no backend (`WEB-09`)

Nenhuma rota, migration ou privilégio novo. A página usa as rotas que já existiam ([interface](architecture/WEB_FRONTEND.md),
seção 3.11).

| Mudança | Por quê | Onde |
|---|---|---|
| A rota dos meios de pagamento diz também em que ambiente a cobrança seria feita: simulado, sandbox ou nenhum | A tela precisa avisar que nenhum dinheiro se move, e só o backend sabe qual provedor está em uso | `PaymentOptions`, `PaymentEnvironment` |
| `/checkout` entra no catálogo de páginas | Uma página fora do catálogo não é servida | `StaticPage` |
| A política de conteúdo dessa página libera o arquivo exato da biblioteca de cartões, e só quando o provedor em uso precisa dela | O cartão é cifrado no navegador por uma biblioteca do PagBank (`GOV-20`). Com o provedor simulado, a política é a mesma das outras páginas | `PageResponseHeaders`, `ProviderCardLibrary`, `HttpSecurityConfiguration` |

**O que isto não prova:** que a biblioteca oficial funciona sob essa política. Depende da conta de testes (`EXT-03`).

### 13.29 O que o cartão de débito mudou no backend (`PAY-09`)

O adaptador passa a cobrar no débito, e só um cartão que o banco do cliente autenticou
([pagamentos](architecture/PAYMENTS.md), seção 2.9). Nenhuma migration nem privilégio novo. Vem desligado, e também sem nenhuma
chamada ao PagBank.

| Mudança | Por quê | Onde |
|---|---|---|
| Uma rota nova abre a autenticação do cartão e devolve só a sessão e o prazo | A sessão exige o token da conta, que não pode chegar ao navegador | `DefaultOpenCardAuthenticationUseCase`, `PagBankPaymentGateway` |
| Só o Proprietário abre uma, dez de uma vez e 40 por hora | Cada sessão é uma chamada ao provedor em nome da conta | `RateLimitPolicy` |
| Um débito sem autenticação é recusado antes de existir um pagamento | O débito exige a confirmação do banco, e uma cobrança sem ela não deve nem começar | `DefaultCreatePaymentUseCase`, `PagBankOrder` |
| Só a forma do identificador é conferida | Quem decide se ele vale é o PagBank, ao cobrar; o que o navegador disser não é usado | `CardAuthentication` |
| A autenticação num pagamento por crédito é recusada | Cobrar sem usá-la faria quem comprou achar que o banco a garantiu | `EncryptedCardRequest` |
| Onde o débito é ligado, a política de conteúdo de `/checkout` só relata | O desafio abre endereços que o PagBank não lista. A definitiva é a `GOV-22` | `PageResponseHeaders`, `ProviderCardLibrary` |
| A abertura da autenticação não conta no alerta de falhas do provedor | Ela não cobra nada, e as respostas dela esconderiam cobranças que falham | `alerts.yml` |

**O que isto não prova:** que o PagBank aceita o pedido, nem o que o desafio abre. Depende da conta de testes (`EXT-03`).

### 13.30 Parecer

**GO para a sequência de telas.** O `WEB-04` foi integrado em 2026-12-27 (PR 100, merge
`54a1647`). No pipeline desse merge um teste de navegador falhou por analisar um aviso no meio do
fade-in: defeito do teste, e não da tela, corrigido pelo PR 101 (merge `2b479b9`, em 2026-12-28),
com o pipeline da `main` verde nos 10 check runs
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-101)). A tela de membros e
convites (`WEB-06`, seção 13.7) foi integrada em 2026-12-28 (PR 102, merge `db21dc7`), também com
os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-102)). As telas de projetos
(primeira parte do `WEB-07`, seção 13.8) foram integradas no mesmo dia (PR 103, merge `cfa8ef4`),
com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-103)). As de tarefas (segunda
parte do `WEB-07`) vieram no PR 104 (merge `00a584e`), sem mudança no backend e também com os 10
check runs verdes ([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-104)). O dashboard
(`WEB-05`, seção 13.9), com a rota de resumo, foi integrado no PR 105 (merge `44292ab`), com os 10 check
runs verdes ([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-105)). A de plano e consumo
(`WEB-08`, seção 13.10) foi integrada no PR 106 (merge `4180841`), em 2026-12-29, também com os 10 check
runs verdes ([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-106)). O `WEB-10` (seção
13.11) foi integrado no mesmo dia, nos PRs 107 (merge `bfebc70`) e 108 (merge `e61637e`), com os 10 check
runs verdes ([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-108)). A abertura dos
pagamentos (`PAY-01`, seção 13.12) foi integrada em seguida, no PR 109 (merge `99c8b14`), também com os 10
check runs verdes ([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-109)), e a persistência
(`PAY-02`, seção 13.13), no PR 110 (merge `a87438c`), do mesmo modo
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-110)). A criação de cobranças com
provedor simulado (`PAY-03`, seção 13.14) foi integrada no PR 111 (merge `a0a4372`), também com os 10 check
runs verdes ([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-111)), e a confirmação com a
ativação do PRO (`PAY-04`, seção 13.15), no PR 112 (merge `b59798d`), do mesmo modo
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-112)). A reconciliação (primeira parte do
`PAY-06`, seção 13.16) foi integrada no PR 113 (merge `6f5acb0`), com todos os checks do backend verdes; o da
interface falhou por um defeito da própria interface, sem relação com o backend
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-113)), corrigido no PR 114 (merge
`d78cb9c`), com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-114)). O tratamento operacional (segunda parte
do `PAY-06`, seção 13.17) foi integrado no PR 115 (merge `6e93829`), também com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-115)), e o fim do PRO na trilha (última parte do
`PAY-06`, seção 13.18), no PR 116 (merge `fb1aaa1`), do mesmo modo
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-116)). O histórico de pagamentos (`PAY-10`, seção
13.19) foi integrado no PR 117 (merge `b6a46f5`), também com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-117)). As notificações do provedor (`PAY-05`, seção
13.20) foram integradas no PR 118 (merge `fe5b28b`), e a troca de meio de pagamento com a auditoria de aderência (seções
13.21 e 13.22), no PR 119 (merge `6ad266b`)
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-dos-prs-118-e-119)). O resultado desconhecido (seção 13.23)
veio no PR 120 (merge `607ca82`), com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-120)), e o histórico do projeto (`PRJ-06`, seção
13.24), no PR 121 (merge `c69a4aa`), do mesmo modo
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-121)). A privacidade e a observabilidade
financeira vieram no PR 122 (merge `0d9adee`), também com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-122)), o Pix pelo PagBank (`PAY-07`, seção 13.26), no
PR 123 (merge `bb68b79`), do mesmo modo
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-123)), o cartão de crédito pelo PagBank (`PAY-08`,
seção 13.27), no PR 124 (merge `60aa365`), também com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-124)), a tela de contratação (`WEB-09`, seção
13.28), no PR 125 (merge `552c732`), depois de repetir um job de navegador
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-125)), e o cartão de débito pelo PagBank (`PAY-09`),
desligado por padrão, no PR 126 (merge `0fc3072`), com os 10 check runs verdes
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-126)). Os comentários de todo o código passaram ao
português no PR 127 (merge `ca45aeb`), sem mudar comportamento
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-127)), e o refinamento visual da interface, que não tocou
no backend, entrou no PR 128 (merge `5169268`)
([checklist](PROJECT_CHECKLIST.md#verificação-da-main-depois-do-pr-128)). Continuam com o
responsável, sem travar as telas: `EXT-07` (triagem dos alertas do CodeQL), `EXT-08` (tornar obrigatórios os dois checks
novos), relato privado de vulnerabilidades e `FND-10`. O risco `R-19` está encerrado; fica
para decisão se criar projeto e criar tarefa passam a aceitar `Idempotency-Key`.
Travam pagamentos reais em sandbox, e só eles: `EXT-03`, `EXT-04` e `GOV-22`.
