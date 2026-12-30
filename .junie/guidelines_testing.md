# Diretrizes de testes

Estratégia, tipos de teste, anotações compostas e cenários obrigatórios.

## Quando consultar

Antes de escrever qualquer teste e antes de declarar qualquer entrega como validada.

## 1. Regras de honestidade

- **Compilado não é executado.** Só afirmar que um teste passou depois de rodá-lo e ler o
  resultado. O relatório de entrega traz o comando, o ambiente, o commit/estado testado e as
  contagens reais de aprovados, reprovados e ignorados.
- Correção feita depois da execução exige reexecutar os testes impactados.
- Teste desabilitado (`@Disabled`) precisa de motivo e de item pendente no checklist; conta
  como **ignorado**, nunca como aprovado.
- Infraestrutura indisponível (ex.: Docker fora do ar) → registrar exatamente quais suítes não
  rodaram. Não substituir por teste mais fraco em silêncio.
- Critério de aceite é expectativa; resultado é o que foi medido. Nunca escrever um como se
  fosse o outro.

## 2. Baseline

JUnit Jupiter 6.0.3, Mockito 5.23.0, AssertJ 3.27.7, Testcontainers 2.0.5 (gerenciados pelo
Spring Boot 4.1.x), ArchUnit, Playwright, k6. Nomes de módulos/artefatos do Testcontainers 2 e
de anotações de teste do Spring Boot 4: confirmar na documentação da versão em uso.

## 3. Tipos de teste e o que cada um sobe

| Tipo | Marcação | Sobe | Não sobe | Onde roda |
|---|---|---|---|---|
| Unitário | JUnit puro | Nada além da classe sob teste e dublês | Spring, banco, rede | Local e CI |
| Arquitetural | `@ArchTest` (ArchUnit) | Bytecode importado | Spring, banco | Local e CI |
| `@GatewayTest` | Anotação composta | Fatia de persistência **ou** gateway: `DataSource` + `JdbcClient` + Liquibase contra PostgreSQL Testcontainer, **ou** cliente HTTP contra stub local | Camada web, segurança HTTP, Keycloak | Local e CI |
| `@IntegrationTest` | Anotação composta | Contexto Spring da aplicação, conectando como **role de runtime** e sem a credencial de migrations, + PostgreSQL Testcontainer migrado antes de qualquer contexto pelo código do job de migrations (`DatabaseMigrations`, `GOV-36`) | Keycloak real, provedores externos (substituídos por stubs/dublês de porta) | Local (quando couber em 4 GB) e CI |
| `@E2ETest` | Anotação composta | Aplicação completa em porta aleatória + PostgreSQL + Keycloak em containers | Provedores externos reais | **CI** (pesado para a máquina de 4 GB) |
| E2E de navegador | Playwright | Conjunto core do Compose em execução + browser | — | CI; local sob demanda |
| Homologação sandbox | Tag/tarefa dedicada, opt-in | Chamadas reais ao sandbox do provedor | — | Manual/autorizada; **nunca** na suíte normal |

Regras das anotações compostas:

- Antes de usar uma anotação, a tabela acima precisa refletir exatamente o que ela inicializa;
  mudar a anotação exige atualizar esta tabela no mesmo PR.
- Containers são compartilhados por JVM de teste (singleton) para caber em memória; o
  isolamento entre testes é por dados (tenants novos a cada teste), não por container novo.
- Liquibase roda com a credencial de migrations, fora do contexto Spring: `PostgresTestDatabase`
  aplica o changelog uma vez por JVM com `DatabaseMigrations`, como o job de migrations
  (`GOV-36`); a aplicação de teste recebe só a credencial de runtime. **Os testes conectam como a
  role de runtime**.
  Teste que conecta como dona das tabelas não exercita RLS e não vale como evidência.
- Tags JUnit (`unit`, `integration`, `e2e`, `sandbox`) permitem tarefas Gradle separadas.
  Hoje: `./gradlew test` executa unitários e arquiteturais (sem Docker); `./gradlew
  integrationTest` executa os testes com a tag `integration` (Testcontainers, PostgreSQL real);
  `./gradlew check` executa os dois. Os comandos rodam na raiz do repositório.
