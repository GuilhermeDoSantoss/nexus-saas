# Diretrizes de Spring Boot

Como usar Spring Boot 4.1.x neste projeto sem deixar o framework invadir domínio e aplicação.

## Quando consultar

Antes de criar configuração Spring, beans, controllers, filtros, segurança HTTP, propriedades
ou qualquer coisa em `adapter/` e `bootstrap/`.

## 1. Baseline verificada

Spring Boot 4.1.x gerencia (verificado em 2026-12-20 no BOM publicado): Spring Framework 7.0.x,
Spring Security 7.1.x, Tomcat 11.0.x, Jackson 3.1.x (o BOM do Jackson 2.21 também é
gerenciado), HikariCP 7.0.2, Liquibase 5.0.x, PostgreSQL JDBC 42.7.x, JUnit Jupiter 6.0.3,
Mockito 5.23.0, AssertJ 3.27.7, Testcontainers 2.0.5.

- Versões vêm do BOM do Spring Boot; só declarar versão própria no `libs.versions.toml` para o
  que o BOM não gerencia (springdoc, ArchUnit, plugins).
- **Majors novos mudam nomes de pacotes, starters e propriedades.** Não escrever de memória
  nomes de starter, anotação de teste, propriedade ou pacote do Jackson: confirmar na
  documentação da versão em uso antes de afirmar, e registrar o que foi confirmado em
  `docs/architecture/STACK.md`.
- Servidor embutido: Tomcat. Undertow é proibido. Stack web: Spring MVC (servlet), sem WebFlux.

## 2. Onde o Spring pode aparecer

| Local | Spring permitido? |
|---|---|
| `domain/**` | Não |
| `application/**` | Não (nem `@Service`, `@Transactional`, `@Component`, `@Autowired`) |
| `adapter/**` | Sim |
| `bootstrap/**` | Sim |
| `shared/application` (portas) | Não — a implementação Spring fica em adapter/bootstrap |

Composição:

```java
@Configuration
class ProjectsUseCaseConfiguration {
  @Bean
  CreateProjectUseCase createProjectUseCase(
      TenantTransactionRunner transactions,
      ProjectRepository projects,
      ReserveProjectSlotUseCase reserveProjectSlot,
      RecordAuditEventUseCase recordAuditEvent,
      Clock clock) {
    return new DefaultCreateProjectUseCase(
        transactions, projects, reserveProjectSlot, recordAuditEvent, clock);
  }
}
```

- Injeção **sempre por construtor**; sem injeção em campo.
- Sem component scan cruzando módulos para "achar" beans de outro módulo: dependência entre
  módulos é declarada por tipo de use case no construtor.
- Um `Clock` bean único (`Clock.systemUTC()`), substituível em teste.

## 3. Transações

- `@Transactional` **não é usado**: nem em `application`, nem em controller, nem em repositório.
  A fronteira transacional é a porta `TenantTransactionRunner` (`shared.application.port`),
  implementada por `JdbcTenantTransactionRunner` com `TransactionTemplate`.
- Operações da porta: `execute(context, work)` (leitura e escrita), `read(context, work)`
  (somente leitura) e `run(context, work)` (sem retorno). O `work` roda inteiro dentro da
  transação; o que ele devolve precisa estar materializado (lista, record), nunca um cursor.
- A implementação executa `select set_config('app.tenant_id', ?, true)` como **primeiro
  comando** da transação, na mesma conexão. Ver `guidelines_database.md`.
- **Uma única fábrica de conexões.** O adapter exige, na construção, que o gerenciador de
  transações seja o do `DataSource` injetado; com outro gerenciador, a aplicação não sobe. Um
  segundo `DataSource` para dados de tenant exige ADR.
- **Só o adapter da porta demarca transação.** Nenhuma outra classe fora de `bootstrap` depende
  de `org.springframework.transaction` ou de `jakarta.transaction` (regra ArchUnit). Sem
  `REQUIRES_NEW`: trabalho que precisa sobreviver ao rollback do chamador é outra transação,
  aberta depois que a primeira terminou.
- Chamada aninhada: participa da transação aberta se o tenant for o mesmo; qualquer outra
  combinação lança `TenantTransactionViolationException` e marca a transação inteira para
  rollback (detalhes em `docs/architecture/TENANT_TRANSACTION_CONTEXT.md`).
- Nenhuma chamada HTTP externa, publicação em fila ou I/O lento dentro do `work`.
- Open-in-view não se aplica (sem JPA); não introduzir nada equivalente.

## 4. Persistência com `JdbcClient`

```java
List<Project> page =
    jdbcClient
        .sql(
            """
            select id, name, status, version, created_at
              from projects
             where (created_at, id) < (:createdAt, :id)
             order by created_at desc, id desc
             limit :limit
            """)
        .param("createdAt", cursor.createdAt())
        .param("id", cursor.id())
        .param("limit", limit)
        .query(PROJECT_ROW_MAPPER)
        .list();
```

