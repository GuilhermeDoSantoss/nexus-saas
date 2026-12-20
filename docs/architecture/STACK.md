# Stack e compatibilidade

> **Summary (EN):** Version baseline and compatibility evidence for Nexus SaaS. Everything below
> was checked against public registries on 2026-12-20. Nothing has been built yet: compatibility
> "by documentation and metadata" still has to be confirmed by a real build in the Engineering
> Foundation microtasks.

Status: **verificação documental concluída; confirmação por build pendente** (`FND-01`).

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

- `docs.spring.io`, `spring.io`, `keycloak.org`, `quay.io` e `developer.pagbank.com.br` **não são
  alcançáveis** pela rede desta sessão. Os requisitos do Spring Boot foram lidos do código-fonte
  da documentação na tag da release, não do site.
- **Digests de imagens não foram coletados.** Serão fixados quando as imagens forem baixadas no
  bootstrap (`FND-06`).
- **CVEs não foram analisados.** A análise depende do build e dos scanners (Trivy, CodeQL) em
  `FND-09`.
- Nenhum comando de build foi executado: o repositório ainda não tem código.

## 2. Baseline verificada

### 2.1 Backend e build

| Componente | Baseline do prompt | Verificado em 2026-12-20 | Situação |
|---|---|---|---|
| Java | 21 LTS (Temurin) | Spring Boot 4.1.3 exige Java 17+ e é compatível até Java 27 | Compatível |
| Spring Boot | 4.1.3 | 4.1.3 publicado em 2026-11-19; **4.1.4 publicado em 2026-12-17**; linha 4.2 em 4.2.1 | Compatível; ver [ADR-000](../adr/ADR-000-version-baseline.md) |
| Gradle Wrapper | 8.14.x | Boot 4.1.3 suporta "Gradle 8.x (8.14 or later) and 9.x"; último 8.14.x é **8.14.9** (2026-12-10); linha corrente 9.9.4 | Compatível |
| Servlet container | Tomcat 11 | Boot 4.1.3 → Tomcat 11.0.27; 4.1.4 → 11.0.30 | Compatível |
| Spring Framework | — | 7.0.11 (4.1.3) / 7.0.12 (4.1.4) | Gerenciado pelo BOM |
| Spring Security | — | 7.1.3 / 7.1.4 | Gerenciado pelo BOM |
| HikariCP | — | 7.0.2 | Gerenciado pelo BOM |
| Liquibase | — | 5.0.4 / 5.0.5 | Gerenciado pelo BOM; ver nota de licença (4.1) |
| Driver PostgreSQL | — | 42.7.14 / 42.7.15 | Gerenciado pelo BOM |
| Jackson | — | 3.1.8 / 3.1.9 (BOM do Jackson 2.21.x também gerenciado) | Atenção: Jackson 3 é o padrão do Boot 4 |
| Springdoc OpenAPI | 3.x | 3.2.0 é a última versão construída sobre Boot 4.1.x (parent 4.1.2); 3.2.1 e 3.3.0 usam parent 4.2.0 | Usar **3.2.0** com Boot 4.1.x; confirmar no build |
| Spotless (plugin Gradle) | — | 8.12.0 (2026-11-21) | A fixar no catálogo |
| google-java-format | — | 2.0.0 (2026-10-30) é o padrão do Spotless desde 8.11.0; 1.37.0 é a última 1.x | Decidir no bootstrap; ver 4.3 |
| Plugin Spring Boot | — | Mesma versão do Spring Boot | — |
| `io.spring.dependency-management` | — | 1.1.7 | Avaliar se é necessário ou se `platform(...)` basta |
| CycloneDX (plugin Gradle) | — | `org.cyclonedx.bom` 3.6.1 | A fixar no catálogo |

### 2.2 Testes

| Componente | Verificado | Observação |
|---|---|---|
| JUnit Jupiter | 6.0.3 (BOM) | Major novo em relação ao JUnit 5 |
| Mockito | 5.23.0 (BOM) | — |
| AssertJ | 3.27.7 (BOM) | — |
| Testcontainers | 2.0.5 (BOM) | Major 2: coordenadas e pacotes de módulos mudaram; confirmar na migração |
| ArchUnit | 1.5.1 (2026-09-25) | Não gerenciado pelo BOM; confirmar suporte ao JUnit 6 no build |
| Playwright | 1.66.1 | Node ≥ 20 |
| k6 | imagem `grafana/k6` 1.8.3 | — |