- Anotação composta já implementada: `@IntegrationTest`. `@GatewayTest` e `@E2ETest` são
  criadas junto com o primeiro código que precisar delas; até lá, as linhas correspondentes da
  tabela descrevem a intenção, não um artefato existente.

## 4. Unitários

- Alvo: domínio, value objects, validadores, máquinas de estado, matriz RBAC, use cases
  (com dublês das portas), mappers, cálculos.
- Preferir **fakes em memória** das portas a mocks com muitas expectativas; mock para verificar
  interação que é o próprio comportamento (ex.: auditoria registrada).
- `TenantTransactionRunner` em teste unitário: fake que executa o trabalho diretamente. O fake
  não prova isolamento: quem prova é a suíte de integração do adapter, que usa PostgreSQL real,
  conecta como `nexus_app` e força o reuso físico com pool de uma conexão.
- `Clock` fixo. Nenhum `Thread.sleep`.
- Máquinas de estado: teste parametrizado cobrindo **todas** as transições (válidas e
  inválidas), gerado a partir do enum, para que estado novo sem regra quebre o teste.
- Mock não pode esconder o problema real: comportamento que depende de SQL, RLS, constraint,
  lock ou serialização é testado em integração, não mockado.

## 5. Arquiteturais (ArchUnit)

Regras mínimas, todas como falha de build:

- `domain` não depende de Spring, JDBC, Jakarta, Jackson nem de `application`/`adapter`;
- `application` não depende de Spring, JDBC, servlet nem de `adapter`;
- sem ciclos entre módulos nem entre pacotes;
- um módulo só acessa `application.usecase` e `application.dto` de outro módulo;
- adapters de um módulo não acessam adapters de outro;
- `JdbcClient`, `DataSource` e a API do driver PostgreSQL (`org.postgresql`) só em
  `adapter.outbound.persistence` (e na implementação da porta de transação);
- controllers não acessam portas de saída diretamente;
- transação só é demarcada pelo adapter da porta de transação: nenhuma classe fora de
  `shared.adapter.outbound.persistence` e de `bootstrap` depende de
  `org.springframework.transaction` ou `jakarta.transaction`;
- `TenantContext` só é criado (construtor ou referência a construtor) dentro do módulo `access`;
- o contexto sem pessoa (`SystemTenantAccess`) só é pedido pelas rotinas citadas pelo nome, e cada uma só é
  chamada pelo seu agendador: nenhum controller, use case de requisição ou outro módulo chega a elas;
- `app.tenant_id` e `set_config` só existem no bytecode de `JdbcTenantTransactionRunner`
  (`TenantSettingOwnershipTest`, varredura das classes compiladas);
- proibições: `java.util.Date` no domínio, `float`/`double` em tipos de dinheiro, uso de
  `jakarta.persistence`/Hibernate ORM em qualquer lugar.

## 6. Integração

- PostgreSQL real, mesma major de produção. **H2 é proibido** — não suporta RLS e não é
  evidência de nada.
- Cada teste cria os próprios tenants com IDs novos; nenhum teste depende de ordem ou de dado
  deixado por outro.
- Limpeza: dados isolados por tenant descartável; não usar `TRUNCATE` global que interfira em
  execução paralela.
- Controllers: testar via HTTP real do contexto (status, headers, Problem Details, `ETag`,
  CSRF), não chamando o método Java.
- Segurança M2M sem Keycloak: JWT assinado com chave de teste e JWKS servido por stub local,
  exercitando a validação real (assinatura, `exp`, `iss`, `aud`, scope). Um conjunto reduzido
  de `@E2ETest` valida o fluxo contra Keycloak real.
- Provedores externos: stub HTTP local com respostas controladas (contrato), incluindo timeout,
  5xx e resposta malformada.

### Concorrência

- Disparar as N operações com `CountDownLatch`/barreira para largada simultânea e aguardar com
  timeout de `Future`. **Sem sleeps arbitrários.**
- Verificar o resultado no banco (contagens, constraints), não só os retornos.
- Repetir o cenário algumas vezes na mesma execução para reduzir falso-verde.

**Quota — critério de aceite obrigatório** (expectativa, não resultado obtido): tenant com
quota restante de 5 projetos, 20 requisições simultâneas de criação → exatamente 5 criações
bem-sucedidas, 15 rejeições por quota, consumo final consistente e nenhum projeto além do
limite.

