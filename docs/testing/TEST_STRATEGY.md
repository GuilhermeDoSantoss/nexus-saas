# Estratégia de testes

> **Summary (EN):** Test strategy for Nexus SaaS. Risk drives depth: tenant isolation,
> authorization, quota and payment confirmation get adversarial and concurrency tests against real
> PostgreSQL. This document defines what must be proven. The suites of the delivered capabilities run
> in the full gate and in CI; the checkout page, the sandbox homologation and the end-to-end
> homologation are still to be tested.

Status: **em uso.** As suítes das capacidades entregues rodam no gate completo e no CI, e os resultados
estão no registro de testes do [checklist](../PROJECT_CHECKLIST.md). Ainda sem teste, porque ainda não
existem: a página de checkout, a homologação em sandbox do provedor de pagamento e a homologação de
ponta a ponta (`VAL-01`).
Regras operacionais (anotações, proibições, checklist): [`.junie/guidelines_testing.md`](../../.junie/guidelines_testing.md).

## 1. Princípios

1. **Evidência, não intenção.** Teste compilado não é teste executado. Só conta o que rodou e
   teve o resultado lido.
2. **Profundidade proporcional ao risco.** Cobertura é definida por criticidade, não por um
   percentual único.
3. **O banco real é parte do sistema.** RLS, constraints, locks e transações só são provados em
   PostgreSQL 17 (Testcontainers), conectando como a role de runtime. H2 não é evidência.
4. **Determinismo.** Sem `sleep`, sem dependência de ordem, sem estado compartilhado entre
   testes, relógio injetável.
5. **Nenhuma chamada externa involuntária.** Suítes normais usam stubs controlados. Chamadas ao
   sandbox do provedor de pagamento vivem em uma suíte separada, acionada explicitamente.
6. **Mocks não escondem o problema.** Mock apenas de portas de saída em teste unitário de use
   case. Persistência, segurança HTTP e transações são testadas com as implementações reais.

## 2. Níveis de teste