### 2.3 Frontend

| Componente | Baseline | Verificado | Observação |
|---|---|---|---|
| Node | 22 LTS | Ambiente desta sessão: 22.23.5 | Ver restrição de versão mínima abaixo |
| Vite | 7 | 7.3.8 (2026-11-09); `engines`: `^20.19.0 \|\| >=22.12.0`; `latest` já é 8.4.4 | Vite 7 mantido conforme baseline |
| Bootstrap | 5.3 | 5.3.9 (2026-11-11) | — |
| ESLint | — | 10.17.0; `engines`: `^20.19.0 \|\| ^22.13.0 \|\| >=24` | — |
| Stylelint | — | 18.2.0; `engines`: `^22.22.2 \|\| ^24.15.0 \|\| >=26` | Define o Node mínimo |
| html-validate | — | 11.29.0; `engines`: `^22.22.0 \|\| >=24.8.0` | — |
| Vitest | — | 5.1.2; `engines`: `^22.12.0 \|\| ^24 \|\| >=26` | Compatibilidade com Vite 7 a confirmar |

**Node mínimo efetivo: 22.22.2** (imposto pelo Stylelint 18). A máquina de desenvolvimento e o CI
devem usar Node 22 ≥ 22.22.2; fixar em `.nvmrc` e no campo `engines`.

### 2.4 Infraestrutura (tags existentes; digests pendentes)

| Componente | Baseline | Tag verificada | Observação |
|---|---|---|---|
| PostgreSQL | 17.x | `postgres:17.12-alpine` | Linha 18 já existe (18.7); 17 mantido conforme baseline |
| Keycloak | 26.x | `keycloak/keycloak:26.8.3` (Docker Hub) | Registro oficial é `quay.io`, inacessível nesta sessão |
| Eclipse Temurin | 21 | `eclipse-temurin:21.0.13_9-jre-alpine` / `-jre-noble` | Escolha alpine × noble no Dockerfile |
| Redis (P1) | 8.x | `redis:8.12.2-alpine` | — |
| RabbitMQ (P1) | 4.x | `rabbitmq:4.4.2-management-alpine` | — |
| OTel Collector | — | `otel/opentelemetry-collector-contrib:0.167.0` | — |
| Prometheus | — | `prom/prometheus:v3.17.0` | — |
| Grafana | — | `grafana/grafana:13.4.0` | — |
| Tempo | — | `grafana/tempo:2.10.11` | — |
| Loki | — | `grafana/loki:3.7.11` | — |

## 3. Ambiente em que a verificação foi feita

| Item | Valor |
|---|---|
| Data | 2026-12-20 |
| Sistema | Linux 6.18 (container efêmero de sessão remota), 4 vCPU, 16 GB RAM |
| Java | OpenJDK 21.0.13.1 |
| Node / npm | 22.23.5 / 10.9.9 |
| Docker | Cliente 29.9.3 instalado; daemon **não iniciado** nesta verificação |

Este ambiente **não representa** a máquina de desenvolvimento de 4 GB. Medidas de consumo de
memória do ambiente `core` precisam ser feitas na máquina alvo ou com limites equivalentes.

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
coexistir (o BOM gerencia ambos), mas a serialização dos DTOs de transporte e do `jsonb` de
auditoria deve ser testada explicitamente.

### 4.5 Testcontainers 2 e JUnit 6

Dois majors recentes na base de testes. Risco: exemplos e bibliotecas auxiliares (incluindo
ArchUnit JUnit 5 engine) escritos para as versões anteriores. Validar no primeiro build, antes de
escrever testes de negócio.

### 4.6 Documentação do PagBank inacessível

Nenhum detalhe da API de Pedidos (endpoints, autenticação, estados, mecanismo de autenticidade de
notificações, 3DS, cartões de teste, idempotência) foi verificado. Ver
[ADR-007](../adr/ADR-007-payment-integration-strategy.md) e a pendência `PAY-00` no checklist.

## 5. `versions.lock`

O arquivo `versions.lock` (baseline selecionada, legível por humanos) será criado em `FND-01`,
depois da decisão do ADR-000, sem substituir os lockfiles nativos do Gradle
(`gradle.lockfile`) e do npm (`package-lock.json`).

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
