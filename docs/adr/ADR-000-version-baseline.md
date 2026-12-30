# ADR-000 — Baseline de versões e política de atualização

- **Status:** Proposto. Item 1 (Spring Boot 4.1.4) **aprovado** pelo responsável em 2026-12-20 (`GOV-02`) e aplicado em PR dedicado
- **Data:** 2026-12-20
- **Capacidades afetadas:** Engineering Foundation e todas as demais
- **Prioridade:** P0

## Contexto

A baseline do Blueprint v3.1 fixa Spring Boot 4.1.3, Gradle Wrapper 8.14.x, Java 21,
PostgreSQL 17.x, Keycloak 26.x, Vite 7 e Node 22. A verificação de 2026-12-20, registrada em
[`STACK.md`](../architecture/STACK.md), confirmou que a baseline é internamente compatível, e
mostrou três fatos que pedem decisão explícita em vez de substituição silenciosa:

1. O Spring Boot **4.1.4** foi publicado em 2026-12-17, três dias antes desta verificação. A
   linha 4.2 também existe (4.2.1).
2. O springdoc-openapi acompanha a minor do Boot: 3.2.0 é a última versão construída sobre 4.1.x.
3. O google-java-format 2.0.0 é um major recente e já é o padrão do Spotless.

## Decisão proposta

1. **Manter a linha 4.1 do Spring Boot** (decisão do blueprint) e **adotar o patch mais recente
   da linha, 4.1.4**, em vez de 4.1.3. Aprovado pelo responsável em 2026-12-20 (`GOV-02`); o
   build passa a usar 4.1.4 (seção "Atualização aplicada"). Até a aprovação, o build usou 4.1.3,
   o valor literal do blueprint.
2. Fixar as demais versões nos valores verificados:

   | Componente | Versão proposta |
   |---|---|
   | Java | 21 (Temurin), toolchain declarada no build |
   | Gradle Wrapper | 8.14.9, com `distributionSha256Sum` |
   | Springdoc OpenAPI | 3.2.0 (entra no build com o primeiro contrato REST, `API-03`) |
   | ArchUnit | 1.5.1 |
   | Spotless | 8.12.0 |
   | google-java-format | 2.0.0, fixado explicitamente (alternativa de contingência: 1.37.0) |
   | PostgreSQL | 17.12 |
   | Keycloak | 26.8.4 (26.8.3 até 2026-12-26; atualizado por vulnerabilidades corrigidas na imagem, `SEC-04`) |
   | Imagem de runtime | `eclipse-temurin:21.0.13.1_2-jre-noble` (ver STACK, seção 7.6) |
   | Node | 22 LTS (blueprint: ≥ 22.12); piso prático 22.22.2 pelas ferramentas de lint |
   | Vite | 7.3.8 |
   | Bootstrap | 5.3.9 |

   Bibliotecas gerenciadas pelo BOM do Spring Boot **não** recebem versão própria no catálogo.
   O BOM é importado com `platform(...)`, sem o plugin `io.spring.dependency-management`.
   Exceção única e temporária: uma constraint de segurança no classpath de build (Guava
   33.7.2-jre), registrada no `versions.lock`.
3. **Política de atualização:**
   - Patch dentro da mesma minor: PR dedicado, todos os gates verdes, sem ADR.
   - Minor ou major de qualquer componente da baseline: ADR novo, com evidências.
   - Nenhuma versão dinâmica, `SNAPSHOT`, intervalo de versões ou tag `latest`.
   - Imagens Docker referenciadas por tag **e** digest.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| A. Spring Boot 4.1.3 exato | Literalmente o valor da baseline; um mês de exposição pública | Fica um patch atrás no primeiro dia; primeira ação do projeto seria um upgrade | Não descartada: é a opção de contingência se 4.1.4 apresentar regressão no build |
