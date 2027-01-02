# Stack e compatibilidade

> **Summary (EN):** Version baseline and compatibility evidence for Nexus SaaS. Sections 1–6
> record what was checked against public registries on 2026-12-20; section 7 records what was
> actually built, tested and run on the same date for the backend foundation. The frontend
> toolchain of section 2.3 was installed, built and tested on 2026-12-27 (`WEB-01`). Redis,
> RabbitMQ and the payment provider remain documentary only.

Status: **baseline do backend confirmada por build, testes e execução em containers em
2026-12-20** (seção 7). **Frontend instalado, construído e testado em 2026-12-27** (seção 2.3,
`WEB-01`). Redis e RabbitMQ continuam em verificação apenas documental. O pipeline de CI e o CodeQL têm execuções conferidas no GitHub por disparo
manual, por Pull Request e por push em `main` (seção 7.7 e checklist).

## 1. Método e limites da verificação

| Fonte consultada | Como | Resultado |
|---|---|---|
| Maven Central (`repo1.maven.org`) | `maven-metadata.xml`, POMs e cabeçalho `Last-Modified` | Versões e datas de publicação |
| BOM `spring-boot-dependencies` 4.1.3 e 4.1.4 | Leitura das propriedades `*.version` | Versões gerenciadas |
| Código-fonte do Spring Boot, tag `v4.1.3` | `system-requirements.adoc` | Requisitos de Java, Gradle e servlet container |
| `services.gradle.org/versions` | API de versões | Linha 8.14.x e linha corrente |
| Gradle Plugin Portal | `maven-metadata.xml` dos plugins | Versões dos plugins |
| Registro npm | Metadados de pacotes e campo `engines` | Versões e Node mínimo |
| Docker Hub (`registry-1.docker.io`) | Listagem de tags | Tags existentes |
| Changelog do Spotless (GitHub) | `plugin-gradle/CHANGES.md` | Versão padrão do google-java-format |

Limites, declarados para não superestimar a evidência:

- `docs.spring.io`, `spring.io`, `keycloak.org`, `quay.io`, `downloads.gradle.org` e
  `dl-cdn.alpinelinux.org` **não são alcançáveis** pela rede desta sessão. Os requisitos do
  Spring Boot foram lidos do código-fonte da documentação na tag da release, não do site.
  `developer.pagbank.com.br` foi liberado depois, em ambiente dedicado, e a validação documental
  do contrato está no [ADR-007](../adr/ADR-007-payment-integration-strategy.md).
- Digests só foram coletados para as imagens efetivamente usadas (seção 7.3). As imagens P1 da
  seção 2.4 (Redis e RabbitMQ) continuam apenas com a tag verificada; as de observabilidade
  entraram em uso em 2026-12-26 (`OBS-03`), com digest no `versions.lock`.
- CVEs: analisados com Trivy apenas para o que existe (lockfiles do Gradle, Dockerfile e imagem do
  backend — seção 7.6). CodeQL só roda no GitHub: a análise executou com sucesso e publicou três
  alertas altos, todos sobre CSRF desabilitado por desenho (seção 7.7).

## 2. Baseline verificada

### 2.1 Backend e build

| Componente | Baseline do blueprint | Verificado em 2026-12-20 | Situação |
|---|---|---|---|
| Java | 21 LTS (Temurin) | Spring Boot 4.1.4 exige Java 17+ e é compatível até Java 27 (lido na tag `v4.1.4`) | Compatível |
| Spring Boot | 4.1.3 | 4.1.3 publicado em 2026-11-19; **4.1.4 publicado em 2026-12-17**; linha 4.2 em 4.2.1 | **Build usa 4.1.4**, patch aprovado em `GOV-02` ([ADR-000](../adr/ADR-000-version-baseline.md), seção "Atualização aplicada"); a linha 4.2 não foi adotada |
| Gradle Wrapper | 8.14.x | Boot 4.1.3 e 4.1.4 suportam "Gradle 8.x (8.14 or later) and 9.x"; último 8.14.x é **8.14.9** (2026-12-10); linha corrente 9.9.4 | Compatível |
| Servlet container | Tomcat 11 | Boot 4.1.3 → Tomcat 11.0.27; 4.1.4 → 11.0.30 | Compatível |
| Spring Framework | — | 7.0.11 (4.1.3) / 7.0.12 (4.1.4) | Gerenciado pelo BOM |
| Spring Security | — | 7.1.3 / 7.1.4 | Gerenciado pelo BOM |
| HikariCP | — | 7.0.2 | Gerenciado pelo BOM |
| Liquibase | — | 5.0.4 / 5.0.5 | Gerenciado pelo BOM; ver nota de licença (4.1) |
| Driver PostgreSQL | — | 42.7.14 / 42.7.15 | Gerenciado pelo BOM |
| Jackson | — | 3.1.8 / 3.1.9 (BOM do Jackson 2.21.x também gerenciado) | Atenção: Jackson 3 é o padrão do Boot 4 |
| Springdoc OpenAPI | 3.x | 3.2.0 é a última versão construída sobre Boot 4.1.x (parent 4.1.2); 3.2.1 e 3.3.0 usam parent 4.2.0 | **3.2.0, só nos testes** (`testImplementation`, `API-03`): gera o contrato versionado; com ele vêm `swagger-core` 2.2.55 e Jackson 2 (2.21.9), também só nos testes. Produção leva apenas `swagger-annotations-jakarta` 2.2.55, sem dependências; `ProductionClasspathTest` cobra |
| Spotless (plugin Gradle) | — | 8.12.0 (2026-11-21) | Fixado no catálogo; confirmado no build |
| google-java-format | — | 2.0.0 (2026-10-30) é o padrão do Spotless desde 8.11.0; 1.37.0 é a última 1.x | **2.0.0 fixado explicitamente**; confirmado no build (ver 4.3) |
| Plugin Spring Boot | — | Mesma versão do Spring Boot | — |
| `io.spring.dependency-management` | — | 1.1.7 | **Não usado**: o BOM é importado com `platform(...)` nativo do Gradle (seção 7.1) |
| CycloneDX (plugin Gradle) | — | `org.cyclonedx.bom` 3.6.1 | Fixado no catálogo; SBOM gerado no build e embutido no jar |

