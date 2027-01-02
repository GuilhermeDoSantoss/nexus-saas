# Nexus SaaS — Instruções permanentes de engenharia

Plataforma B2B multi-tenant para gestão de organizações, equipes, projetos e tarefas.
Monólito modular em Java 21 + Spring Boot, PostgreSQL com Row-Level Security, Keycloak (OIDC),
frontend HTML/CSS/JavaScript com Vite e pagamentos via PagBank (sandbox).

Este arquivo é carregado automaticamente pelo Claude Code. Os arquivos em `.junie/` **não são
carregados automaticamente**: leia-os explicitamente conforme a tabela da seção 5.

## 1. Fontes de verdade

Ordem de precedência quando houver divergência:

1. Instrução explícita do responsável pelo projeto na conversa atual.
2. Código e migrations persistidos no repositório.
3. `docs/adr/` (decisões aceitas) e `docs/architecture/`.
4. Este arquivo e `.junie/guidelines_*.md`.
5. `docs/PROJECT_CHECKLIST.md` (estado e evidências).
6. `docs/product/` e `docs/fde/`.

O **Nexus SaaS Blueprint v3.1** (17/12/2026) é a referência normativa do projeto: prevalece sobre
os itens 3 a 6 e sobre qualquer proposta anterior, e só é alterado por ADR com alternativas,
impactos e aprovação explícita do responsável (item 1). Código que divergir dele é defeito a
corrigir ou a registrar em ADR. O arquivo foi recebido e lido integralmente em 2026-12-20; é
mantido **fora do repositório** (contém rótulos internos de planejamento que ele próprio proíbe
publicar) e é identificado pelo SHA-256
`7608a5ec5bb11ff19e022b625805210fe03a0964e6025a3fb5524ed031c4df11`. A conciliação requisito a
requisito está em `docs/BLUEPRINT_TRACEABILITY.md`; o que o blueprint não define e a documentação
acrescenta fica marcado como "extensão proposta, pendente de aprovação". Nunca cite conteúdo do
blueprint que não tenha sido lido de fato.

## 2. Retomada de sessão

Antes de qualquer alteração, reconstrua o contexto a partir do disco, não da memória da conversa:

```bash
git status
git log --oneline -20
```

Depois leia, nesta ordem: `docs/PROJECT_CHECKLIST.md` (status, pendências, últimos testes),
`docs/adr/README.md` (índice e status dos ADRs), `docs/DELIVERY_PLAN.md` (próxima microtarefa e
dependências), `docs/BLUEPRINT_TRACEABILITY.md` (requisito do blueprint, documento que o cobre e
divergências abertas) quando o trabalho tocar requisitos, e as guidelines aplicáveis (seção 5).

## 3. Regra inegociável de verificação

- Nunca afirmar que um arquivo foi corrigido sem relê-lo do disco depois da edição.
- Nunca afirmar que referências estão corretas sem uma busca concreta (`git grep`, `rg`).
- Nunca afirmar que um teste passou sem executá-lo e ler o resultado.
- Nunca afirmar que um pipeline está verde sem conferir a execução real.
- Nunca apresentar hipótese, meta ou projeção como resultado obtido.

Fluxo obrigatório de cada microtarefa:

```
Implementar → Reler os arquivos alterados → Buscar referências impactadas →
Revisar como Tech Lead → Corrigir → Testar → Validar em runtime (quando aplicável) →
Revisar novamente → Atualizar documentação e checklist → Entregar
```

Correção feita depois dos testes exige nova execução dos testes impactados. Ferramenta ou
infraestrutura indisponível: registrar exatamente quais validações ficaram pendentes; item não
executado permanece pendente no checklist.

### 3.1 Edições feitas por script

Um script de edição já esvaziou um documento inteiro sem que nenhum gate percebesse (o arquivo
continuou existindo e os links resolviam). Toda edição automatizada segue esta ordem:

