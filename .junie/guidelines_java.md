# Diretrizes de Java

Regras de linguagem, estilo, modelagem e comentários para Java 21.

## Quando consultar

Antes de escrever ou revisar qualquer arquivo `.java`.

## 1. Baseline

- Java 21 LTS (Eclipse Temurin). Toolchain fixada no build; nada de recursos preview.
- Formatação: Google Java Format aplicado por Spotless. `spotlessCheck` é gate de build; não
  discutir estilo em revisão, apenas rodar `spotlessApply`.
- Google Java Style Guide para o que o formatador não cobre (nomes, ordem de membros, Javadoc).

## 2. Nomes

| Elemento | Regra | Exemplo |
|---|---|---|
| Aggregate / entidade | Substantivo do negócio | `Project`, `Membership`, `Payment` |
| Value object | Substantivo específico | `TenantId`, `Money`, `Slug`, `ProviderReference` |
| Use case | Verbo + objeto + `UseCase` | `ArchiveProjectUseCase` / `DefaultArchiveProjectUseCase` |
| Porta de saída | Papel | `ProjectRepository`, `PaymentGateway` |
| Adapter | Tecnologia + papel | `JdbcProjectRepository`, `PagBankPaymentGateway` |
| Contrato REST | `*API` + `*Controller` | `ProjectAPI`, `ProjectController` |
| DTO de transporte | `*Request` / `*Response` | `CreateProjectRequest` |
| DTO de aplicação | `*Input` / `*Output` | `CreateProjectInput` |
| Exceção | Condição + `Exception` | `QuotaExceededException` |

Sem prefixos/sufixos vazios (`Manager`, `Helper`, `Util`, `Impl`, `Data`, `Info`). Sem
abreviações que não sejam do domínio.

## 3. Modelagem

- **Records** para value objects, `Input`/`Output` e DTOs. Validar invariantes no construtor
  compacto:

  ```java
  public record Money(long amountInCents, Currency currency) {
    public Money {
      Objects.requireNonNull(currency, "currency");
      if (amountInCents < 0) {
        throw new IllegalArgumentException("amountInCents must not be negative");
      }
    }
  }
  ```

- **Aggregates** são classes com estado encapsulado: sem setters públicos; mudanças de estado
  por métodos de intenção (`archive()`, `assignTo(member)`, `confirm(at)`), que validam a
  transição e lançam exceção de domínio quando inválida.
- **Sealed interfaces + pattern matching** para conjuntos fechados (resultado de gateway,
  estados com dados distintos). `switch` sobre sealed/enum **sem `default`**, para o compilador
  acusar caso novo não tratado.
- **Enums** para estados e roles; a tabela de transições fica no domínio, em um único lugar.
- IDs são tipos próprios (`ProjectId`, `TenantId`), nunca `UUID` ou `String` soltos em
  assinaturas públicas. UUID v4 gerado na aplicação.
- Dinheiro: `long` em centavos + moeda. **Nunca** `float`/`double`. `BigDecimal` só com escala
  e `RoundingMode` explícitos.
- Tempo: `Instant` para pontos no tempo; `java.time.Clock` injetado (nunca `Instant.now()`
  direto em domínio ou aplicação — impede teste determinístico).
- Coleções expostas são imutáveis (`List.copyOf`, `Set.copyOf`).

## 4. Nulos e Optional

- Parâmetros e retornos são não nulos por padrão; validar com `Objects.requireNonNull` nas
  fronteiras públicas.
- `Optional` apenas como **retorno** de busca que pode não encontrar. Nunca em campo, parâmetro
  ou coleção.
- Coleção vazia em vez de `null`.

## 5. Exceções

- Exceções de domínio são unchecked, específicas e carregam os dados necessários para o
  Problem Details (`code` estável), sem mensagem montada com dado sensível.
- Não usar exceção para fluxo esperado de alta frequência quando um tipo de resultado selado
  expressa melhor (ex.: resultado do gateway de pagamento: aprovado, recusado, desconhecido).