- Sempre parâmetros nomeados. Concatenar valor em SQL é BLOCKER. Identificadores dinâmicos
  (coluna de ordenação) só por allowlist fechada em código.
- SQL em text block, colunas explícitas (sem `select *`).
- `RowMapper` explícito e privado do adapter; não mapear por reflexão.
- Não filtrar `tenant_id` "só na aplicação": o RLS é a barreira; a query pode incluir o filtro
  para usar índice, mas nunca **depende** dele para isolar.
- Sem Spring Data JPA, sem Hibernate ORM, sem `EntityManager`.

## 5. Controllers e validação

- Interface `*API` com anotações OpenAPI + mapeamentos; `*Controller` implementa. Ver
  `guidelines_backend.md` para o roteiro de cinco passos.
- Bean Validation nos records `*Request` (`@NotBlank`, `@Size`, `@Pattern`). Validação de
  formato fica no transporte; invariante de negócio fica no domínio — não duplicar.
- Não expor aggregate como corpo HTTP. Sempre `*Response`.
- Serialização: configurar um único `ObjectMapper`/JSON mapper da aplicação (datas ISO-8601 em
  UTC, propriedades desconhecidas rejeitadas em entrada de escrita). API exata do Jackson 3:
  confirmar na documentação da versão em uso.
- Erros: um `@RestControllerAdvice` em `bootstrap` (`GlobalProblemHandler`), produzindo
  `ProblemDetail` (RFC 9457) com `code`, `correlationId`, `details`. Tratar explicitamente
  validação, JSON malformado, método não suportado, `If-Match` ausente/divergente, acesso negado
  e exceção inesperada (esta sem detalhe interno).
  - Ele **substitui** o handler que o Boot registraria com `spring.mvc.problemdetails.enabled`;
    a propriedade não é usada. Os textos do framework nunca entram na resposta: `title`, `detail`
    e `code` vêm do catálogo fixo (`PlatformError`).
  - Falhas anteriores aos controllers seguem o mesmo contrato, por três pontes para o handler
    global: o entry point e o access denied handler do Spring Security
    (`ProblemAuthenticationEntryPoint`, `ProblemAccessDeniedHandler`), o
    `ProblemTranslationFilter` para exceção lançada por qualquer filtro, e o
    `ContainerErrorController` para o que o container informa por `sendError`. Uma cadeia de
    segurança nova precisa configurar as duas primeiras, ou volta a responder corpo vazio.
  - Não usar `BearerTokenAuthenticationEntryPoint` nem `BearerTokenAccessDeniedHandler`: o desafio
    deles explica por que o token foi recusado e reflete o cabeçalho `Host`. Os desafios são os
    valores fixos de `BearerChallenge`.
  - Filtro novo que possa falhar fica **depois** do `ProblemTranslationFilter`
    (`HIGHEST_PRECEDENCE + 2`); antes dele, a exceção vai para o log do container sem correlation
    id.
  - Status `5xx` atribuído pelo framework não é rebaixado para `4xx`. Exceção do container para
    entrada indecodificável (`InvalidParameterException`) é `400`, nunca `500`.
  - Dependência indisponível (banco, chaves do provedor de identidade) é `503`, não `401` nem
    `500`: o cliente deve tentar de novo, e não descartar um token válido.

## 6. Segurança HTTP

`SecurityFilterChain` separadas, ordenadas e com `securityMatcher` explícito. O inventário
vigente, com ordem, matcher e revisão de CSRF de cada uma, é
[`docs/security/HTTP_SECURITY_CHAINS.md`](../docs/security/HTTP_SECURITY_CHAINS.md); a tabela abaixo
é o desenho, e uma cadeia nova entra nos dois lugares.

| Cadeia | Matcher | Mecanismo |
|---|---|---|
| Actuator | `/actuator/**` | Só as sondas de saúde (`GET`), públicas; qualquer outro endereço é negado. Sem sessão |
| Integração M2M | `/api/v1/**` | OAuth2 Resource Server (JWT), stateless, sem sessão, sem CSRF |
| BFF | `/app/**` e os endereços do login | OAuth2 Login (Authorization Code + PKCE), sessão, CSRF |
| Páginas da interface | `/`, `/home`, `/assets/**` (catálogo `StaticPage`) | Públicas, só `GET` e `HEAD`, sem sessão e sem credencial; CSP de documento |
| Notificações do provedor de pagamentos (`PAY-05`) | Só `POST /webhooks/payments/pagbank`; o resto de `/webhooks` é negado pela última cadeia | Sem sessão; a única operação é dispensada da conferência de CSRF, e o filtro continua na cadeia; autenticidade validada no endpoint, pelo mecanismo oficial do provedor |
| Demais rotas | tudo o que nenhuma cadeia acima reivindica | Negadas: `401` em Problem Details, ou como página para quem abriu o endereço no navegador ([catálogo de erros](../docs/api/ERROR_CATALOG.md), seção 1) |