| Nível | Objeto | Infraestrutura | Onde roda |
|---|---|---|---|
| Unitário | Domínio, value objects, máquinas de estado, matriz de permissões, use cases com portas falsas | JVM | Local e CI |
| Arquitetural | Regras de camadas, módulos, ciclos, dependências proibidas | ArchUnit | Local e CI |
| Persistência | Repositórios `JdbcClient`, migrations, constraints, policies, funções de lookup | PostgreSQL (Testcontainers) | Local (por classe) e CI |
| Integração | Use case + transação + banco; controller + segurança + banco | Spring + PostgreSQL | Local (seletivo) e CI |
| Segurança | Autenticação, CSRF, JWT, autorização, isolamento, IDOR | Spring + PostgreSQL; Keycloak real em subconjunto | CI (Keycloak); local (demais) |
| Contrato | Problem Details, OpenAPI × comportamento, stubs do provedor | Spring + stub HTTP | Local e CI |
| Frontend (módulos) | Cliente HTTP (CSRF, limite de tempo, cancelamento, versões, idempotência, paginação, escopo de organização, mensagens de erro), utilitários, componentes (formulário, estado de erro, paginação, sessão encerrada incluídos), tokens de design (contraste) e as próprias regras de lint | Vitest com jsdom | Local e CI (desde o `WEB-01`) |
| Frontend (navegador, sobre o build) | Páginas reais no Chromium, com o backend simulado por interceptação: estados de carregamento, vazio e erro, teclado e foco, acessibilidade (axe, sempre com a página em repouso: o verificador espera terminar o que está aparecendo ou sumindo), ausência de erro no console, de rolagem horizontal e de dado em web storage, nas larguras de desktop e de telefone. As páginas do produto são as do build; a referência do Design System, que não entra no build, é aberta no servidor de desenvolvimento | Playwright + `vite preview` | Local e CI (desde o `WEB-01`) |
| Entrega da interface | A aplicação serve páginas e arquivos com os cabeçalhos, o cache, a CSP e a cadeia de segurança corretos, e recusa subir com o build incompleto | Spring + PostgreSQL, com um build de fixture | Local e CI |
| E2E | Jornadas completas pelo navegador. **Hoje:** login real pelo Keycloak, a jornada de onboarding (organização criada pelo formulário, troca de organização com duas abas, convite recusado para a conta errada, aceite pela pessoa convidada a partir da outra aba, sessão perdida), a jornada de membros e convites (convite emitido na tela com o link lido uma única vez, único proprietário protegido, aceite com a outra conta, troca de papel, remoção e revogação de um convite cujo link passa a ser recusado), as jornadas de projetos, tarefas, dashboard, plano, auditoria e configurações, a contratação do PRO com o provedor simulado, pelo contrato, até a aplicação confirmar o pagamento e a página do plano mostrar o PRO, e o contrato do cliente HTTP contra a aplicação real, com token CSRF, versões, cursores e sessão perdida e retomada (`npm run e2e:runtime`, 54 testes). Os cenários que criam organização respeitam o limite de criações de produção e se declaram pulados, com o motivo, quando ele está esgotado. **Demais jornadas de produto:** `WEB-12` e `VAL-01` | App + PostgreSQL + Keycloak + Playwright | Local e CI, sobre a imagem construída |
| Homologação de sandbox | Três meios de pagamento no provedor | Sandbox externo | Manual, com autorização |
| Performance | Cenários de leitura e escrita. Meta de laboratório do Blueprint v3.1: 50 req/s por 10 min com p95 de leitura de 200 ms — **hipótese a medir, não resultado**; registrar hardware, dataset, versão, warm-up, duração, concorrência, taxa de erros, p50/p95/p99 e throughput | k6 | Ambiente autorizado |
| Recuperação | Banco indisponível (a aplicação falha fechada, a readiness reporta e o serviço se recupera sem intervenção quando o banco volta); backup e restore em ambiente isolado, com RTO e RPO medidos | PostgreSQL isolado | Ambiente autorizado |

## 3. Profundidade por criticidade

| Criticidade | Capacidades | Exigência |
|---|---|---|
| Crítica | Tenant Isolation, autorização, quota, provisionamento, confirmação financeira e ativação | Testes adversariais e de concorrência com banco real; todo caminho negativo listado nos requisitos coberto; nenhum finding aberto |
| Alta | Convites, memberships, projetos, tarefas, auditoria, idempotência | Unitários das regras + integração dos caminhos principais e negativos |
| Média | Consultas, paginação, frontend, observabilidade | Integração dos caminhos principais; E2E das jornadas |
| Baixa | Páginas estáticas, textos | Lint, build e smoke |

## 4. Suítes obrigatórias por capacidade