1. Ler o arquivo inteiro e fechar a leitura **antes** de abrir o destino para escrita; nunca
   `open(p, 'w')` na mesma expressão que lê `p`.
2. Confirmar que cada trecho a substituir existe exatamente onde se espera (contagem = 1) e montar
   o resultado em memória.
3. Gravar o resultado completo de uma vez e reler o arquivo do disco.
4. Antes do commit, conferir `git diff --numstat origin/main...HEAD`: remoção que não foi pedida é
   defeito a investigar, não ruído.

### 3.2 Code Review obrigatório antes de cada commit (regra permanente)

Nenhum commit sem esta revisão, feita sobre o disco e não sobre a memória da conversa (checklist
completo em `.junie/guidelines_code_review.md`, seção 2.1):

1. Reler do disco todos os arquivos modificados e revisar `git diff` e `git diff --staged`.
2. Conferir requisitos e critérios de aceite da microtarefa.
3. Verificar arquitetura (camadas, módulos), SOLID, DDD e Clean Architecture.
4. Procurar bugs, duplicação, código morto, complexidade desnecessária e comentários falsos.
5. Revisar segurança, isolamento multi-tenant, concorrência, transações e performance.
6. Procurar regressões e alterações acidentais.
7. Executar os testes relevantes; corrigir os achados e fazer uma segunda revisão.

Antes do push, executar o gate completo (`./gradlew clean check --no-build-cache`) e revisar de
novo o conjunto da entrega. O hook versionado `scripts/git-hooks/pre-push` impõe isso: Gitleaks
sobre os commits do push, gate de nomenclatura e gate completo, decididos pelo código de saída
(instalar com `scripts/install-git-hooks.sh`; ver `docs/operations/PRE_PUSH_GATE.md`). O relatório lista os achados do Code Review com severidade e correção.

## 4. Nomenclatura

- Organizar tudo por **capacidade de negócio**, funcionalidade, componente e microtarefa
  descritiva (ex.: Tenant Provisioning, Tenant Isolation, Payment Processing).
- É proibido rotular trabalho por ordem cronológica numerada (os termos vetados e a forma de
  verificá-los estão em `.junie/guidelines_git.md`). Vale para README, código, comentários,
  packages, classes, métodos, branches, commits, PRs, diagramas, documentação, checklists,
  testes, interface do produto e configuração.
- `P0`, `P1` e `P2` são usados **exclusivamente** como prioridade de produto.
- Identificadores, contratos HTTP, códigos de erro, mensagens de log e commits em inglês técnico.
  **Comentários em português brasileiro** (seção 4.1). Documentação pública em PT-BR, com resumo em
  inglês quando pertinente.

### 4.1 Comentários e Javadoc (regra permanente)

O projeto precisa ser compreensível para quem navega pelo código no GitHub sem o contexto de
quem o escreveu. A regra completa está em `.junie/guidelines_java.md`, seção 8, e é detalhada
por área nas guidelines de backend, banco, frontend, testes e Code Review.

- Todo comentário técnico de autoria do projeto é escrito em **português brasileiro** (decisão do
  responsável em 2026-12-30, que substitui a orientação anterior de inglês), **imediatamente acima**
  da classe, do método ou do bloco. Vale para Java, JavaScript, CSS, HTML, SQL, YAML, Dockerfile,
  Compose, shell, workflows, testes, configuração e fontes de diagrama.
- Continuam como são: nomes de classes, métodos, variáveis e pacotes, palavras reservadas, contratos,
  termos técnicos oficiais, diretivas de ferramenta, licenças, código de terceiros e arquivos
  gerados. **Changeset já aplicado não é alterado para traduzir comentário**: mudaria o checksum.
- O repositório inteiro foi traduzido em 2027-01-02. Comentário novo em inglês é defeito de revisão, e
  tradução nunca vai no mesmo commit que mudança de comportamento.