Outros cenários concorrentes obrigatórios: provisionamento com a mesma `Idempotency-Key`,
aceite simultâneo do mesmo convite (um vence), atualização com `ETag` desatualizado (`412`),
confirmação simultânea do mesmo pagamento (ativação única do PRO).

## 7. Lista adversarial obrigatória de RLS

Executada com PostgreSQL real, conectando como role de runtime:

1. Tenant A tenta ler dados de B → zero linhas.
2. Tenant A tenta atualizar dados de B → zero linhas afetadas.
3. Tenant A tenta inserir linha vinculada a B → rejeitado por `WITH CHECK`.
4. Tenant A tenta excluir recursos de B → zero linhas afetadas.
5. Ausência de contexto → nenhuma linha visível, escrita rejeitada.
6. Contexto inválido (não UUID, string vazia) → falha/negação.
7. Foreign key cruzada (filho de A apontando para pai de B) → rejeitada.
8. Consultas executadas com a role de runtime (não com a dona).
9. Role de runtime sem `BYPASSRLS`, sem `SUPERUSER` e não dona das tabelas (consulta ao
   catálogo).
10. Reutilização sequencial da **mesma conexão física** para A e depois B → sem vazamento de
    contexto.
11. Rollback após erro → contexto e dados não persistem.
12. Operações concorrentes de A e B → cada uma vê só o próprio tenant.
13. Revogação de membership → acesso negado na requisição seguinte.
14. Manipulação do tenant pelo browser (path, header, corpo, query) → negado.

Aplicar os itens 1–7 a **toda** tabela tenant-scoped (teste parametrizado pelo catálogo, para
que tabela nova sem policy quebre o build). A forma de cada tabela já é exigida por
`TenantIsolationCatalogIntegrationTest`; os itens 1 a 12 estão provados sobre tabelas de teste em
`TenantRowLevelSecurityIntegrationTest` e são repetidos sobre as tabelas reais em `ISO-05`. Critério de aceite: nenhuma tentativa cruzada lê ou
modifica dado não autorizado.

O item 13 está provado no nível do lookup restrito (`ISO-03`): uma membership revogada some do
resultado na consulta seguinte (`RestrictedMembershipLookupIntegrationTest`), e a requisição
seguinte da mesma sessão recebe `404` (`TenantAccessHttpIntegrationTest`, `ISO-06`). O lookup tem verificação de catálogo própria
(`RestrictedLookupCatalogIntegrationTest`, uma fixture quebrada por regra) e testes de privilégio
das três roles (`RestrictedLookupPrivilegesIntegrationTest`). Fixtures que rodam pelo Liquibase
não podem substituir um objeto compartilhado por outras classes de teste: a evolução de função usa
uma função e um schema próprios, senão uma mutação na receita principal fica invisível.

## 8. Segurança

- Sessão válida, expirada, logout, reutilização indevida, acesso não autenticado.
- JWT inválido, expirado, issuer incorreto, audience incorreta, scope insuficiente.
- CSRF: mutação sem token e com token errado.
- RBAC: teste parametrizado `role × permissão` cobrindo a matriz inteira (permitido e negado).
- Último OWNER, escalada de privilégios, IDOR/BOLA horizontal e vertical.
- Convites: expirado, revogado, reutilizado, destinatário errado.
- Organização suspensa, principal sem membership.

## 9. Contrato

- OpenAPI gerado comparado com o arquivo versionado em `openapi/`; divergência falha o build.
- Testes HTTP verificam que status, headers e corpo reais correspondem ao contrato, incluindo
  erros.
- Contrato do provedor de pagamento simulado por stubs versionados no repositório; os stubs só
  podem conter campos confirmados na documentação oficial.

## 10. Frontend e E2E

- Unitários de módulos JavaScript (Vitest); lint de HTML, CSS e JavaScript; build de produção.
- Playwright em projeto desktop e mobile: autenticação, onboarding, troca de organização,
  autorização (elementos ocultos **e** resposta negada do backend), erros HTTP, checkout.
- Esperas por condição (`expect(...).toBeVisible()`), nunca por tempo fixo.
- Pagamentos em E2E usam o adapter simulado; homologação em sandbox é separada.

## 11. Performance e recuperação