### 2.2 Testes

| Componente | Verificado | Observação |
|---|---|---|
| JUnit Jupiter | 6.0.3 (BOM) | Major novo em relação ao JUnit 5 |
| Mockito | 5.23.0 (BOM) | — |
| AssertJ | 3.27.7 (BOM) | — |
| Testcontainers | 2.0.5 (BOM) | Major 2 confirmado no build (`testcontainers-postgresql`, `org.testcontainers.postgresql.PostgreSQLContainer`) |
| ArchUnit | 1.5.1 (2026-09-25) | Não gerenciado pelo BOM. Usado como biblioteca (`archunit`), sem o engine JUnit 5 próprio; confirmado com JUnit 6 |
| Playwright | 1.66.1 no registro; **em uso: 1.63.0** (`@playwright/test`) | Node ≥ 20. A 1.63.0 é a versão cujo Chromium está disponível no ambiente em que a interface foi desenvolvida; a imagem oficial da mesma versão, fixada por digest, roda no pipeline. Subir a versão é mudança comum de `package.json`, lockfile e imagem |
| k6 | imagem `grafana/k6` 1.8.3 no registro; **em uso: 2.4.0** | Medição de carga (`VAL-02`), por digest no `versions.lock` |

### 2.3 Frontend

| Componente | Baseline | Verificado | Observação |
|---|---|---|---|
| Node | 22 LTS | Ambiente desta sessão: 22.23.5 | Em uso: 22.23.5 (`.nvmrc`, imagem `node:22.23.5-bookworm-slim` por digest). Ver restrição de versão mínima abaixo |
| Vite | 7 | 7.3.8 (2026-11-09); `engines`: `^20.19.0 \|\| >=22.12.0`; `latest` já é 8.4.4 | Em uso: 7.3.8. Vite 7 mantido conforme baseline |
| Bootstrap | 5.3 | 5.3.9 (2026-11-11) | Em uso: 5.3.9, com `@popperjs/core` 2.11.8 (menus e dicas de contexto) |
| ESLint | — | 10.17.0; `engines`: `^20.19.0 \|\| ^22.13.0 \|\| >=24` | Em uso: 10.17.0 |
| Stylelint | — | 18.2.0; `engines`: `^22.22.2 \|\| ^24.15.0 \|\| >=26` | Em uso: 18.3.0. Define o Node mínimo |
| html-validate | — | 11.29.0; `engines`: `^22.22.0 \|\| >=24.8.0` | Em uso: 11.30.0 |
| Vitest | — | 5.1.2; `engines`: `^22.12.0 \|\| ^24 \|\| >=26` | Em uso: 5.1.2, com jsdom 31.3.0. **Compatível com Vite 7.3.8**: 587 testes executados (`WEB-02`) |
| Prettier | — | — | Em uso: 3.10.3 (formatação de JavaScript, CSS, HTML e JSON) |
| Fonte Inter | — | — | Em uso: `@fontsource-variable/inter` 6.0.1 (SIL OFL 1.1), servida pela aplicação |
| Fonte Sora | — | — | Em uso: `@fontsource-variable/sora` 6.0.2 (SIL OFL 1.1), servida pela aplicação, em títulos, marca e números grandes |
| Ícones | — | — | Em uso: `lucide` 1.96.0 (ISC), importados um a um |
| QR Code do Pix | — | — | Em uso: `uqr` 0.1.3 (MIT), sem dependências; o desenho é feito na página (`WEB-09`) |
| Leitura do QR Code em teste | — | — | Em uso: `jsqr` 1.4.0 (Apache-2.0), só nos testes de navegador |
| Acessibilidade em teste | — | — | Em uso: `@axe-core/playwright` 4.14.1 |

O blueprint fixa **Node 22 LTS (≥ 22.12)**. As ferramentas de lint elevam o piso
prático para **22.22.2** (Stylelint 18), ainda dentro da linha 22: a máquina de desenvolvimento e
o CI usam Node 22 ≥ 22.22.2, fixado em `frontend/.nvmrc` e no campo `engines`
(`>=22.22.2 <23`).

**Instalado e executado em 2026-12-27 (`WEB-01`):** `npm ci` (lockfile versionado, versões exatas,
hash de integridade conferido por pacote), lint, 148 testes de módulos, build de produção e
testes de navegador, na sessão e dentro das imagens fixadas que o pipeline usa. `npm audit
--audit-level=high` sem achados; Trivy sobre `frontend/package-lock.json` sem achados HIGH ou
CRITICAL. As dependências de runtime (Bootstrap, Popper, Inter e Lucide desde o início; `uqr` desde o
`WEB-09`; Sora desde o refinamento visual) são as únicas que chegam ao navegador; todo o resto é
ferramenta de desenvolvimento. Versões em uso:
`versions.lock`, seções `[frontend-runtime]` e `[frontend-tooling]`. Como a interface é
construída e servida: [interface web](WEB_FRONTEND.md).

### 2.4 Infraestrutura (tags verificadas; digests das imagens em uso na seção 7.3)

| Componente | Baseline | Tag verificada | Observação |
|---|---|---|---|
| PostgreSQL | 17.x | `postgres:17.12-alpine` | Em uso. Linha 18 já existe (18.7); 17 mantido conforme baseline |
| Keycloak | 26.x | `keycloak/keycloak:26.8.4` (Docker Hub) | Em uso. O registro primário do projeto Keycloak é `quay.io`, inacessível nesta sessão; a imagem vem da organização `keycloak` no Docker Hub |
| Eclipse Temurin | 21 | `eclipse-temurin:21.0.13.1_2-jre-noble` | Em uso no runtime. A variante Alpine foi descartada por achados de segurança (seção 7.6) |
| Redis (P1) | 8.x | `redis:8.12.2-alpine` | — |
| RabbitMQ (P1) | 4.x | `rabbitmq:4.4.2-management-alpine` | — |
| OTel Collector | — | `otel/opentelemetry-collector-contrib:0.167.0` | Em uso, no profile `observability` |
| Prometheus | — | `prom/prometheus:v3.17.0` | Em uso, no profile `observability` |
| Grafana | — | `grafana/grafana:13.4.0` | Em uso: **12.4.18**, no profile `observability` (seção 7.6, item 4) |
| Tempo | — | `grafana/tempo:2.10.11` | Em uso, no profile `observability` |
| Loki | — | `grafana/loki:3.7.11` | Em uso, no profile `observability` |