- Explicam o que o componente faz, por que existe, quais invariantes protege, por que aquela
  estratégia foi escolhida, a ordem de execução obrigatória, o risco de modificá-lo, o
  comportamento em erro e os limites de segurança.
- Javadoc obrigatório em contratos públicos e em tudo que sustenta uma garantia transversal:
  use cases, portas e gateways, aggregates, value objects, domain services, configuração de
  segurança, autorização, contexto de tenant, transações, locks, idempotência, RLS, consultas
  complexas, migrations, tratamento de exceções, integrações externas, processamento
  assíncrono, pagamentos, testes de cenários críticos, scripts de infraestrutura e componentes
  de frontend.
- Proibido: comentário redundante (getter, atribuição trivial, import), diário de
  desenvolvimento, rótulo cronológico, código comentado e `TODO` sem item no checklist.
- Mudou o comportamento, muda o comentário no mesmo commit. Comentário que contradiz o código
  é defeito de revisão.
- **Regra permanente:** todo código novo ou alterado sai comentado acima de classes, métodos e
  blocos relevantes, explicando sobretudo o **porquê**: responsabilidade, regras de negócio,
  decisões arquiteturais, invariantes, estratégia de concorrência e transação, controles de
  segurança e motivo das escolhas técnicas. A cada alteração, os comentários existentes do código
  tocado são relidos e corrigidos se deixaram de ser verdadeiros.

## 5. Guidelines obrigatórias por tipo de trabalho

| Trabalho | Ler antes de começar |
|---|---|
| Qualquer código backend | `guidelines_backend.md`, `guidelines_java.md`, `guidelines_testing.md` |
| Configuração Spring, segurança HTTP, controllers | + `guidelines_springboot.md`, `guidelines_security.md` |
| Migrations, SQL, repositórios, RLS, transações | + `guidelines_database.md`, `guidelines_security.md` |
| Autenticação, autorização, tenant context | `guidelines_security.md`, `guidelines_springboot.md`, `guidelines_testing.md` |
| Frontend (HTML/CSS/JS, Playwright) | `guidelines_frontend.md`, `guidelines_security.md`, `guidelines_testing.md` |
| Pagamentos, checkout, webhooks financeiros | `guidelines_payments.md`, `guidelines_security.md`, `guidelines_database.md` |
| Métricas, logs, tracing, dashboards, runbooks | `guidelines_observability.md` |
| Requisitos, critérios de aceite, priorização | `guidelines_product.md` |
| Revisão de qualquer entrega | `guidelines_code_review.md` |
| Branch, commit, PR, CI | `guidelines_git.md` |

Todos os arquivos ficam em `.junie/`. Se uma guideline conflitar com um ADR aceito, o ADR
prevalece e a guideline deve ser corrigida na mesma entrega.

## 6. Arquitetura (resumo — detalhes em `docs/architecture/ARCHITECTURE.md`)

- **Monólito modular**: uma aplicação implantável, um PostgreSQL compartilhado com RLS.
  Sem microsserviços no P0.
- **Camadas** (dependências apontam para dentro): `Domain ← Application ← Adapters`.
  - `domain`: entidades, aggregates, value objects, invariantes, eventos, erros. Java puro, sem
    Spring, JDBC, HTTP ou serialização.
  - `application`: use cases, inputs/outputs (records), portas de saída, autorização e
    coordenação de transações via porta. Sem dependência de framework.
  - `adapter`: REST (interface `*API` + `*Controller`), DTOs de transporte, persistência com
    `JdbcClient`, gateways, configuração Spring.
- **Módulos** em `backend/src/main/java/<base>/nexus/`: `organizations`, `access`, `projects`,
  `entitlements`, `payments`, `audit`, `integrations`, `shared`, `bootstrap`. `<base>` =
  `com.guilhermedosantoss` (decisão `GOV-03`, registrada no checklist).
