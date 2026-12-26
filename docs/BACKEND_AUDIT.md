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
> ([API de integração](architecture/INTEGRATION_API.md)). Percentuais e seções serão revisados na revisão final das
> entregas autorizadas em 2026-12-26.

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

### 1.1 Itens parciais do backend

| Item | O que existe | O que falta |
|---|---|---|
| `AUD-02` | 21 ações em 5 capacidades, cada uma na transação da mudança | Eventos de assinatura e pagamento, e a auditoria do vencimento do PRO (decisão D2), todos dependentes de `PAY` |
| `ISO-04` | Tabelas globais classificadas e verificadas | Fechar quando a última tabela global (pagamentos) existir |
| `ISO-05` | Cenários adversariais de todas as tabelas de negócio existentes | Tabelas de pagamento |
| `PAY-00` | Contrato do PagBank lido e conciliado em documento | Prova em sandbox (`EXT-03`, `EXT-04`) |
| `OBS-01` | Actuator com probes de liveness e readiness (provadas derrubando o banco), logs JSON no formato ECS, `correlationId` | Redação de dados sensíveis nos logs |
| `OBS-05` | 10 runbooks executados contra o Compose local | Da lista obrigatória, 12 dependem de capacidades futuras (`OBS-06`), entre eles noisy neighbor, quota e pagamentos |
| `SEC-01` | Modelo de ameaças | Revisão com pagamentos e frontend |
| `SEC-04` | Trivy, Gitleaks e CodeQL no CI; achados da imagem e do build triados | Acompanhamento de `commons-lang3` (MEDIUM, classpath de build) e fechamento dos alertas do CodeQL (`EXT-07`) |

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
| Micrometer, OpenTelemetry Collector, Prometheus, Grafana, Tempo, Loki | **Ausente** | `OBS-02` a `OBS-04` pendentes; o `compose.yaml` reserva o profile `observability`, mas ainda sem nenhum serviço |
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
| Fluxo parceiro M2M → `/api/v1` com JWT → **mesmos use cases** | **Divergência** | Resource Server, scopes exatos e vínculo do service principal existem (`IAM-03`, `IAM-05`), mas `IntegrationRouteCatalog.production()` declara **zero rotas**, e nenhuma microtarefa do checklist agenda as rotas de negócio M2M. Ver decisão D-A, seção 6 |
| Módulo `payments` com porta `PaymentGateway` | Ausente | `PAY-01` em diante |
| ADRs: monólito, shared schema/RLS, autorização, quotas/cache/assíncrono | Atendido | `docs/adr/` (ADR-000 a ADR-017) |

### 2.3 Seção 04: modelo de dados e contratos

| Requisito | Situação | Evidência |
|---|---|---|
| `tenants`: UUID, slug único, `ACTIVE`/`SUSPENDED` | Parcial | Tabela, slug e status existem; **não há caso de uso de suspensão nem de reativação** (`ORG-04`) |
| `identities`: `UNIQUE(issuer, subject)` | Atendido | `IAM-04` |
| `memberships` PK composta e papel; convites com hash, expiração e consumo único | Atendido | `ORG-06`, `ACC-03`, `ACC-04` |
| `projects`/`tasks`: PK composta, FK composta, `version` para ETag | Atendido | `PRJ-01`, `TSK-01`, `API-04` |
| Planos FREE 5 / PRO 50, quota com row lock, assinatura `ACTIVE`/`SUSPENDED`, PRO só com pagamento | Parcial | Catálogo, lock e vigência prontos (`ENT-01` a `ENT-05`); **a ativação do PRO não existe** porque depende de `PAY-04` (e não há atalho administrativo, por decisão) |
| Auditoria com tenant, ator, ação, recurso, instante e `correlation_id`, sem payload sensível | Atendido | `AUD-01`, `AUD-04` |
| Outbox com `event_id` único | Ausente (P1) | — |
| `POST /organizations` com `Idempotency-Key` | Atendido | `ORG-02` |
| Convites e aceite único | Atendido | `ACC-03`, `ACC-04` |
| Projetos: lista por cursor, criação com quota, `If-Match`, arquivar em vez de excluir | Atendido | `PRJ-01` a `PRJ-04` |
| Tarefas: autorização por projeto, responsável membro, status válido | Atendido | `TSK-01` a `TSK-04` |
| `GET /usage`, `/audit`, `/subscription` | Atendido | `ENT-05`, `AUD-03` |
| `POST`/`GET /payments` | Ausente | `PAY-03`, `PAY-10` |
| Erros 400/401/403/404/409/412 | Atendido | Catálogo de erros e contrato |
| Erro **429** (limite) | **Ausente** | Nenhum rate limiting no código (`SEC-02`) |
| Rotas equivalentes em `/api/v1` para parceiros | **Ausente** | Ver D-A |

### 2.4 Seção 05: segurança, isolamento e testes

