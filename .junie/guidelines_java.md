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
  public record Money(long cents, Currency currency) {
    public Money {
      Objects.requireNonNull(currency, "currency");
      if (cents <= 0) {
        throw new IllegalArgumentException("An amount of money is a positive number of cents");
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

Regra permanente: o código precisa ser compreensível para quem navega pelo repositório sem o
contexto de quem o escreveu. Comentários em **português brasileiro**, posicionados
**imediatamente acima** da classe, do método ou do bloco a que se referem.

**O que se traduz e o que não se traduz.** A decisão é do responsável (2026-12-30) e substitui a
orientação anterior de inglês. O texto é português; o que é nome continua como é:

| Fica em português | Fica como está |
|---|---|
| Javadoc, JSDoc, comentários de bloco e de linha em Java, JavaScript, CSS, HTML, SQL, YAML, Dockerfile, Compose, shell, workflows, testes, configuração e fontes de diagrama | Identificadores, palavras reservadas, contratos HTTP, códigos de erro, nomes de métrica e mensagens de log |
| Descrição de `@param`, `@return`, `@throws`, `@returns` | As próprias marcações e as diretivas de ferramenta (`eslint-disable`, `noinspection`, `shellcheck`) |
| Explicação de um termo técnico | O termo oficial, quando traduzi-lo dificultaria achar a documentação (`lock`, `rollback`, `webhook`) |
| | Licenças, atribuições, código de terceiros e arquivos gerados |

- **Changeset já aplicado não muda**, nem para traduzir: o comentário entra no checksum do Liquibase.
- O repositório inteiro foi traduzido em 2027-01-02. Comentário novo em inglês é defeito de revisão, e
  tradução nunca vai no mesmo commit que mudança de comportamento.

### 8.1 O que o comentário precisa responder

Não é um formulário: responda às perguntas que se aplicam ao componente.

| Pergunta | O que registrar |
|---|---|
| O que faz e qual é a responsabilidade | Uma frase de resumo, na terceira pessoa |
| Por que existe e que problema resolve | O defeito ou o risco que apareceria sem o componente |
| Quais invariantes protege | A regra que continua verdadeira depois de qualquer chamada |
| Por que esta estratégia | A alternativa descartada e o motivo, em uma frase |
| Qual é a ordem de execução obrigatória | O que precisa acontecer antes e depois, e na mesma conexão ou transação |
| Qual é o risco de modificar | O que quebra, e se quebra com erro ou em silêncio |
| Como se comporta em erro | Exceção lançada, rollback, estado deixado para trás |
| Quais limites de segurança preserva | O que nunca pode ser relaxado e por quê |

### 8.2 Onde Javadoc é obrigatório

- Contratos públicos: use cases (interface e `Default*`), portas de saída, interfaces `*API`,
  records de entrada e saída cujos campos tenham regra.
- Modelo de domínio: aggregates, value objects, domain services, eventos e exceções de domínio
  (invariantes, transições válidas, o que a exceção significa para quem chama).
- Tudo que sustenta uma garantia transversal: configuração de segurança, estratégia de
  autorização, contexto de tenant, controle transacional, locks, idempotência, tratamento de
  exceções, integrações externas (timeout, retry, idempotência), processamento assíncrono e
  pagamentos.
- Adapters de persistência: o que a consulta garante, de qual índice e de qual policy de RLS
  depende, e por que foi escrita daquela forma quando não for óbvio.
- Cada pacote de módulo e de camada tem `package-info.java` com a responsabilidade e as
  dependências permitidas.

Forma:

- A primeira frase é o resumo (Google Java Style, seção 7.2). Parágrafos seguintes com `<p>`.
- `@param`, `@return` e `@throws` somente quando acrescentam informação que o nome e o tipo não
  dão. `@throws` é obrigatório quando a exceção faz parte do contrato.
- `{@link}` para tipos relacionados; referência a ADR em uma linha, pelo caminho do arquivo.
- Comentário de implementação (`//`) acima do bloco quando a ordem, o lock, a condição de
  corrida ou a restrição de segurança não são visíveis no código. Ele existe para impedir que
  outro engenheiro remova ou reordene o trecho por engano.

```java
/**
 * Estabelece o contexto da organização na transação corrente.
 *
 * <p>O contexto precisa ser iniciado na mesma conexão usada pelas consultas da organização. A
 * configuração local à transação impede que o estado de uma organização vaze pelas conexões do
 * pool.
 */
```

```java
// Trava a linha de usage ANTES de tocar em projects. Todo escritor segue usage -> projects, então
// duas criações simultâneas da mesma organização formam fila aqui em vez de travarem uma à outra, e
// a conferência da quota abaixo sempre vê a contagem já confirmada.
Usage usage = usageRepository.lockByTenant(tenantId);
```

### 8.3 O que não é comentário aceitável

- Repetição da linha (`// incrementa o contador`), comentário em getter, atribuição trivial ou
  import.
- Diário de desenvolvimento: "alterado", "corrigido", "antes era", datas, autores, histórico da
  conversa. O histórico pertence ao Git.
- Rótulo cronológico de trabalho (ver `guidelines_git.md`).
- Código comentado e `TODO` sem item correspondente em `docs/PROJECT_CHECKLIST.md`.
- Segredo, token, dado pessoal real ou dado de outro tenant em exemplo.
- Texto longo de arquitetura: vai em ADR, com uma linha de referência no Javadoc.

### 8.4 Manutenção

- Alterou o comportamento, altera o comentário **no mesmo commit**.
- Comentário que contradiz o código é defeito: na revisão é finding `HIGH` quando descreve
  segurança, transação, lock, idempotência ou isolamento, e `MEDIUM` nos demais casos.
- Componente novo das categorias da seção 8.2 sem Javadoc não passa na revisão.
- **Regra permanente:** todo código novo ou alterado é comentado acima das classes, métodos e
  blocos relevantes, em português, explicando responsabilidade, regras de negócio, decisões
  arquiteturais, invariantes, concorrência e transação, controles de segurança e o motivo das
  escolhas técnicas, principalmente o **porquê**. Sem comentário que só traduz a sintaxe.
- A cada alteração, reler os comentários existentes do código tocado e corrigir os que deixaram de
  ser verdadeiros, no mesmo commit.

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
- [ ] Contratos públicos e componentes críticos têm Javadoc (seção 8.2)?
- [ ] Comentários explicam o porquê, a ordem e o risco de alterar, e continuam verdadeiros depois da mudança?
- [ ] Nenhuma exceção engolida?