- **Donos dos dados de acesso** (blueprint): `organizations` possui tenant, identidade global,
  membership e convite; `access` possui o principal (issuer + subject), a matriz de permissões e
  o tenant resolver, e consulta membership por use case de `organizations`. Os demais módulos
  pedem autorização por um contrato em `shared`, implementado por `access`.
- **Convenção de portas**: portas de entrada são as interfaces de use case em
  `application/usecase`; portas de saída ficam em `application/port`. O domínio não declara
  portas.
- **Comunicação entre módulos**: somente por `application.usecase` e `application.dto` do
  módulo dono, ou pelo `shared`. Nenhum módulo lê ou escreve tabelas de outro módulo.
- **Use cases**: `UseCase<IN, OUT>`, `UnitUseCase<IN>`, `NullaryUseCase<OUT>`; uma
  responsabilidade por caso de uso; implementação `Default*`.
- **Controllers** apenas validam, convertem, delegam e traduzem a resposta.
- **ArchUnit** protege essas regras; uma violação é falha de build, nunca exceção silenciosa.

## 7. Stack e restrições (detalhes em `docs/architecture/STACK.md`)

Java 21 (Temurin) · Spring Boot 4.1.x (MVC, Tomcat 11, JDBC/`JdbcClient`, Security, OAuth2
Client e Resource Server) · Gradle Wrapper 8.14.x com Kotlin DSL, Version Catalog e Dependency
Locking · Spotless + Google Java Format · PostgreSQL 17 · Liquibase · HikariCP · Keycloak 26 ·
HTML5/CSS3/JavaScript (ES Modules), Bootstrap 5.3, Vite 7, Node 22 · Playwright · PagBank API de
Pedidos (sandbox).

Proibido: JPA/Hibernate ORM, MongoDB, Kafka, Undertow, React/Angular/Vue/TypeScript, JWT em
`localStorage`/`sessionStorage`, Redis como autoridade de autorização ou quota, imagens `latest`,
versões `SNAPSHOT` ou dinâmicas, dependências sem uso concreto.

A stack **não é substituída silenciosamente**. Incompatibilidade comprovada gera ADR com
evidências, alternativas, impactos e recomendação, e aguarda decisão.

## 8. Segurança e isolamento multi-tenant (detalhes em `.junie/guidelines_security.md`)

- O tenant vem da rota e é validado contra a membership ativa do principal autenticado. Nunca
  confiar apenas em header, slug, claim, query parameter ou dado enviado pelo JavaScript.
- Toda transação tenant-scoped executa `set_config('app.tenant_id', ?, true)` na mesma conexão,
  antes de qualquer consulta de negócio. Contexto ausente ou inválido falha fechado.
- Role de runtime sem `BYPASSRLS` e sem propriedade das tabelas; role de migrations separada, usada
  só pelo job de migração: a aplicação nunca recebe essa credencial (ADR-018).
- Autorização centralizada, deny-by-default, sempre no backend.
- Nenhum secret, token, cookie, CVV ou número completo de cartão em repositório, log ou auditoria.
- PostgreSQL é a fonte de verdade de autorização, membership, quota e confirmação financeira.
- Nenhuma cobrança real, operação em produção ou recurso faturável sem autorização explícita.

## 9. Banco de dados e testes (detalhes nas guidelines)

- Liquibase forward-only; changeset aplicado é imutável.
- `JdbcClient` sempre parametrizado; transações curtas; nenhuma chamada HTTP externa dentro de
  transação de banco.
- Invariantes protegidas por constraints, foreign keys compostas por tenant e locks em ordem
  consistente.
- RLS, concorrência e constraints são provados com PostgreSQL real (Testcontainers). H2 não é
  evidência.
- Suítes normais nunca chamam provedores externos; homologação em sandbox é separada e explícita.

## 10. Git e entrega (detalhes em `.junie/guidelines_git.md`)

