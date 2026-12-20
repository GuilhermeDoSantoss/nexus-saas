# Nexus SaaS

Plataforma B2B multi-tenant para pequenas equipes organizarem empresas, equipes, projetos e
tarefas, com isolamento de dados entre organizações, controle de acesso por papel, auditoria e
contratação de planos.

> **English summary:** Nexus SaaS is a B2B multi-tenant platform for managing organizations,
> teams, projects and tasks. It is designed as a modular monolith (Java 21, Spring Boot,
> PostgreSQL with Row-Level Security, Keycloak, a framework-free HTML/CSS/JavaScript frontend)
> with plan subscriptions paid through a payment provider sandbox. **The repository currently
> contains the documentation baseline and the executable backend foundation (build, security
> baseline, database roles and migrations, containers, CI workflows). No business feature, no
> frontend and no payment integration exist yet.**

## Estado atual

| Item | Situação |
|---|---|
| Governança, produto e arquitetura | Documentados e conciliados com o Blueprint v3.1 ([matriz de rastreabilidade](docs/BLUEPRINT_TRACEABILITY.md)) |
| Decisões arquiteturais | Propostas ([`docs/adr/`](docs/adr/README.md)), nenhuma aceita |
| Fundação do backend | Executável: build, testes de arquitetura e de integração, migrations, segurança HTTP deny-by-default, imagem e Compose |
| Funcionalidades de negócio | Não iniciadas (organizações, convites, papéis, projetos, tarefas, planos) |
| Frontend | Não iniciado |
| Pagamentos | Contrato do PagBank validado apenas em documentação; nenhuma integração, nenhuma chamada ao provedor |
| Pipeline de CI | `CI` e `CodeQL` executados com sucesso por disparo manual; ainda não atuam como gate de Pull Request (não há branch `main`). Detalhes em [`docs/PROJECT_CHECKLIST.md`](docs/PROJECT_CHECKLIST.md) |
| Ambiente de produção | Não existe; projeto de laboratório |

O estado detalhado, as decisões abertas, os comandos executados e seus resultados reais estão em
[`docs/PROJECT_CHECKLIST.md`](docs/PROJECT_CHECKLIST.md).

## Executar localmente

Pré-requisitos: Docker com Compose v2 e um shell POSIX (no Windows, Git Bash ou WSL) para os
scripts; JDK 21 apenas para rodar o Gradle fora do container. O Gradle é baixado pelo wrapper.

```bash
scripts/generate-local-env.sh
```

```bash
docker compose up --detach --build --wait
```

```bash
scripts/smoke-test.sh
```

O primeiro comando cria um `.env` local com credenciais aleatórias (nunca versionado). O segundo
sobe PostgreSQL 17, Keycloak 26 e a aplicação, com limites de memória pensados para uma máquina de
4 GB. O terceiro confere as probes de saúde, a negação por padrão e o fluxo de token contra o
Keycloak. Para encerrar e apagar os dados locais:

```bash
docker compose down --volumes
```

Verificação completa do código (formatação, testes unitários, de arquitetura e de integração com
PostgreSQL real):

```bash
./gradlew clean check
```

O que existe para ver hoje é infraestrutura: `GET /actuator/health` responde, qualquer outra rota
responde 401 e `/api/v1/**` exige um token válido do Keycloak. Não há tela nem endpoint de
negócio.

## Por onde começar

| Quero entender | Leia |
|---|---|
| O produto e para quem ele é | [`docs/product/PRODUCT_VISION.md`](docs/product/PRODUCT_VISION.md), [`docs/product/PRD.md`](docs/product/PRD.md) |
| Como dois clientes fictícios seriam atendidos | [`docs/fde/README.md`](docs/fde/README.md) |
| A arquitetura | [`docs/architecture/ARCHITECTURE.md`](docs/architecture/ARCHITECTURE.md), [`docs/architecture/C4/`](docs/architecture/C4/README.md) |
| As decisões e seus trade-offs | [`docs/adr/README.md`](docs/adr/README.md) |
| Versões, compatibilidade e evidências de build | [`docs/architecture/STACK.md`](docs/architecture/STACK.md), [`versions.lock`](versions.lock) |
| O que o blueprint exige e onde está coberto | [`docs/BLUEPRINT_TRACEABILITY.md`](docs/BLUEPRINT_TRACEABILITY.md) |
| Como o isolamento entre empresas funciona | [ADR-002](docs/adr/ADR-002-shared-database-row-level-security.md), [fluxo de isolamento](docs/architecture/sequence/tenant-isolation-flow.md) |
| Segurança | [`SECURITY.md`](SECURITY.md), [`docs/security/SECURITY_STRATEGY.md`](docs/security/SECURITY_STRATEGY.md), [modelo de ameaças](docs/security/threat-model/README.md) |
| Como a qualidade será comprovada | [`docs/testing/TEST_STRATEGY.md`](docs/testing/TEST_STRATEGY.md) |
| A ordem de construção | [`docs/DELIVERY_PLAN.md`](docs/DELIVERY_PLAN.md) |
| As regras de engenharia do projeto | [`CLAUDE.md`](CLAUDE.md), [`.junie/`](.junie/) |

## Avisos

- As empresas citadas na documentação (Agência Lume Digital e Vértice Serviços Empresariais) são
  **fictícias** e todos os dados são sintéticos.
- Metas de performance, métricas de produto e projeções financeiras presentes na documentação são
  **hipóteses**, não resultados.
- Nenhuma cobrança real é realizada; a integração de pagamentos prevista usa exclusivamente
  ambiente de sandbox.

Este README será ampliado (demonstração, capturas de tela, evidências de produto) quando houver
funcionalidade de negócio executável.