| Requisito | Situação | Evidência |
|---|---|---|
| Tenant da rota + membership ativa no servidor; nunca header, slug ou claim | Atendido | `ISO-06`; suíte `ACC-05` |
| Lookup restrito com role mínima, sem superusuário | Atendido | `ISO-03` (ADR-013) |
| `set_config` parametrizado na mesma conexão, RLS `USING`/`WITH CHECK`, `FORCE`, runtime sem `BYPASSRLS`, role de migrations separada, sem contexto nega, FKs compostas | Atendido | `ISO-01`, `ISO-02`, verificador de catálogo |
| BFF com PKCE, cookie HttpOnly/Secure/SameSite=Lax, CSRF, sem JWT em cookie | Atendido | `IAM-02`, `IAM-06` |
| M2M com client credentials, scopes e vínculo a tenant | Parcial | Mecanismo pronto, sem rota de negócio (D-A) |
| RBAC de 5 papéis, operador sem acesso implícito, revogação a cada operação | Atendido | `ACC-01`, `ISO-06` |
| Último OWNER protegido | Atendido | `ACC-02`, inclusive sob concorrência |
| Quota com lock na mesma transação | Atendido | `ENT-03`, `ENT-04` (relógio lido depois do lock) |
| Webhook HMAC + timestamp, allowlist, dedup | Ausente | `PAY-05`; webhooks de saída são P1 |
| Teste: 20 criações com quota 5 → 5 sucessos | Atendido | `ENT-03` |
| Teste: convite concorrente → um consumo | Atendido | `ACC-04` |
| Integração PG: A não lê/altera B, insert falso, FK cruzada, sem contexto, pool A/B, sem bypass | Atendido | `ISO-02`, `ISO-05` |
| E2E: onboarding A/B, troca de contexto, revogação, IDOR, CSRF, JWT inválido, ETag | Parcial | Provado em HTTP de integração (`ACC-05`, laboratórios); E2E de navegador depende de `WEB-12` |
| Carga 50 req/s por 10 min, p95 | Ausente | `VAL-02` |
| Recuperação: banco fora, restore isolado | Atendido | `VAL-03` (27 verificações); runbooks de indisponibilidade |

### 2.5 Seção 06: qualidade, operação e release

| Requisito | Situação | Evidência |
|---|---|---|
| PR: `clean check`, unitários, integração, ArchUnit, formatação, SAST, dependências, segredos, SBOM, imagem | Atendido | CI com 6 jobs e CodeQL; gate pré-push local desde o PR 80 |
| **Gates vermelhos bloqueiam merge** | **Divergência** | O ruleset `main-protection` está **desabilitado** e a `main` não é protegida (conferido na API: `protected=false`). Hoje o bloqueio depende de disciplina (`EXT-06`) |
| Main: repetir gates, imagem por SHA, smoke HTTP | Atendido | Job de imagem e smoke |
| Main: E2E com serviços reais e **teste de upgrade de migration** | Ausente | Nenhum passo de upgrade de migration nem E2E no `ci.yml` |
| Release tag | Ausente | `REL-04` |
| Compose core limitado, profiles, secrets externos, `.env.example`, healthchecks, backup/restore | Atendido | `FND-06`, `VAL-03`; medição na máquina de 4 GB pendente (`FND-10`) |
| Entregáveis do repositório | Parcial | Existem README, C4, sequências, STACK, ADRs, PRD, threat model, testing, runbooks, checklist, `SECURITY.md`, `compose.yaml`, workflows, scripts, `openapi/`. Nomes diferentes do Blueprint: discovery e métricas em `docs/fde/DISCOVERY_BRIEF_*` e `docs/product/HYPOTHESES_AND_METRICS.md`; onboarding em `docs/fde/ONBOARDING_PLAN.md`. **Sem documento de handoff** (`DOC-02`) |
| Dashboard RED por rota, rejeições de autorização, pool, quota, backlog | Ausente | `OBS-02` a `OBS-04` |
| Runbooks: cross-tenant, noisy neighbor, quota, migração, restauração; RTO/RPO | Parcial | Cross-tenant, migração e restauração existem; **noisy neighbor e quota não**; RTO/RPO medidos só no laboratório de restauração |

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
| Carga | Não medido | `VAL-02` (k6, 50 req/s); metas do Blueprint são hipóteses |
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
| D-C | `ORG-04` (suspensão) | O modelo e a resolução de acesso já tratam organização suspensa, mas não há como suspender | Implementar antes do checkout, porque estorno e chargeback suspendem assinatura (ADR-012) |
| D-D | `R-17` `statement_timeout` | Pagamentos vão introduzir transações com mais etapas | Implementar antes de `PAY-02` |
| D-E | Teste de upgrade de migration no CI | Exigido pelo Blueprint para a `main`; protege dados existentes | Job que aplica as migrations da última tag sobre a `main` |
| D-F | `ISO-04`/`ISO-05`/`AUD-02` | Fecham só quando as tabelas de pagamento existirem | Manter em andamento e fechar junto com `PAY-02` |
| `EXT-06`, `EXT-07` | Ação administrativa do responsável | Ver seção 3 | Passo a passo já documentado no checklist |

## 7. Pendências obrigatórias antes do frontend

O frontend consome a API do navegador, que já cobre todos os fluxos P0 exceto pagamentos. Portanto,
o que bloqueia de fato o início do `WEB-01` é pouco; o restante bloqueia telas específicas.

| Item | Bloqueia | Motivo |
|---|---|---|
| `EXT-06` (proteger a `main`) | Todo o frontend | Um novo pipeline (npm, lint, Playwright) entra no gate; sem proteção ele não bloqueia nada |
| `SEC-02` (headers, limite de corpo, `429`) | `WEB-11` e publicação | CSP e headers do mesmo origin são desenhados juntos |
| `ORG-04` (suspensão) | Tela de organização e estados de erro (`WEB-10`) | A UI precisa do estado real de organização suspensa |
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
| `VAL-03` | Concluído; reexecutado nesta sequência de entregas (27 PASS) | Repetir com as tabelas de pagamento |
| `R-17` | Aberto: nenhum `statement_timeout` no código nem no Compose | D-D |