- Conventional Commits em inglês; PRs pequenas e de escopo único.
- A branch de integração é `main`. Toda branch nova parte de `origin/main` atualizada (salvo PR
  empilhado declarado); todo PR declara `base` explicitamente e tem `base`, `head` e SHA
  conferidos depois de aberto. Nunca depender da branch padrão do GitHub, nunca abrir PR de
  sincronização com a branch histórica `claude/quirky-gauss-50f6dz` nem PR duplicado. Uma entrega
  só é integrada depois de conferir o conteúdo em `main` e o CI e o CodeQL do commit de merge
  (regra completa em `.junie/guidelines_git.md`, seção 2.1).
- **Governança de branches (regra permanente, `.junie/guidelines_git.md`, seção 2.3):** antes de
  criar uma branch, consultar branches locais e remotas e os PRs abertos com seus escopos. Se já
  existe branch ativa do mesmo assunto, continuar nela e atualizar o PR existente; nunca abrir
  branch ou PR duplicado para corrigir, complementar ou documentar uma entrega ainda aberta. Nova
  branch só depois da integração da anterior ou para funcionalidade independente e autorizada. Um
  PR funcional por vez, sempre a partir de `origin/main` atualizada; sem force push, sem excluir
  branches, sem merge automático.
- Inspecionar `git status` e `git diff` antes de finalizar; nunca `git add .` indiscriminado.
- Commit, push e abertura de PR respeitam a autorização dada na conversa. Merge e criação de tag
  de release exigem autorização explícita.
- Cada microtarefa é entregue no formato definido em `.junie/guidelines_code_review.md`
  (Executive Summary → Project Status + parecer GO / CONDITIONAL GO / NO-GO) e só é concluída
  quando a Definition of Done do mesmo arquivo estiver demonstrada.

## 11. Limitações de ambiente

A máquina de desenvolvimento de referência tem 4 GB de RAM. O `compose.yaml` da raiz sobe por
padrão apenas o conjunto core (PostgreSQL, Keycloak, job de migração e aplicação), com limites de
memória; o único profile opcional do Compose hoje é `observability` (o profile `integration`, com
RabbitMQ e worker, só passa a existir com o P1). Não confundir com os profiles do Spring: `dev` (execução local) e `integration`
(testes de integração). Suítes pesadas rodam em CI. Nunca
reduzir silenciosamente a qualidade dos testes: informar o que rodou localmente, o que rodou
remotamente e o que ficou pendente.

## 12. Comandos

Todos executados e conferidos em 2026-12-20, e os da interface em 2026-12-27 (resultados em
`docs/PROJECT_CHECKLIST.md`, seção de registro de testes). Rodar a partir da raiz do repositório,
salvo os da interface, que rodam em `frontend/`.