| **B. Spring Boot 4.1.4** | Mesma minor da baseline; patches de manutenção de Framework 7.0.12, Security 7.1.4 e Tomcat 11.0.30 | Publicado há três dias; menor tempo de exposição | **Recomendada** |
| C. Spring Boot 4.2.1 | Minor mais nova | Muda a decisão do blueprint; arrasta springdoc 3.3.x; sem necessidade de negócio | Fora da baseline; exigiria justificativa que não existe hoje |

## Consequências

- Positivas: baseline reprodutível, com evidência datada; política clara para upgrades.
- Negativas: a escolha de 4.1.4 troca um mês de exposição pública por três dias. A contingência
  (voltar a 4.1.3) é uma alteração de uma linha no catálogo.

## Invariantes e impacto de mudança

- Alterar a minor do Spring Boot sem atualizar o springdoc na mesma mudança tende a quebrar a
  geração do OpenAPI.
- Remover o pin do google-java-format faz com que um upgrade do Spotless reformate todo o
  repositório.
- O Dependency Locking do Gradle e o `package-lock.json` são a proteção contra deriva; nenhuma PR
  pode regenerá-los sem que a diferença apareça no review.

## Evidência obtida no bootstrap (2026-12-20)

| Verificação | Com 4.1.3 (em uso) | Com 4.1.4 (comparação) |
|---|---|---|
| `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL` | `BUILD SUCCESSFUL` |
| Testes unitários, de arquitetura e de integração (PostgreSQL real) | 0 falhas | 0 falhas (mesma suíte, 80 testes na data da comparação) |
| Imagem, Compose, healthchecks e smoke test HTTP | Executados e aprovados | **Não executados** |
| Scan de vulnerabilidades (lockfiles e imagem) | 0 HIGH/CRITICAL com correção | Não executado |

Confirmado no build com 4.1.3: Java 21, Gradle 8.14.9, ArchUnit 1.5.1 com JUnit 6,
Testcontainers 2.0.5, Spotless 8.12.0 com google-java-format 2.0.0. Detalhes, digests e comandos
em [`STACK.md`](../architecture/STACK.md), seção 7.

Leitura para a decisão: a comparação mostra que 4.1.4 não quebra a fundação. O que 4.1.4 corrige
está na seção seguinte. Adotar 4.1.4 é uma mudança de uma linha no catálogo mais a regeneração
dos lockfiles, em PR dedicado.

## Diferenças concretas entre 4.1.3 e 4.1.4 (lidas em 2026-12-20)

O responsável pelo projeto decidiu em 2026-12-20 **manter 4.1.3** até que as diferenças fossem
verificadas e a recomendação apresentada com evidências, antes de qualquer mudança de baseline.
Fontes lidas: página de release `v4.1.4` do Spring Boot no GitHub, avisos de segurança do Spring
publicados em 2026-12-17 e páginas de release das dependências gerenciadas.

| Item | O que muda de 4.1.3 para 4.1.4 | Efeito no Nexus |
|---|---|---|
| Spring Boot | 29 correções de defeito e 10 de documentação; nenhum CVE do próprio Boot; reflexão gRPC deixa de vir habilitada | Nenhuma das correções trata defeito observado neste projeto; gRPC não é usado |
| **Driver PostgreSQL** | 42.7.14 → **42.7.15**. A release declara correção de várias vulnerabilidades que afetam as versões até 42.7.14, entre elas: conexão não encerrada depois de exceção não verificada (o pedido seguinte pode ser lido como parte de uma mensagem anterior), tratamento de escape JDBC dentro de literal ou comentário, e valor inválido de `ssl` aceito em silêncio como `sslmode=prefer` | **Relevante.** É o driver do runtime, usado com pool de conexões; a primeira falha citada toca diretamente a garantia de que uma conexão devolvida ao pool está limpa. A página não informa severidade |
| Spring Framework | 7.0.11 → 7.0.12: três avisos de severidade média (view de PDF, loader de templates FreeMarker, estratégia de versão de recursos estáticos) | Nenhum dos três recursos é usado |
| Spring Security | 7.1.3 → 7.1.4: avisos no Authorization Server (reuso de códigos e tokens) | Não usado: o provedor de identidade é o Keycloak |
| Liquibase | 5.0.4 → 5.0.5: restringe a instanciação de classes ao ler changelog; changeset sem autor passa a falhar; `sql` com `?` no PostgreSQL deixa de passar por escape JDBC | Os changesets do projeto têm autor; a mudança de escape precisa ser conferida quando houver `sql` com `?` |
| Jackson | 3.1.8 → 3.1.9: itens de endurecimento, sem CVE citado | Sem efeito conhecido |
| Tomcat | 11.0.27 → 11.0.30 | **Não conferido**: o site do Tomcat não é alcançável nesta sessão |
| Avisos altos e críticos da mesma data | Spring LDAP (servidor de teste) e Spring Integration (desserialização) | Nenhum dos dois está no classpath |