| Capacidade | Cenários que precisam existir |
|---|---|
| Engineering Foundation | Build completo; contexto Spring; conexão com PostgreSQL real; execução do Liquibase; smoke HTTP; regras ArchUnit; inicialização dos containers |
| Identity and Access Management | Sessão válida e expirada; logout; JWT inválido, expirado, issuer incorreto, audience incorreta, scope insuficiente; CSRF; reutilização indevida de sessão; acesso não autenticado |
| Tenant Provisioning | Duas organizações; duplicada; provisionamento concorrente; falha na criação da membership com rollback; idempotência (mesma chave, mesmo e outro payload); identidade em várias organizações; organização suspensa; principal sem membership |
| Tenant Isolation | A lê, atualiza, insere em e exclui de B; ausência de contexto; contexto inválido; foreign key cruzada; consultas com a role de runtime; ausência de `BYPASSRLS`; reutilização sequencial da mesma conexão entre A e B; rollback após erro; operações concorrentes; revogação de membership; manipulação do tenant pelo navegador |
| Memberships, Roles & Invitations | Matriz RBAC completa; convite expirado e revogado; aceite concorrente; último OWNER; revogação de acesso; escalada de privilégios; IDOR/BOLA; acesso horizontal e vertical |
| Project e Task Management | CRUD conforme contrato; arquivamento; atribuição inválida; transição inválida; atualização concorrente; ETag desatualizado; autorização; regressão de isolamento |
| Plans, Subscriptions & Quotas | 5 vagas e 20 criações simultâneas → exatamente 5 sucessos, 15 rejeições, contador consistente (**implementado** no `ENT-03`: `ProjectQuotaConcurrencyIntegrationTest`, com as 20 transações esperando a mesma linha, conferido em `pg_stat_activity`, sem `Thread.sleep`, repetido 3 vezes); arquivamento libera quota; expiração com relógio controlado |
| Audit Trail | Evento por ação relevante; imutabilidade (sem `UPDATE`/`DELETE`); ausência de dados sensíveis; isolamento; paginação e autorização da consulta |
| Payment Processing | Pix confirmado, pendente e expirado; débito aprovado com 3DS e recusado; crédito aprovado e recusado; timeout; falha de comunicação; notificação inválida, repetida e fora de ordem; valor e moeda divergentes; cobrança de outro tenant; usuário sem papel OWNER; clique duplo; idempotência e confirmação concorrentes; ativação única; retomada após recarregar; falha ao atualizar assinatura; recuperação após resposta perdida |
| Web Frontend | Módulos JavaScript; lint HTML, CSS e JavaScript; build de produção; Playwright desktop e mobile; fluxos de autorização; troca de organização; erros HTTP; checkout |

Os cenários de Redis, mensageria, importação CSV, webhooks de saída e feature flags (P1) estão
listados em `.junie/guidelines_testing.md` e serão detalhados quando essas capacidades iniciarem.
O blueprint exige, para o P1, o teste de entrega duplicada em cache e fila (contexto de tenant
preservado, efeito único).

A correspondência entre os testes de aceite do Blueprint v3.1 e estas suítes está em
[`BLUEPRINT_TRACEABILITY.md`](../BLUEPRINT_TRACEABILITY.md), seção "Segurança, invariantes e
testes".

## 5. Estratégia para a máquina de 4 GB

- Um único container PostgreSQL reutilizado pela JVM de teste; isolamento entre testes por dados
  (tenants novos por teste), não por recriação do container.
- Testes que exigem Keycloak real são marcados e ficam fora da execução local padrão; a validação
  de JWT nos demais testes usa chaves de teste e um JWKS local, exercitando o decodificador real.
- Execução local por módulo ou por classe; a suíte completa é do CI.
- O relatório de cada entrega separa: executado localmente, executado em CI, pendente.

## 6. Dados de teste

- Apenas dados sintéticos. Organizações de referência: `lume-digital` e `vertice-servicos`
  (fictícias).
- Builders de teste por aggregate; nenhum teste depende de dado criado por outro.
- Números de cartão: somente os de teste publicados pelo provedor, e somente na suíte de sandbox.

## 7. Relatório de teste de cada entrega

Comandos executados · ambiente · commit ou estado do código · testes executados, aprovados,
reprovados e ignorados · limitações. Modelo completo em
[`.junie/guidelines_code_review.md`](../../.junie/guidelines_code_review.md).

## 8. Riscos da estratégia

| Risco | Mitigação |
|---|---|
| Testes de concorrência instáveis | Sincronização por barreiras (latch), nunca por tempo; repetição em CI para detectar flakiness |
| Suíte de integração lenta | Container compartilhado; paralelismo apenas em CI |
| JUnit 6 e Testcontainers 2 recentes | Validar a base de testes no bootstrap, antes das regras de negócio |
| Sandbox do provedor instável ou limitado | Homologação separada; limitações reais documentadas; suíte normal independente |
| Diferença entre local e CI | CI é a fonte de verdade dos gates |