- Proibido: `catch` vazio, `catch (Exception)` genérico sem relançar, `printStackTrace`,
  engolir `InterruptedException` (restaurar a flag com `Thread.currentThread().interrupt()`).
- Recursos sempre em try-with-resources.

## 6. Concorrência

- Classes de aplicação e adapters são stateless e thread-safe por construção (campos `final`,
  sem estado mutável compartilhado).
- Nenhum `static` mutável. Nenhum `ThreadLocal` próprio para contexto de tenant: o contexto
  viaja no `Input` e é fixado na transação pela porta.
- Exclusão mútua de negócio é feita **no banco** (lock de linha, constraint única, versão),
  não com `synchronized` — a aplicação pode ter mais de uma instância.
- Virtual threads não são adotadas por padrão; só com ADR e medição (pinning com JDBC e
  tamanho do pool precisam ser avaliados).

## 7. Tamanho e coesão

Sinais que exigem refatoração antes do merge:

- classe com mais de uma razão para mudar ou acima de ~300 linhas;
- método acima de ~40 linhas ou com mais de 3 níveis de aninhamento;
- construtor com mais de ~6 dependências (o use case está fazendo coisa demais);
- parâmetros booleanos que mudam o comportamento (dividir o método);
- duplicação da mesma regra em dois lugares.

Os números são alertas, não metas: o critério é responsabilidade única.

## 8. Comentários e Javadoc

Comentários em inglês técnico. Escreva comentário quando ele explica algo que o código não
consegue dizer:

- a intenção ou o motivo de uma decisão relevante;
- a invariante que um trecho protege;
- o propósito de um lock e a ordem de aquisição;
- a ordem obrigatória de operações críticas;
- a condição de corrida tratada;
- o comportamento em caso de falha;
- uma restrição de segurança;
- o motivo de uma estratégia de idempotência;
- o risco de alterar aquele trecho.

```java
// Lock the usage row BEFORE touching projects. Every writer follows usage -> projects, so two
// concurrent creations for the same tenant serialize here instead of deadlocking, and the
// quota check below always sees the committed count.
Usage usage = usageRepository.lockByTenant(tenantId);
```

- Javadoc em contratos públicos (portas, use cases, `*API`) e em componentes cujo uso exige
  esclarecimento: o que garante, pré-condições, erros lançados, efeitos transacionais.
- Proibido comentário que traduz a linha (`// increments counter`), código comentado e `TODO`
  sem item correspondente em `docs/PROJECT_CHECKLIST.md`.
- Texto longo de arquitetura não vai em classe Java: vai em ADR, com um link curto no Javadoc.

## 9. Dependências e APIs

- Biblioteca nova só com uso concreto, versão no `libs.versions.toml` e lockfile atualizado.
- Preferir a biblioteca padrão. Sem Lombok (records e construtores explícitos resolvem; evita
  processamento de anotação opaco no domínio).
- Sem reflexão, sem `Class.forName`, sem serialização Java nativa.
- `domain` não importa nada fora de `java.*` e do `shared.domain`.

## 10. Logging

- Logger por classe, via SLF4J, apenas em `application` (eventos relevantes) e `adapter`.
  `domain` não loga.
- Mensagens parametrizadas (`log.info("project archived projectId={}", id)`); nunca concatenar.
- Nunca logar token, cookie, secret, dados de cartão, payload de pagamento ou e-mail completo.
  Ver `guidelines_observability.md`.

## 11. Checklist rápido

- [ ] `spotlessCheck` verde?
- [ ] Invariantes validadas no construtor ou no método de intenção?
- [ ] `switch` exaustivo sem `default` sobre enum/sealed?
- [ ] Nenhum `double`/`float` em valor monetário?
- [ ] `Clock` injetado em vez de `now()` direto?
- [ ] Comentários explicam o porquê, não o quê?
- [ ] Nenhuma exceção engolida?