## 3. Ambiente em que a verificação foi feita

| Item | Valor |
|---|---|
| Data | 2026-12-20 |
| Sistema | Linux 6.18 (container efêmero de sessão remota), 4 vCPU, 16 GB RAM |
| Java | OpenJDK 21.0.13.1 |
| Node / npm | 22.23.5 / 10.9.9 |
| Docker / Compose | Engine 29.9.3 e Compose 5.7.1 (daemon iniciado manualmente para a seção 7) |

Este ambiente **não representa** a máquina de desenvolvimento de 4 GB. O conjunto core do Compose
foi executado aqui com os mesmos limites de memória por container que valem no notebook (seção
7.5), mas o consumo total com sistema operacional, IDE e navegador abertos só pode ser medido na
máquina alvo (`FND-10`).

## 4. Pontos de atenção encontrados

### 4.1 Licença do Liquibase 5

O Boot 4.1.x gerencia o Liquibase 5.0.x. A partir da 5.0, a edição Community passou a ser
distribuída sob **Functional Source License (FSL-1.1-ALv2)**, que não é uma licença open source
segundo a OSI e converte para Apache 2.0 após dois anos
([anúncio](https://www.liquibase.com/blog/liquibase-community-for-the-future-fsl),
[release notes 5.0](https://docs.liquibase.com/community/release-notes/5-0)). O uso interno em
uma aplicação como o Nexus não se enquadra na restrição de "uso concorrente", mas a mudança
deve ser conhecida e registrada. O texto da licença não foi lido nesta verificação: a conclusão
vem do material do fornecedor. Alternativa caso a licença seja inaceitável: Flyway (exigiria ADR,
pois o blueprint determina Liquibase).

### 4.2 Springdoc acompanha a minor do Spring Boot

As versões 3.2.1+ do springdoc foram construídas contra o Boot 4.2.0. Com Boot 4.1.x, usar 3.2.0.
A atualização do Boot para 4.2 arrastaria o springdoc para 3.3.x.

### 4.3 google-java-format 2.0.0

Major publicado há menos de dois meses e já padrão do Spotless 8.11+. Como o formatador reescreve
todo o código, a versão deve ser fixada explicitamente no catálogo (não herdar o padrão do
plugin) para que upgrades do Spotless não reformatem o repositório por acidente.

### 4.4 Jackson 3

O Boot 4 usa Jackson 3 por padrão. Bibliotecas de terceiros que ainda dependam de Jackson 2 podem
coexistir (o BOM gerencia ambos), mas a serialização dos DTOs de transporte deve ser testada
explicitamente. O `jsonb` de auditoria, previsto no início, não existe: a trilha usa colunas tipadas
([auditoria](AUDIT.md)).

### 4.5 Testcontainers 2 e JUnit 6

Dois majors recentes na base de testes. Risco: exemplos e bibliotecas auxiliares (incluindo
ArchUnit JUnit 5 engine) escritos para as versões anteriores. **Validado no build**: 93 testes
executam com JUnit 6.0.3, Testcontainers 2.0.5 e ArchUnit 1.5.1 (este usado como biblioteca, com
`ClassFileImporter`, sem o engine `archunit-junit5`).

### 4.6 Contrato do PagBank: validado em documentação, não em sandbox

A documentação oficial foi lida em 2026-12-20 e reconferida em 2026-12-29; o resultado, com 31
referências e a lista do que é evidência parcial, está no [ADR-007](../adr/ADR-007-payment-integration-strategy.md). Nenhuma
chamada à API foi feita: não há credencial de sandbox configurada e nenhuma dependência de
pagamento no build. A integração **não está homologada** (`PAY-00` no checklist).

### 4.7 Desafio padrão do Spring Security 7.1 não é usado

O entry point padrão do resource server responde `WWW-Authenticate: Bearer
resource_metadata="…/.well-known/oauth-protected-resource"` (RFC 9728), com a URL montada a partir
do cabeçalho `Host` da requisição, e, para token recusado, copia a mensagem do decodificador para
`error_description` ("Signed JWT rejected: Invalid signature"). Observado em runtime em
2026-12-20. O primeiro anuncia um documento que a aplicação não publica e reflete entrada do
chamador; o segundo diz ao atacante qual verificação falhou.

A aplicação emite desafios fixos (`BearerChallenge`; tabela no
[catálogo de erros](../api/ERROR_CATALOG.md), seção 3). Publicar os metadados da RFC 9728, com URL
de configuração, é decisão aberta (`SEC-05`).

### 4.8 Filtro de CSRF cria sessão mesmo com política stateless

Observado em teste de integração: com CSRF habilitado, um `POST` anônimo recebia `Set-Cookie:
JSESSIONID`, apesar de `SessionCreationPolicy.STATELESS`. Por isso o CSRF está desabilitado nas
três cadeias stateless, e um teste impede a criação de sessão nelas. A das notificações do provedor mantém o
filtro porque só atende a operação que ele dispensa. A cadeia do BFF (`IAM-02`),
a única que autentica por cookie, tem CSRF habilitado ([cadeias HTTP](../security/HTTP_SECURITY_CHAINS.md)).

### 4.9 O pgjdbc não sinaliza o `COMMIT` de uma transação abortada

Quando um comando falha dentro de uma transação, o PostgreSQL passa a recusar os comandos
seguintes e responde ao `COMMIT` com um rollback. O pgjdbc 42.7.14 devolve o controle sem
exceção nesse caso, e a versão não oferece propriedade de conexão para mudar o comportamento
(conferido no jar resolvido: não existe `raiseExceptionOnSilentRollback`). Consequência
reproduzida em teste: um `catch` que engole a falha de um comando fazia a chamada transacional
retornar com sucesso sem nada persistido.

O adapter de transação (`JdbcTenantTransactionRunner`) confere, antes de devolver o controle ao
gerenciador de transações, o estado que o driver já mantém em memória
(`BaseConnection.getTransactionState()`), sem ida ao banco, e lança `UnexpectedRollbackException`
se a transação estiver abortada. Por isso o driver deixou de ser `runtimeOnly` e passou a
`implementation`: é a única classe de produção que importa `org.postgresql`. Como o driver agora
está no classpath de compilação, a regra de arquitetura que confina JDBC aos adapters de
persistência passou a cobrir também `org.postgresql`, com violação deliberada nos fixtures.

- **Custo aceito:** acoplamento a uma API interna do driver (`org.postgresql.core`). Uma troca
  de driver ou de pool que não exponha a conexão do PostgreSQL faz o adapter falhar na primeira
  transação com `IllegalStateException`, sem persistir nada, em vez de rodar sem a conferência
  (`aConnectionThatHidesTheDriverFailsTheTransactionInsteadOfSkippingTheCheck`).
- **Alternativas descartadas:** `select 1` antes de cada `COMMIT` (uma ida ao banco por
  transação) e `autosave=always` no driver (um savepoint por comando, e esconderia a falha em vez
  de reportá-la).
- **Revisar em toda atualização do driver:** se uma versão futura passar a sinalizar o rollback
  silencioso, a conferência vira redundância e pode ser removida com os testes verdes.

### 4.10 O decoder JWT padrão não limita a busca de chaves

O decoder que o Spring Boot 4.1.3 monta a partir de `jwk-set-uri` (Spring Security 7.1.3, Nimbus
JOSE + JWT 10.9.1) cria a fonte de chaves com `rateLimited(false)` e `refreshAheadCache(false)` e
usa um cliente HTTP de 30 s; nenhuma propriedade muda isso (conferido no bytecode das versões
resolvidas). Cada `kid` desconhecido gerava uma busca, e o corpo de erro do provedor ia para o
log. A aplicação define o próprio `JwtDecoder` (`IdentityProviderKeyConfiguration`), com
`BoundedKeySetSource` e os limites de `nexus.security.identity-provider-keys` (`SEC-06`). Ao
atualizar o Spring Security, confira se o decoder padrão passou a oferecer limites equivalentes
antes de remover a substituição.

## 5. `versions.lock`

O arquivo [`versions.lock`](../../versions.lock), na raiz, lista em formato legível a baseline
selecionada: plataforma, plugins, imagens com digest e ações do GitHub com SHA. Ele **não
substitui** os lockfiles nativos, que são a fonte que o build realmente impõe:

| Arquivo | O que trava | Como é imposto |
|---|---|---|
| `backend/gradle.lockfile` | Todas as dependências, diretas e transitivas, de todas as configurações do módulo | `LockMode.STRICT`: resolução diferente falha o build |
| `backend/buildscript-gradle.lockfile` | Classpath dos plugins | Idem |
| `settings-gradle.lockfile` | Classpath do `settings` | Idem |
| `gradle/wrapper/gradle-wrapper.properties` | Distribuição do Gradle e seu SHA-256 | O wrapper recusa um download com checksum diferente |
| `Dockerfile`, `compose.yaml`, `.github/workflows/*.yml` | Imagens por tag e digest; ações por SHA | `InfrastructureImagePinningTest` (falha de build) |

Um teste (`InfrastructureImagePinningTest`) falha se o `versions.lock` e os arquivos acima
divergirem nas imagens. O `frontend/package-lock.json` fixa as dependências da interface
(`npm ci` recusa um lockfile que não bate com o `package.json`); as versões declaradas estão nas
seções `[frontend-runtime]` e `[frontend-tooling]` do `versions.lock`, e as duas imagens do job do
frontend (`frontend-build`, `playwright`) entram na mesma conferência de digests.

## 6. Comandos executados nesta verificação

Consultas HTTP somente leitura (`curl`) aos registros listados na seção 1. Exemplos
representativos:

```bash
curl -s https://repo1.maven.org/maven2/org/springframework/boot/spring-boot/maven-metadata.xml
curl -sI https://repo1.maven.org/maven2/org/springframework/boot/spring-boot/4.1.3/spring-boot-4.1.3.pom
curl -s https://repo1.maven.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.3/spring-boot-dependencies-4.1.3.pom
curl -s https://raw.githubusercontent.com/spring-projects/spring-boot/v4.1.3/documentation/spring-boot-docs/src/docs/antora/modules/ROOT/pages/system-requirements.adoc
curl -s https://services.gradle.org/versions/all
curl -s https://registry.npmjs.org/vite
```

## 7. Fundação executável do backend: o que foi construído e executado

Tudo nesta seção foi executado em 2026-12-20 no ambiente da seção 3. Comandos e saídas completas
estão no registro de testes do [checklist](../PROJECT_CHECKLIST.md).

### 7.1 Decisões de build

| Decisão | Alternativa descartada | Motivo |
|---|---|---|
| Raiz Gradle na raiz do repositório, com um único projeto `backend` | Build dentro de `backend/` | O wrapper, o catálogo e os lockfiles ficam onde o CI e o Dockerfile os procuram; um segundo projeto (worker P1) entra sem mover arquivos |
| BOM do Spring Boot importado com `platform(...)` | Plugin `io.spring.dependency-management` | Mecanismo nativo do Gradle, compatível com dependency locking em modo estrito e um plugin a menos no classpath |
| Dependency locking `STRICT` em todas as configurações, incluindo o classpath dos plugins | Lock só de `runtimeClasspath` | Um plugin de build também executa código; deriva silenciosa nele é risco de supply chain |
| `test` (unitário + arquitetura, sem Docker) separado de `integrationTest` (tag `integration`, Testcontainers); `check` executa os dois | Uma única task | O ciclo rápido roda no notebook de 4 GB sem subir containers; o gate completo é o mesmo comando do CI |
| SBOM CycloneDX gerado pelo build e embutido no jar | Gerar só no CI | O artefato carrega a própria lista de componentes; o CI publica o mesmo arquivo |
| Bean Validation (`spring-boot-starter-validation`, Hibernate Validator 9.1.6, a implementação de referência de Jakarta Validation, não o ORM) entrou com o primeiro corpo validado (`ORG-02`); Springdoc entrou com o `API-03`, só no classpath de testes (produção leva só as anotações); OAuth2 Client entrou com o BFF (`IAM-02`) | Declarar toda a stack do blueprint já | "Nenhuma dependência sem uso concreto": cada uma entra com a capacidade que a usa (primeiro contrato REST, `API-03`) |

### 7.2 Versões resolvidas (de `backend/gradle.lockfile`)

| Componente | Versão no build (Boot 4.1.4) | Antes (Boot 4.1.3) |
|---|---|---|
| Spring Boot | 4.1.4 | 4.1.3 |
| Spring Framework | 7.0.12 | 7.0.11 |
| Spring Security | 7.1.4 | 7.1.3 |
| Tomcat (embed) | 11.0.30 | 11.0.27 |
| HikariCP | 7.0.2 | 7.0.2 |
| Liquibase | 5.0.5 | 5.0.4 |
| Driver PostgreSQL | 42.7.15 | 42.7.14 |
| Jackson (databind) | 3.1.9 | 3.1.8 |
| Micrometer | 1.17.4 | 1.17.3 |
| Nimbus JOSE + JWT | 10.9.1 | — |
| JUnit Jupiter / Mockito / AssertJ | 6.0.3 / 5.23.0 / 3.27.7 | — |
| Testcontainers | 2.0.5 | — |
| ArchUnit | 1.5.1 | — |
| Gradle | 8.14.9 | — |
| Spotless / google-java-format | 8.12.0 / 2.0.0 | — |
| CycloneDX (plugin) | 3.6.1 | — |

**Comparação com 4.1.4:** com o catálogo alterado temporariamente para 4.1.4 e os lockfiles
regenerados, `./gradlew clean check --no-build-cache` terminou com `BUILD SUCCESSFUL` e os 80
testes que a suíte tinha naquele momento, 0 falhas (hoje são 93; os acrescentados depois cobrem pinagem de
imagens e ações, duas regras de arquitetura e privilégios de banco). O catálogo e os lockfiles foram restaurados para 4.1.3 e conferidos por
SHA-256. Depois da aprovação de `GOV-02`, o build passou a 4.1.4 com imagem, Compose, migrations,
smoke e scanners executados ([ADR-000](../adr/ADR-000-version-baseline.md), seção "Atualização
aplicada").

**JDK:** o build local usou o OpenJDK 21.0.13.1 da distribuição Ubuntu. Temurin é imposto no CI
(`actions/setup-java`, `distribution: temurin`) e nas imagens (`eclipse-temurin`,
`gradle:…-jdk21`). O artefato executado em container foi compilado e executado com Temurin.

**Distribuição do Gradle:** `downloads.gradle.org` não é alcançável daqui. O SHA-256 do
`gradle-8.14.9-bin.zip` (`a74b0d61…c74cb8ff`) foi calculado a partir do espelho oficial
`gradle/gradle-distributions` no GitHub e gravado em `distributionSha256Sum`; depois o próprio
wrapper baixou a distribuição de `services.gradle.org` e a aceitou com esse checksum. Conferir
contra a página oficial de checksums continua recomendado em uma rede sem restrição.

### 7.3 Imagens em uso (tag + digest do índice multi-arquitetura)

| Uso | Referência |
|---|---|
| Banco (Compose e Testcontainers) | `postgres:17.12-alpine@sha256:84962f84a57fd2e6333de040999ad81cb6497e10bbf428579955fec06c5db325` |
| Identity provider | `keycloak/keycloak:26.8.4@sha256:d6fa62cdbf02f731d58ecc23d26dc90d3696a7bd839d6452189ad19b454bb165` |
| Runtime da aplicação | `eclipse-temurin:21.0.13.1_2-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25` |
| Etapa de build da imagem | `gradle:8.14.9-jdk21-alpine@sha256:86055155d352a434da0de8dd7705536fc7c56a27929a11ffbf70f257f1a3af61` |
| Scanner de segredos (CI) | `zricethezav/gitleaks:v8.30.1@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f` |
| Scanner de vulnerabilidades (CI) | `aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36` |
| Builder da imagem (CI, BuildKit) | `moby/buildkit:v0.35.2@sha256:806a47f64ca083ba5729962932a9a5221cce2caf09948e20e671161835091f0c` |

Entraram depois, com a capacidade que as usa: as imagens do frontend (`node`, `playwright`,
`WEB-01`), do k6 (`VAL-02`) e do profile `observability` (`OBS-03`). A lista completa, com os digests
em vigor, é a seção `[images]` do [`versions.lock`](../../versions.lock).

O Testcontainers baixa ainda `testcontainers/ryuk:0.14.0`, escolhido pela biblioteca e não fixado
por digest pelo projeto (limitação aceita: imagem auxiliar de teste, nunca implantada).

### 7.4 Ações do GitHub (fixadas por SHA de commit)

| Ação | Versão | SHA |
|---|---|---|
| `actions/checkout` | v7.0.1 | `3d3c42e5aac5ba805825da76410c181273ba90b1` |
| `actions/setup-java` | v6.3.0 | `d1374f8ac74474200d16ef8ecee22c7ae7a51880` |
| `gradle/actions/setup-gradle` | v6.5.0 | `e8fca55a592a1b6a1217db26eec54c8faaf5aceb` |
| `actions/upload-artifact` | v7.0.2 | `cf430e030ddbb5b0abf93d22962f4752f3646cd9` |
| `github/codeql-action` | v4.39.7 | `536ab0cf61cdc964bbc218ac93b5274e7c297b2c` |
| `docker/setup-buildx-action` | v4.4.1 | `f87e5991a6d7451dcb8d9637bfbc97413f497069` |
| `docker/build-push-action` | v7.4.0 | `c3c9e263c25d99ce0380d002d59b67737d91b0dc` |
| `actions/download-artifact` | v8.0.2 | `9000827ccba6bdab643e8b6fd33ac0654aef8333` |

### 7.5 Execução em containers (conjunto core do Compose)

| Container | Limite | Uso medido em repouso | Observação |
|---|---|---|---|
| `app` | 512 MiB | 197–205 MiB (38–40%) | Usuário `10001:10001`, filesystem somente leitura, sem capabilities |
| `postgres` | 384 MiB | 32 MiB (8%) | Roles criadas pelo script de `infra/postgres/init/` |
| `keycloak` | 768 MiB | 563–629 MiB (73–82%) | `start-dev` com banco em memória; **margem pequena** — ver riscos no checklist |
| `migrate` | 384 MiB | Não medido | Job de migrations (`GOV-36`, [ADR-018](../adr/ADR-018-separate-migration-job.md)): mesma imagem do `app`, outro ponto de entrada; aplica o changelog e termina antes de o `app` iniciar, então não está em execução em repouso |

Soma dos limites dos três serviços que ficam em execução: 1.664 MiB. O `migrate` nunca roda junto
com o `app` (que só inicia depois que o job termina com sucesso), então o maior conjunto simultâneo
de limites continua sendo esse. Imagem do backend: 492 MB (base Ubuntu 403 MB). Medições em repouso,
logo após a subida, sem carga; não são benchmark.

**Profile `observability` (`OBS-03`)**, opcional, medido em 2026-12-26 neste ambiente, com a pilha
inteira em execução depois dos laboratórios (não é a medição no notebook de 4 GB, `FND-10`):

| Container | Imagem | Limite | Uso medido |
|---|---|---|---|
| `otel-collector` | `otel/opentelemetry-collector-contrib:0.167.0` | 160 MiB | 66 MiB |
| `prometheus` | `prom/prometheus:v3.17.0` | 256 MiB | 56 MiB |
| `tempo` | `grafana/tempo:2.10.11` | 384 MiB (era 256; ver abaixo) | 141 MiB em repouso; 302 MiB de pico sob carga |
| `loki` | `grafana/loki:3.7.11` | 256 MiB | 87 MiB |
| `grafana` | `grafana/grafana:12.4.18` | 192 MiB | 78 MiB |

**Tempo, 256 → 384 MiB (`VAL-02`).** Sob 50 req/s, com toda requisição rastreada, o Tempo entrou em ciclo de mortes por memória, no corte e na compactação de blocos ([performance](../testing/PERFORMANCE.md), seção 4). Os blocos ficaram menores e a compactação mais leve, mas compactar continua passando de 256 MiB; com 384 MiB e `GOMEMLIMIT` de 300 MiB, 13 min de carga terminaram com 6 compactações, nenhum reinício e pico de 302 MiB.

Soma dos limites do profile: 1.248 MiB; com o core, 2.912 MiB. Uso medido da pilha inteira: 1.382
MiB. Imagens fixadas por tag e digest (`versions.lock`). Dependência nova da aplicação:
`spring-boot-starter-opentelemetry` (gerenciada pelo BOM do Spring Boot), que traz o registro OTLP
do Micrometer, a ponte de tracing e o exportador OTLP (31 artefatos no lockfile, entre eles okhttp,
protobuf e kotlin-stdlib). Detalhes em [observabilidade](../operations/OBSERVABILITY.md).

### 7.6 Análise de dependências, imagem e segredos

| Verificação | Resultado |
|---|---|
| Gitleaks 8.30.1 — árvore de trabalho e histórico | Nenhum vazamento |
| Trivy 0.77.0 `filesystem` (lockfiles e Dockerfile; HIGH/CRITICAL com correção) | 0 achados após correção |
| Trivy 0.77.0 `image` (HIGH/CRITICAL com correção) | 0 achados após correção; 67 jars sem achados |

Achados tratados:

1. **Guava 33.7.1-jre no classpath de build** (CVE-2026-102554, HIGH), trazido pelo plugin
   CycloneDX. Corrigido com uma constraint no `buildscript` para 33.7.2-jre. É a única versão
   declarada fora do catálogo, e existe só por segurança; remover quando o plugin atualizar.
2. **Imagem base Alpine do Temurin**: 19 achados HIGH com correção disponível em pacotes do
   sistema (`sqlite-libs`, `busybox`/`ssl_client` e outros), nenhum no jar. A tag ainda não foi
   reconstruída pelo publicador e o repositório de pacotes do Alpine não é alcançável daqui, de
   modo que um `apk upgrade` não poderia ser provado. **Decisão:** runtime na variante Ubuntu
   (`jre-noble`), que tinha 2 achados HIGH (`login`/`passwd`, CVE-2026-150246), removidos por um
   passo `apt-get upgrade` na imagem. Custo: imagem ~110 MB maior e uma camada não reprodutível
   bit a bit. O passo falha o build se o espelho de pacotes estiver inacessível (provado com
   `--network none`), para nunca publicar a base sem patch em silêncio.
3. **commons-lang3 3.16.0** (CVE-2025-48924, MEDIUM) apenas no classpath de build; o runtime usa
   3.20.0. Abaixo do limiar do gate; registrado para acompanhamento.

4. **Imagens de terceiros do Compose (`L4`, 2026-12-26).** O CI passou a varrer também PostgreSQL e
   Keycloak, nos digests de `versions.lock` (job `Infrastructure image scan`). Primeira varredura
   (HIGH/CRITICAL com correção):

   | Imagem | Antes | Ação | Depois |
   |---|---|---|---|
   | `keycloak/keycloak` 26.8.3 | 11 (glibc, nss, nspr) | Atualizada para 26.8.4 | 0 |
   | `postgres:17.12-alpine` | 33 | Sem tag mais nova: o digest fixado é o atual do publicador. Analisados um a um e declarados em OpenVEX (`infra/security/vex/postgres.openvex.json`) | 0 no gate, 33 declarados |
   | `otel/opentelemetry-collector-contrib` 0.142.0 | 85 | Atualizada para 0.167.0 | 0 |
   | `prom/prometheus` v3.8.1 | 115 | Atualizada para v3.17.0 | 12 |
   | `grafana/tempo` 2.9.0 | 74 | Atualizada para 2.10.11 | 8 |
   | `grafana/loki` 3.6.3 | 64 | Atualizada para 3.7.11 | 5 |
   | `grafana/grafana` 12.3.1 | 202 | Atualizada para 12.4.18 | 15 |

   **PostgreSQL, análise individual.** São 33 achados e 31 CVEs: 30 na biblioteca padrão do Go
   embutida no `gosu` e uma no `wget` do `busybox`, contada em três pacotes. O `gosu` **é** executado,
   como root, a cada início do contêiner (uma versão anterior deste texto dizia o contrário). O
   `govulncheck`, no nível de símbolo, não encontra nenhuma das funções vulneráveis no binário, nem a
   da CRITICAL (`crypto/tls`). O código do `wget` está na imagem, e nada no contêiner o chama.

   Não há imagem oficial sem os achados: as variantes têm de 30 a 52. As declarações valem só para o
   digest fixado e são reavaliadas até 2027-01-25. Um achado novo, ou o mesmo em outro digest, volta
   a falhar o job (provado: exit 1 com uma declaração a menos). Evidência por CVE, alternativas,
   riscos residuais e comandos: [análise da imagem do PostgreSQL](../../infra/security/vex/README.md).

   **Profile de observabilidade.** Os 40 achados restantes estão na biblioteca padrão do Go
   (1.26.12 e 1.27.5, ainda sem imagem publicada), no `busybox` do Grafana e em dois módulos do
   collector embutidos no Tempo. As imagens são opcionais e locais: portas só em `127.0.0.1`, sem
   entrada externa além da telemetria da aplicação. Por isso não entram no gate do CI; ficam em
   acompanhamento no `SEC-04`, a reavaliar a cada atualização. Na atualização, o collector passou
   aos nomes atuais dos componentes (`file_log`, `otlp_http`) e ao batching nos exportadores (o
   processador `batch` está obsoleto). O Grafana deixou de chamar `grafana.com` na subida (plugins
   pré-instalados e chaves de assinatura).

Limitações: o Trivy não reconheceu o `compose.yaml` como arquivo de configuração (nenhuma
verificação de misconfiguration sobre ele); `check.trivy.dev` não é alcançável daqui, então as
verificações embutidas foram as usadas localmente; CodeQL só roda no GitHub (seção 7.7).

### 7.7 O que ainda não foi comprovado

- **Proteção de branch:** `CI` e `CodeQL` executaram com sucesso no GitHub por disparo manual,
  por Pull Request e por push em `main` (execuções no checklist), o que também provou o
  `docker compose build` sem proxy e o scan do Trivy com acesso completo à rede. A `main`
  exige PR e os oito checks desde 2026-12-26 (`EXT-06`). O que **não** está comprovado é o bloqueio com um
  check vermelho de verdade: nenhum PR ficou nessa situação depois da regra.
- **Alertas do CodeQL:** a API de code scanning responde 403 para a integração da sessão. Os
  alertas foram lidos pelas anotações do check `CodeQL` e pelos comentários de revisão do bot:
  três alertas altos, "Disabled Spring CSRF protection", um por cadeia de
  `HttpSecurityConfiguration`. Triagem: comportamento intencional — nenhuma das três cadeias usa
  cookie ou sessão (a do navegador, que usa, tem CSRF), e habilitar CSRF nelas criaria sessão para
  POST anônimo (seção 4.8, `R-12`). A consulta não foi excluída nem o código contornado: a
  dispensa, com justificativa, cabe ao responsável pelo repositório (`EXT-07`). Sem acesso à lista
  completa, não se afirma que não existem outros alertas. Revisão por cadeia, testes e tripwire em
  [`HTTP_SECURITY_CHAINS.md`](../security/HTTP_SECURITY_CHAINS.md).
- **Máquina de 4 GB:** nenhum comando foi executado no notebook alvo.
- **Arquitetura arm64:** as imagens são multi-arquitetura, mas só `linux/amd64` foi executado.
- **Backup e restore**, observabilidade (métricas, traces, dashboards) e frontend: fora da
  entrega de 2026-12-20; entregues depois (`VAL-03`, `OBS-01` a `OBS-07`, `WEB-01`), com as
  evidências no checklist.

### 7.8 Timeouts do banco (`R-17`)

Três limites com papéis diferentes, aplicados em lugares diferentes:

| Limite | Onde | Valor | O que corta | Resposta |
|---|---|---|---|---|
| `lock_timeout` | `set local` nos adapters com contenção esperada (reserva de quota, administração de membros, alteração e arquivamento de projeto, registro do fim de um período PRO) | 5 s | Só a **espera por um lock** | `55P03` → `CannotAcquireLockException` → `503` |
| `statement_timeout` | Parâmetro de inicialização do pool de runtime (`spring.datasource.hikari.data-source-properties.options`), padrão de sessão de toda conexão do pool | 8 s (`NEXUS_DB_STATEMENT_TIMEOUT`) | **Qualquer instrução**, incluindo o tempo em que esperou lock | `57014` → `TransientDataAccessException` → `503` |
| `socketTimeout` do driver | Propriedade do mesmo pool (`spring.datasource.hikari.data-source-properties.socketTimeout`), desde o `R-19` | 15 s (`NEXUS_DB_ANSWER_TIMEOUT_SECONDS`) | A **espera por uma resposta** que não vem: rede cortada, banco congelado | Conexão descartada. Antes do `COMMIT`, `503`; no `COMMIT`, `500 platform.outcome_unknown` |

**Por que o terceiro.** Os dois primeiros são do banco: quem cancela é ele, e ele precisa estar
alcançável para responder. Numa conexão que emudece, sem o limite do driver a requisição e uma vaga do
pool ficam presas até o TCP desistir. O valor fica acima do `statement_timeout`, para que uma instrução
lenta continue a ser cancelada pelo banco, com prova de que nada foi gravado, e abaixo dos 30 s que a
interface espera. Quem aumentar o `statement_timeout` aumenta este junto. Prova:
`TransactionOutcomeIntegrationTest`, com a conexão calada depois do `COMMIT`.

**Por que padrão de sessão do pool, e não `set local` no executor de transação.** O limite vale
para toda instrução da role de runtime, inclusive as que rodam fora do executor (lookups anteriores
ao contexto do tenant, provisionamento, resolução de identidade e de service principal). É o mesmo
valor em toda conexão, então nada precisa ser restaurado quando a conexão volta ao pool, e não custa
ida e volta extra ao banco. A conexão do job de migrations (processo separado, com credencial
própria, `GOV-36`) não recebe o limite, para não cortar uma migration legítima.

**Por que 8 s.** Medição em 2026-12-26 com `log_min_duration_statement = 0` no PostgreSQL do Compose,
durante o smoke test e os sete laboratórios (299 verificações) contra a imagem empacotada, com o
banco do laboratório carregado com 200 mil eventos de auditoria:

| Instruções da role `nexus_app` | p50 | p95 | p99 | Máximo |
|---|---|---|---|---|
| 2.939 | 0,04 ms | 0,52 ms | 4,67 ms | 709 ms |

As instruções mais lentas foram `insert` em tabelas com lock durante os laboratórios de
concorrência (auditoria 709 ms, convites 319 ms, idempotência do provisionamento 282 ms); o tempo
inclui a espera pelo lock. O limite precisa ficar acima do `lock_timeout` de 5 s, para que a espera
por lock falhe primeiro como `55P03` e mantenha o significado, e deixar folga para o trabalho da
instrução depois do lock. 8 s fica cerca de 11 vezes acima da instrução legítima mais lenta medida.
Valor de laboratório, não de produção: muda com o volume real e deve ser revisto com a carga do
`VAL-02`.

**Provas** (`StatementTimeoutIntegrationTest`, 5, e `ProblemDetailsIntegrationTest`):

- toda conexão do pool começa com `8s`, dentro e fora de transação de tenant; a role de migrations
  com `0`;
- instrução além do limite é cancelada ao atingir 8 s, e a transação inteira desfeita (o `insert`
  anterior some);
- espera por lock limitada por `lock_timeout` continua falhando como espera por lock;
- a conexão que carregou a instrução cancelada volta limpa ao pool: mesmo limite e nenhum tenant;
- quatro instruções descontroladas ocupando o pool inteiro são todas canceladas e a requisição
  seguinte é atendida em menos de 1 s;
- de ponta a ponta, por HTTP: `503 platform.dependency_unavailable`, sem a instrução nem o motivo na
  resposta.

Mutação: sem o parâmetro, 4 dos 5 testes reprovam (o de `lock_timeout` independe dele, por
desenho).

**Cobertura confirmada (`R-17`, aceito em 2026-12-26):** transações de leitura e de escrita do
executor de tenant, as transações somente leitura da API de integração (`API-07`) e as instruções
fora do executor (resolução de acesso, lookups) usam o mesmo pool e recebem o mesmo limite. O
administrador do banco, que executa os runbooks de operação (vínculos de service principal,
suspensão de organização), e a role de migrations não recebem o limite (`StatementTimeoutIntegrationTest`).

**Limite por instrução, não por transação.** O `statement_timeout` corta **cada instrução** que passa
de 8 s, incluindo o tempo em que ela esperou um lock; não limita o **tempo total** de uma transação.
Uma transação com várias instruções rápidas pode durar mais que 8 s no total, e uma transação aberta
sem instrução em execução não é cortada por ele. Isso é aceitável porque nenhuma transação da
aplicação espera algo externo (nenhuma chamada HTTP dentro de transação) e todas são curtas; um teto
de tempo total, se for preciso, é `idle_in_transaction_session_timeout` ou um limite no executor, a
decidir com os pagamentos.

**Fora do escopo:** `idle_in_transaction_session_timeout` não está configurado. Nenhuma transação da
aplicação fica aberta à espera de algo externo (regra: nenhuma chamada HTTP dentro de transação), mas a
análise do `R-19` mostrou um caso que ele cobriria: se a rede cai antes de o `COMMIT` chegar, a sessão fica
`idle in transaction` no banco, com os locks que tomou, até o PostgreSQL perceber a queda. O
[runbook](../operations/runbooks/postgresql-connection-failure.md#alteração-em-dúvida) ensina a encontrá-la e
a encerrá-la. Recomendação, pendente de decisão: 60 s, bem acima de qualquer transação da aplicação.

## 8. Ferramentas de documentação

Os diagramas de [`diagrams/`](diagrams/README.md) são gerados por
[`scripts/render-diagrams.sh`](../../scripts/render-diagrams.sh). A ferramenta não entra no build
da aplicação nem no `versions.lock`: a fonte de verdade das versões é o próprio script.

| Ferramenta | Versão | Como é fixada |
|---|---|---|
| `@mermaid-js/mermaid-cli` | 12.2.0 | Constante no script |
| `mermaid` | 12.4.1 | `overrides` do `package.json` temporário que o script cria |
| `puppeteer` | 25.19.0 | Idem |
| Navegador | Chrome for Testing 158.0.8127.88 (o usado nas imagens versionadas) | Não é fixado: o script usa o navegador da máquina |
| Node.js | 22 | Requisito do script |

Limites conhecidos, detalhados na seção 5 do [índice dos diagramas](diagrams/README.md):

- As dependências transitivas do mermaid-cli não são travadas (não há lockfile no repositório).
  A instalação usa `--ignore-scripts` e acontece fora do repositório, em diretório de cache.
- A igualdade byte a byte das imagens só foi comprovada na mesma máquina.
- A verificação `--check` é local; não há job de CI para ela (decisão em aberto, `DOC-03`).
