# ADR-000 — Baseline de versões e política de atualização

- **Status:** Proposto (aguarda decisão do responsável pelo projeto)
- **Data:** 2026-12-20
- **Capacidades afetadas:** Engineering Foundation e todas as demais
- **Prioridade:** P0

## Contexto

A baseline proposta para o projeto fixa Spring Boot 4.1.3, Gradle Wrapper 8.14.x, Java 21,
PostgreSQL 17.x, Keycloak 26.x, Vite 7 e Node 22. A verificação de 2026-12-20, registrada em
[`STACK.md`](../architecture/STACK.md), confirmou que a baseline é internamente compatível, e
mostrou três fatos que pedem decisão explícita em vez de substituição silenciosa:

1. O Spring Boot **4.1.4** foi publicado em 2026-12-17, três dias antes desta verificação. A
   linha 4.2 também existe (4.2.1).
2. O springdoc-openapi acompanha a minor do Boot: 3.2.0 é a última versão construída sobre 4.1.x.
3. O google-java-format 2.0.0 é um major recente e já é o padrão do Spotless.

## Decisão proposta

1. **Manter a linha 4.1 do Spring Boot** (decisão do blueprint) e **adotar o patch mais recente
   da linha, 4.1.4**, em vez de 4.1.3.
2. Fixar as demais versões nos valores verificados:

   | Componente | Versão proposta |
   |---|---|
   | Java | 21 (Temurin), toolchain declarada no build |
   | Gradle Wrapper | 8.14.9, com `distributionSha256Sum` |
   | Springdoc OpenAPI | 3.2.0 |
   | ArchUnit | 1.5.1 |
   | Spotless | 8.12.0 |
   | google-java-format | 2.0.0, fixado explicitamente (alternativa de contingência: 1.37.0) |
   | PostgreSQL | 17.12 |
   | Keycloak | 26.8.3 |
   | Node | 22, mínimo 22.22.2 |
   | Vite | 7.3.8 |
   | Bootstrap | 5.3.9 |

   Bibliotecas gerenciadas pelo BOM do Spring Boot **não** recebem versão própria no catálogo.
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

## Itens não verificados

- O conteúdo das release notes do 4.1.4 (incluindo correções de segurança) não foi lido:
  `spring.io` não é alcançável nesta sessão. A afirmação acima sobre as versões gerenciadas vem
  do BOM publicado.
- Compatibilidade real entre Boot 4.1.4, springdoc 3.2.0, ArchUnit 1.5.1 com JUnit 6 e
  google-java-format 2.0.0 em Java 21: **só será comprovada pelo primeiro build** (`FND-01`).
- Datas de fim de suporte OSS da linha 4.1 não foram verificadas.
- Digests das imagens e CVEs: pendentes (`FND-06`, `FND-09`).

## Referências

- [`docs/architecture/STACK.md`](../architecture/STACK.md) — evidências e comandos.