- k6 com cenário, dataset, hardware, versão (commit), warm-up, duração, concorrência e
  configuração documentados. Metas (50 req/s, 10 min, p95 de leitura ≤ 200 ms) são
  **hipóteses de laboratório**; só publicar números medidos.
- Cada medição registra p50, p95, p99, throughput e taxa de erros, é comparada com a baseline
  anterior e tem os artefatos brutos anexados. Nenhum resultado é apresentado como SLA de
  produção.
- Backup e restore reais em ambiente isolado, com validação de integridade e de RLS após o
  restore.

## 12. Chamadas externas involuntárias

- Suítes normais rodam sem credencial de provedor e com o adapter de pagamento simulado como
  padrão do profile de teste.
- O adapter real só é ativado por configuração explícita + tag `sandbox`; ausência da
  credencial faz o teste ser ignorado com motivo, nunca aprovado.

## 13. Qualidade dos testes

- Determinísticos, independentes, sem ordem, sem sleeps, sem relógio do sistema.
- Uma razão para falhar por teste; nome descreve comportamento
  (`rejectsProjectCreationWhenQuotaIsExhausted`).
- Assertions sobre comportamento observável, não sobre implementação. Teste sem assertion
  relevante é teste vazio e não é aceito.
- Todo cenário positivo tem os negativos correspondentes.
- Cobertura definida por criticidade: isolamento, autorização, quota, idempotência e pagamentos
  exigem cobertura de ramos completa; não perseguir percentual global como meta.
- **Arquivo do repositório lido por teste é entrada declarada da tarefa.** Teste que lê um
  arquivo fora de `backend/` (Compose, Dockerfile, workflow, script de infraestrutura, documento
  publicado) usa `RepositoryFiles`, e o arquivo entra na chamada `readsRepositoryFiles(...)` da
  tarefa em `backend/build.gradle.kts`. O Gradle só reexecuta uma tarefa de teste quando uma
  entrada declarada muda, e o build cache reaproveita o resultado pela mesma regra: arquivo lido
  sem declaração pode mudar com a tarefa em `UP-TO-DATE` ou `FROM-CACHE`, e o teste que o lê
  deixa de rodar sem falhar. `RepositoryFiles` recusa caminho não declarado
  (`RepositoryFilesTest`). Ler esses arquivos direto com `java.nio.file` contorna a recusa e não
  é aceito em revisão.

## 14. Documentação dos testes

O nome do teste descreve o comportamento; o comentário explica o que o nome não consegue dizer
(regra geral em `guidelines_java.md`, seção 8).

- **Classe de teste**: Javadoc com a garantia que a suíte prova, o que ela sobe (contexto,
  containers, stubs) e o que deliberadamente não sobe.
- **Cenário crítico** (isolamento, autorização, concorrência, idempotência, privilégios de
  banco, pagamentos): comentário acima do método dizendo qual invariante é provada, qual ataque
  ou falha o cenário reproduz e **por que o teste falharia** se a proteção fosse removida.
- **Arranjo não óbvio**: pool de uma conexão, barreira de concorrência, relógio fixo, conexão
  com outra role, dado criado fora do Liquibase. O motivo fica acima do arranjo, porque é o
  primeiro trecho que alguém simplificaria por engano.
- **Assertion negativa**: quando o teste afirma ausência (nenhuma linha, nenhum cabeçalho,
  nenhum campo), o comentário diz o que a presença significaria.
- **Fixtures e classes de suporte**: Javadoc com o propósito e o limite de uso (por exemplo,
  "nunca usada pelo código de produção").
- Teste trivial com nome suficiente não recebe comentário.

## 15. Checklist rápido

- [ ] Rodei os testes e li o resultado? Contagens reais no relatório?
- [ ] O teste de banco conecta como role de runtime em PostgreSQL real?
- [ ] Há cenário negativo e, se aplicável, concorrente?
- [ ] Cenários críticos e arranjos não óbvios comentados conforme a seção 14?
- [ ] Tabela nova entrou na suíte adversarial de RLS?
- [ ] Nenhum sleep, nenhuma dependência de ordem, nenhuma chamada externa?
- [ ] Arquivo do repositório lido por teste passa por `RepositoryFiles` e está declarado na
      tarefa?
- [ ] O que não rodou está listado como pendente?
