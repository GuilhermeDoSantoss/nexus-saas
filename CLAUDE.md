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

O **Nexus SaaS Blueprint v3.1** é referência normativa, mas **não está versionado neste
repositório** (ver pendência `GOV-01` no checklist). Enquanto não for conciliado, toda decisão
derivada apenas do prompt de iniciação deve permanecer marcada como "pendente de conciliação com
o blueprint". Nunca cite conteúdo do blueprint que não tenha sido lido de fato.

## 2. Retomada de sessão

Antes de qualquer alteração, reconstrua o contexto a partir do disco, não da memória da conversa:

```bash
git status
git log --oneline -20
```

Depois leia, nesta ordem: `docs/PROJECT_CHECKLIST.md` (status, pendências, últimos testes),
`docs/adr/README.md` (índice e status dos ADRs), `docs/DELIVERY_PLAN.md` (próxima microtarefa e
dependências) e as guidelines aplicáveis ao trabalho (seção 5).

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

## 4. Nomenclatura

- Organizar tudo por **capacidade de negócio**, funcionalidade, componente e microtarefa
  descritiva (ex.: Tenant Provisioning, Tenant Isolation, Payment Processing).
- É proibido rotular trabalho por ordem cronológica numerada (os termos vetados e a forma de
  verificá-los estão em `.junie/guidelines_git.md`). Vale para README, código, comentários,
  packages, classes, métodos, branches, commits, PRs, diagramas, documentação, checklists,
  testes, interface do produto e configuração.
- `P0`, `P1` e `P2` são usados **exclusivamente** como prioridade de produto.
- Código, identificadores, commits e comentários em inglês técnico. Documentação pública em
  PT-BR, com resumo em inglês quando pertinente.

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
  `entitlements`, `payments`, `audit`, `integrations`, `shared`, `bootstrap`.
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
- Role de runtime sem `BYPASSRLS` e sem propriedade das tabelas; role de migrations separada.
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
- Inspecionar `git status` e `git diff` antes de finalizar; nunca `git add .` indiscriminado.
- Commit, push e abertura de PR respeitam a autorização dada na conversa. Merge e criação de tag
  de release exigem autorização explícita.
- Cada microtarefa é entregue no formato definido em `.junie/guidelines_code_review.md`
  (Executive Summary → Project Status + parecer GO / CONDITIONAL GO / NO-GO) e só é concluída
  quando a Definition of Done do mesmo arquivo estiver demonstrada.

## 11. Limitações de ambiente

A máquina de desenvolvimento de referência tem 4 GB de RAM. Usar profiles do Docker Compose
(`core`, `observability`, `messaging`) com limites de memória; suítes pesadas rodam em CI. Nunca
reduzir silenciosamente a qualidade dos testes: informar o que rodou localmente, o que rodou
remotamente e o que ficou pendente.

## 12. Comandos

Ainda não há build no repositório. Os comandos de build, teste, lint e execução serão registrados
aqui pela microtarefa `FND-01` (Engineering Foundation), junto com a evidência de execução.