Recomendação técnica: **adotar 4.1.4 em PR dedicado**, com `./gradlew clean check`, build da
imagem, Compose e smoke test executados antes da integração. O motivo é o driver PostgreSQL, não
o Boot em si. Alternativa de menor alcance: manter 4.1.3 e fixar apenas o driver em 42.7.15 no
catálogo; ela corrige o ponto relevante, mas tira o driver da combinação testada pelo BOM e cria
uma exceção a ser desfeita no próximo upgrade. A baseline continua 4.1.3 até a aprovação
(`GOV-02`).

## Reavaliação com o código atual (2026-12-20, depois de `SEC-06`)

Pedido do responsável: confirmar as diferenças em fonte oficial e as versões realmente
carregadas, não apenas as declaradas.

| Evidência | Fonte | Resultado |
|---|---|---|
| Versões gerenciadas que mudam | `spring-boot-dependencies` 4.1.3 e 4.1.4, POMs oficiais baixados do Maven Central | 29 de 195 propriedades mudam. No classpath do Nexus: pgjdbc 42.7.14 → 42.7.15, Spring Framework 7.0.11 → 7.0.12, Spring Security 7.1.3 → 7.1.4, Tomcat 11.0.27 → 11.0.30, Liquibase 5.0.4 → 5.0.5, Jackson 3.1.8 → 3.1.9, Micrometer 1.17.3 → 1.17.4 |
| Versões resolvidas hoje | `./gradlew :backend:dependencyInsight` (motivo: travamento de dependências) e jars dentro da imagem em execução | Boot 4.1.3, pgjdbc 42.7.14, Framework 7.0.11, Security 7.1.3, Tomcat 11.0.27, Liquibase 5.0.4, Jackson 3.1.8: declarado = resolvido = carregado |
| Compatibilidade com 4.1.4 | Worktree descartável com `main` e as correções de pipeline, `SEC-06` e CSRF combinadas; catálogo em 4.1.4, lockfiles regenerados, `versions.lock` alinhado; `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`, **346 testes, 0 falhas**, com as versões acima resolvidas para 4.1.4. Nada foi publicado |
| Efeito em `SEC-06` | Bytecode de `spring-security-oauth2-jose` 7.1.4 | O decoder padrão continua montando a fonte de chaves com `rateLimited(false)`: a substituição feita em `SEC-06` segue necessária depois do upgrade |

O que **não** foi reconferido nesta reavaliação: as páginas de release e os avisos de segurança
(lidos na seção anterior), a severidade das vulnerabilidades corrigidas no pgjdbc 42.7.15 e os
avisos do Tomcat, cujo site não é alcançável nesta sessão. Imagem e smoke test não foram
executados com 4.1.4.

Recomendação mantida: **adotar 4.1.4 em PR dedicado**, pelo driver PostgreSQL. O risco medido de
compatibilidade é baixo (346 de 346 testes). A decisão continua com o responsável (`GOV-02`).

## Atualização aplicada (2026-12-20)

Autorizada pelo responsável, em PR dedicado, sem misturar outra mudança.