Regras:

- Deny-by-default: `anyRequest().authenticated()` (ou `denyAll()` na cadeia das notificações, para
  rotas não listadas). Liberar rota pública exige justificativa no PR.
- BFF: cookie de sessão `HttpOnly`, `SameSite=Lax`, `Secure` em HTTPS; troca do ID de sessão no
  login (proteção contra session fixation); logout que invalida a sessão e encerra a sessão no
  Keycloak (RP-initiated logout); timeout de sessão configurado.
- CSRF habilitado em todas as mutações do BFF, com token legível pelo JavaScript **somente**
  para devolvê-lo em header. Nenhum token OAuth chega ao browser.
- Resource Server: validar assinatura, `exp`, `iss`, `aud` (validador explícito de audience —
  não é padrão) e scopes por rota. O service principal precisa de vínculo autorizado com o
  tenant da rota.
- Exceção de `Secure`/HTTPS em desenvolvimento local: somente por profile `dev`, explícita e
  documentada. Nunca por valor default.
- Headers: CSP, `X-Content-Type-Options`, `Referrer-Policy`, `frame-ancestors 'none'`,
  HSTS em HTTPS. A CSP é estrita em todas as rotas; a exceção do checkout é uma política
  separada, aplicada só àquela rota, sem curinga nem `unsafe-*` (`GOV-20`).
- CORS desabilitado (frontend same-origin). Habilitar exige ADR.
- Autorização de negócio **não** fica em `@PreAuthorize` espalhado: fica no use case, usando a
  matriz RBAC central do módulo `access`. Anotações de segurança de método só para regras
  puramente técnicas (ex.: scope da rota M2M).

## 7. Configuração e propriedades

- `application.yaml` com defaults seguros; variações por profile: `dev` (execução local) e
  `integration` (testes de integração) existem hoje; `worker` (P1) entra com o processamento
  assíncrono.
- `@ConfigurationProperties` tipado, validado (`@Validated`) e imutável (record) para cada
  grupo de configuração; proibido `@Value` espalhado.
- Secrets **somente** por variável de ambiente; `.env.example` sem valores reais. Nenhum secret
  em YAML versionado, log, mensagem de erro ou Actuator.
- A aplicação tem um único `DataSource`, o de runtime (role sem `BYPASSRLS`, sem propriedade de
  tabela). As migrations (Liquibase) rodam em processo separado, o job de migrations
  (`DatabaseMigrationJob`, `GOV-36`, [ADR-018](../docs/adr/ADR-018-separate-migration-job.md)),
  com conexão própria e a credencial de migrations; `spring.liquibase.enabled=false`. A aplicação
  em runtime nunca recebe nem usa a credencial de migrations e recusa iniciar sobre um schema
  atrasado em relação ao seu changelog (`SchemaCurrencyCheck`).
- HikariCP: pool pequeno e explícito (a máquina de referência tem 4 GB), `connectionTimeout`
  curto, `maxLifetime` menor que o timeout do banco. Não configurar `connectionInitSql` para
  contexto de tenant.
- Preço e período do PRO vêm de configuração/catálogo do backend, nunca do request.

## 8. Actuator e observabilidade

- Expor publicamente apenas `health` (sem detalhes) e `info`. Demais endpoints em porta de
  gestão separada ou restritos por rede.
- Liveness e readiness separados; readiness inclui banco.
- `env`, `heapdump`, `beans`, `configprops` não são expostos.
- Ver `guidelines_observability.md` para métricas, logs e tracing.

## 9. Clientes HTTP externos

- Um cliente por provedor, encapsulado no adapter `*Gateway`, com timeouts de conexão e
  leitura explícitos, sem retry automático em operação não idempotente.
- Erro e timeout viram resultado tipado da porta (ex.: "desconhecido"), não exceção genérica
  propagada ao controller.
- Nunca logar corpo de request/response de provedor de pagamento.

## 10. Testes Spring

- Contexto Spring só em teste que precisa dele. Use case e domínio são testados sem Spring.
- Anotações compostas e o que cada uma sobe: `guidelines_testing.md`.
- Nomes de anotações de slice e de substituição de beans mudaram entre majors: confirmar na
  documentação da versão em uso.

## 11. Checklist rápido

- [ ] Nenhuma anotação Spring em `domain`/`application`?
- [ ] Beans de use case criados em `adapter/config` por construtor?
- [ ] SQL parametrizado, colunas explícitas?
- [ ] Rota nova coberta pela cadeia de segurança correta e negada por padrão?
- [ ] CSRF ativo na mutação do BFF? Audience validada no M2M?
- [ ] Propriedade nova tipada, validada e sem secret versionado?
- [ ] Nenhum endpoint sensível do Actuator exposto?
