# ADR-000 — Baseline de versões e política de atualização

- **Status:** Proposto (aguarda decisão do responsável pelo projeto)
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
   da linha, 4.1.4**, em vez de 4.1.3. **Enquanto esta proposta não for aprovada (`GOV-02`), o
   build usa 4.1.3**, o valor literal do blueprint: trocar o patch é uma decisão do responsável,
   não do bootstrap.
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
   | Keycloak | 26.8.3 |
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

Leitura para a decisão: a comparação mostra que 4.1.4 não quebra a fundação, mas não mostra o que
4.1.4 corrige. Adotar 4.1.4 depois é uma mudança de uma linha no catálogo mais a regeneração dos
lockfiles, em PR dedicado.

## Itens não verificados

- O conteúdo das release notes do 4.1.4 (incluindo correções de segurança) não foi lido:
  `spring.io` não é alcançável nesta sessão. A afirmação sobre as versões gerenciadas vem do BOM
  publicado.
- springdoc 3.2.0 com Boot 4.1.x: ainda não comprovado, porque a dependência só entra com o
  primeiro contrato REST.
- Datas de fim de suporte OSS da linha 4.1 não foram verificadas.
- Baseline do frontend (Node, Vite, Bootstrap, ferramentas de lint): nada instalado ou executado.

## Referências

- [`docs/architecture/STACK.md`](../architecture/STACK.md) — evidências e comandos.