| Verificação | Fonte ou comando | Resultado |
|---|---|---|
| Release publicada | `maven-metadata.xml` do Maven Central | 4.1.4 publicada; a linha 4.2 (4.2.1) existe e **não** foi adotada: troca de minor exige nova decisão |
| Requisitos | `system-requirements.adoc` na tag `v4.1.4` do código-fonte oficial | Java 17 a 27, Gradle 8.14+ ou 9.x, Tomcat 11.0.x: o projeto usa Java 21 e Gradle 8.14.9 |
| Versões gerenciadas | POMs oficiais de `spring-boot-dependencies` | 29 propriedades mudam (seção anterior) |
| Versões resolvidas e carregadas | `dependencyInsight` e jars da imagem | Boot 4.1.4, Framework 7.0.12, Security 7.1.4, Tomcat 11.0.30, Liquibase 5.0.5, pgjdbc 42.7.15, Jackson 3.1.9, Micrometer 1.17.4 |
| Vulnerabilidades conhecidas | Trivy 0.77.0, modo `rootfs`, todas as severidades, base de 2026-12-20 19:07 UTC, sobre os jars antes e depois (controle: o mesmo comando detecta o CVE alto do Guava 33.7.1) | **0** avisos publicados para pgjdbc 42.7.14, Tomcat 11.0.27, Security 7.1.3, Spring MVC 7.0.11 e Liquibase 5.0.4; 0 para as versões novas. A afirmação de que o pgjdbc 42.7.15 corrige vulnerabilidades vem da página de release do driver e **não** tem identificador publicado nessa base |
| Build, testes, arquitetura e formatação | `./gradlew clean check --no-build-cache` | 311 testes, 0 falhas (mesma suíte de `main`) |
| Migrations | Liquibase 5.0.5 sobre banco existente e sobre volume novo | Existente: 0 executados, 1 já aplicado, checksum aceito. Novo: 1 executado |
| Imagem e runtime | `docker build`; Compose; `scripts/smoke-test.sh` | 18 de 18 |
| Scanners | Trivy `filesystem` e `image` (HIGH/CRITICAL), Gitleaks | Sem achados |
| `SEC-06` sobre 4.1.4 | Integração simulada de `main` com os PRs de pipeline, `SEC-06`, CSRF e este | 346 testes, 0 falhas; em runtime, `kid` forjado com o Keycloak pausado → `401` em cerca de 4,5 ms e uma única tentativa de busca limitada a 3 s |

Motivo da adoção, revisto: manutenção do patch da linha suportada, incluindo as correções do
driver PostgreSQL descritas pelo fornecedor. Não há CVE confirmado como motivo.

## Itens não verificados

- Avisos de segurança do Tomcat 11.0.28 a 11.0.30: o site do Tomcat não é alcançável nesta
  sessão. Dos avisos do Spring, só a primeira página da lista foi lida.
- A severidade das vulnerabilidades corrigidas no driver PostgreSQL 42.7.15: a página de release
  não a informa.
- springdoc 3.2.0 com Boot 4.1.x: **comprovado no `API-03`** (2026-12-26). A aplicação sobe, o
  documento OpenAPI 3.1.0 é gerado das interfaces `*API` e o gate completo passa. A dependência traz
  o `swagger-core` 2.2.55, que usa Jackson 2 (2.21.9, gerenciado pelo BOM do Boot) ao lado do
  Jackson 3 da aplicação; o Jackson 2 só serializa o documento OpenAPI. Desde a revisão final do
  `API-03`, springdoc, `swagger-core` e Jackson 2 estão só no classpath de testes; produção leva
  apenas `swagger-annotations-jakarta`.
- Datas de fim de suporte OSS da linha 4.1 não foram verificadas.
- ~~Baseline do frontend (Node, Vite, Bootstrap, ferramentas de lint)~~: instalado e executado no
  `WEB-01` (2026-12-27); versões em `versions.lock` e `frontend/package-lock.json`.

## Referências

- [`docs/architecture/STACK.md`](../architecture/STACK.md) — evidências e comandos.