| Objetivo | Comando | Precisa de Docker |
|---|---|---|
| Gate completo (o mesmo do CI, sem reaproveitar resultado em cache): formatação, unitários, arquitetura, integração, SBOM | `./gradlew clean check --no-build-cache` | Sim |
| Ciclo rápido: unitários e testes de arquitetura | `./gradlew :backend:test` | Não |
| Integração com PostgreSQL real (Testcontainers) | `./gradlew :backend:integrationTest` | Sim |
| Aplicar a formatação (google-java-format) | `./gradlew :backend:spotlessApply` | Não |
| Regenerar lockfiles depois de alterar o catálogo | `./gradlew :backend:dependencies --write-locks` | Não |
| Gate de nomenclatura | `scripts/check-naming.sh` | Não |
| Instalar o gate pré-push (Gitleaks, nomenclatura e gate completo antes de todo push; uma vez por clone) | `scripts/install-git-hooks.sh` | Sim |
| Autoteste do gate pré-push (repositório e remoto descartáveis) | `scripts/git-hooks/test-pre-push.sh` | Sim |
| Criar `.env` local com valores aleatórios (uma vez) | `scripts/generate-local-env.sh` | Não |
| Subir PostgreSQL, Keycloak, o job de migração e a aplicação (a aplicação só inicia depois do job terminar com sucesso; ADR-018) | `docker compose up --detach --build --wait` | Sim |
| Aplicar as migrations no host, antes do `bootRun` (o mesmo job do Compose) | `./gradlew :backend:migrateDatabase` | Sim |
| Smoke test HTTP do ambiente em execução | `scripts/smoke-test.sh` | Sim |
| Interface: instalar, lint, testes de módulos e build (em `frontend/`, Node.js 22) | `npm ci && npm run lint && npm test && npm run build` | Não |
| Interface: testes de navegador sobre o build (em `frontend/`) | `npm run e2e` | Não |
| Interface: testes de navegador contra o ambiente em execução, com o Keycloak real (em `frontend/`) | `npm run e2e:runtime` | Sim |
| Interface: refazer as telas mostradas na landing, depois de mudar uma delas (em `frontend/`) | `npm run images:landing` | Não |
| Carregar a massa de demonstração no ambiente em execução: três empresas fictícias criadas pela API (não altera nada se elas já existem) | `scripts/demo-data.sh` | Sim |
| Interface: refazer as capturas `demo-*` da galeria, depois de carregar a massa num volume vazio (em `frontend/`, com o `.env` carregado) | `npm run images:demo` | Sim |
| Interface: servidor de desenvolvimento em `localhost:5173`, com proxy para a aplicação em `localhost:8080` (em `frontend/`) | `npm run dev` | Não |
| Medição de carga (k6, 50 req/s por 10 min; ambiente em execução) | `scripts/performance/load-test.sh` | Sim |
| Subir também a observabilidade (collector, Prometheus, Tempo, Loki, Grafana; `NEXUS_OTLP_ENABLED=true` no `.env`) | `docker compose --profile observability up --detach --wait` | Sim |
| Medir o disparo real dos alertas (deixa a aplicação indisponível durante a medição; cerca de uma hora) | `scripts/observability-alerts-demo.sh` | Sim |
| Derrubar o ambiente e apagar o volume | `docker compose down --volumes` | Sim |

Aplicação no host, com a infraestrutura do Compose (`docker compose up --detach --wait postgres
keycloak`). A aplicação não aplica migrations e recusa subir com o schema atrasado (ADR-018), então
o job roda antes. Ela também recusa subir sem o build da interface, que no profile `dev` é lido de
`frontend/dist/`:

```bash
(cd frontend && npm ci && npm run build)
set -a; . ./.env; set +a
./gradlew :backend:migrateDatabase
SPRING_PROFILES_ACTIVE=dev ./gradlew :backend:bootRun
```

Regras de uso:

- Alterar `gradle/libs.versions.toml` exige regenerar os lockfiles na mesma mudança; o modo
  estrito falha o build caso contrário. Alterar imagem, versão do Gradle ou do Spring Boot exige
  atualizar `versions.lock` (o teste `InfrastructureImagePinningTest` cobra).
- Alterar uma dependência em `frontend/package.json` exige atualizar `frontend/package-lock.json`
  e a seção correspondente do `versions.lock` na mesma mudança. Acrescentar uma página segue o
  procedimento de `docs/architecture/WEB_FRONTEND.md` (seção 6).
- No notebook de 4 GB, o ciclo normal é `:backend:test`. Os limites de memória dos serviços que
  ficam em execução no conjunto core somam 1.664 MiB; o job de migração (limite de 384 MiB) roda
  alguns segundos antes da aplicação e termina. O consumo real na máquina alvo ainda não foi medido
  (`FND-10`). Uma simulação com limite de cgroup coube em 4 GiB e em 2,75 GiB (pico residente de
  2,1 GiB, sem OOM; `docs/testing/PERFORMANCE.md`). Suítes pesadas ficam para o CI.
- O `.env` nunca é versionado. Se ele for recriado, o volume do PostgreSQL precisa ser apagado
  junto, porque guarda as senhas com que foi inicializado.
