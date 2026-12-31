# Diretrizes de backend

Regras de estrutura, camadas, módulos, use cases e contratos REST do monólito modular.

## Quando consultar

Antes de criar ou alterar qualquer classe em `backend/`. Complementa
`docs/architecture/ARCHITECTURE.md`; em caso de divergência, o ADR aceito prevalece e este
arquivo é corrigido na mesma entrega.

## 1. Ordem de avaliação

Código que apenas funciona não é suficiente. Avalie cada alteração nesta ordem:

```
Responsabilidade → Coesão → Acoplamento → Testabilidade → Extensibilidade → Resiliência →
Observabilidade → Segurança → Manutenção → Performance → Correção funcional
```

## 2. Camadas

| Camada | Contém | Proibido |
|---|---|---|
| `domain` | Aggregates, entidades, value objects, domain services, eventos, erros, validadores | Spring, JDBC, Jakarta, Jackson, HTTP, logging de framework, qualquer adapter |
| `application` | Use cases, `Input`/`Output`, portas de saída, autorização, orquestração | `@Service`, `@Transactional`, `@Autowired`, servlet, `JdbcClient`, DTO de transporte |
| `adapter` | `*API`, `*Controller`, Request/Response, mappers, persistência, gateways, `@Configuration` | Regra de negócio, acesso a adapter de outro módulo |

- Dependências apontam para dentro: `adapter → application → domain`.
- Use cases são instanciados em `adapter/config` por classes `@Configuration` (injeção por
  construtor, sem anotações de framework na aplicação).
- Regra que decide algo sobre o negócio pertence ao `domain`; regra que decide **quem pode** e
  **em que ordem** pertence à `application`; regra que decide **como falar com o mundo**
  pertence ao `adapter`.

## 3. Módulos

Módulos: `organizations`, `access`, `projects`, `entitlements`, `payments`, `audit`,
`integrations`, `shared`, `bootstrap`.

1. O grafo de dependências é acíclico (ver `ARCHITECTURE.md`, seção 3.2). `audit` e `shared` não
   dependem de módulo de negócio.
2. Um módulo consome outro **somente** por `application.usecase` e `application.dto` do módulo
   dono. `domain` e `adapter` são privados do módulo.
3. Nenhum módulo executa SQL em tabela de outro módulo. Integridade entre módulos = foreign key
   no banco + chamada de use case na mesma transação.
4. Quando um módulo precisa de algo de um módulo que já depende dele, a dependência é invertida
   por um contrato em `shared` ou por uma porta de saída declarada por quem consome. Não inverta
   o grafo.
5. `shared` é um Shared Kernel mínimo: abstrações de use case, `TenantId`, `IdentityId`,
   `TenantContext`, `TenantTransactionRunner`, contrato de autorização, erros base, paginação
   por cursor. Cada adição exige justificativa no PR: "dois ou mais módulos precisam e o
   conceito é o mesmo".
6. Donos dos dados de acesso (Blueprint v3.1): `organizations` possui tenant, identidade global,
   membership e convite; `access` possui o principal, a matriz de permissões e o tenant resolver
   e consulta membership por use case de `organizations`. Nenhum módulo de negócio importa
   `access`: a autorização é pedida pelo contrato em `shared` (`ARCHITECTURE.md`, seção 3.4).
7. Pacotes de adapter: `adapter.inbound.api`, `adapter.inbound.controller`,
   `adapter.outbound.persistence`, `adapter.outbound.gateway`, `adapter.config`. Os nomes
   `inbound` e `outbound` dizem a direção do adapter em relação à aplicação (quem chama a
   aplicação e quem é chamado por ela) e não se confundem com `in`/`out` usados como nomes de
   variável ou de parâmetro. A escolha é de legibilidade: `in` **não** é palavra reservada do
   Java (JLS 21, seção 3.9) e seria um nome de pacote válido.

## 4. Portas

- **Entrada**: a interface do use case em `application/usecase`.
- **Saída**: interfaces em `application/port`, nomeadas pelo papel — `*Repository`
  (persistência do aggregate do próprio módulo), `*Gateway` (sistema externo),
  `*Provider`/`*Publisher` quando o papel for outro.
- O domínio não declara portas. Domain service recebe os dados por parâmetro.
- Porta devolve tipos de domínio ou records de aplicação. Nunca `ResultSet`, `Map<String,Object>`
  de linha, DTO HTTP ou tipo do SDK de um provedor.

## 5. Use cases

```java
public interface UseCase<IN, OUT> { OUT execute(IN input); }
public interface UnitUseCase<IN> { void execute(IN input); }
public interface NullaryUseCase<OUT> { OUT execute(); }
```

- Um use case = uma responsabilidade = uma intenção do usuário
  (`CreateProjectUseCase`, `ArchiveProjectUseCase`, `AcceptInvitationUseCase`).
- Interface + implementação `Default*` (`DefaultCreateProjectUseCase`).
- `Input` e `Output` são records imutáveis em `application/dto`, próximos do use case.
  O `Input` carrega o `TenantContext` já resolvido; o use case não lê contexto de thread e
  **não cria** um `TenantContext` (somente o módulo `access` cria, regra ArchUnit).
- Sequência padrão dentro do use case:
  1. autorizar (matriz RBAC + regra por recurso);
  2. abrir a transação pela porta `TenantTransactionRunner` (`execute`, `read` ou `run`),
     passando o `TenantContext` recebido;
  3. carregar aggregates, aplicar regra de domínio;
  4. persistir, registrar auditoria (mesma transação);
  5. devolver `Output`.
- Use case não chama outro use case **do mesmo módulo** para reaproveitar código: extraia um
  domain service ou colaborador de aplicação. Chamar use case de **outro módulo** é a forma
  correta de comunicação.
- Fluxos com chamada externa (pagamentos) são divididos em transações separadas, com a chamada
  HTTP **entre** elas — nunca dentro.

## 6. REST

| Superfície | Prefixo | Controllers |
|---|---|---|
| BFF (browser, sessão + CSRF) | `/app/api/v1` | próprios do BFF |
| Integração M2M (JWT Bearer) | `/api/v1` | próprios da integração |
| Notificações financeiras | `/webhooks/payments/pagbank` | isolado em `payments.adapter.inbound.notification`; fora do contrato OpenAPI, que é o dos clientes |

As duas primeiras superfícies delegam **aos mesmos use cases**. Nenhuma regra é duplicada.

O contrato vive em uma interface `*API` (anotações OpenAPI); o `*Controller` implementa.
O controller faz exatamente cinco coisas:

1. recebe e valida a requisição (Bean Validation no DTO de transporte);
2. converte o DTO em `Input` de aplicação;
3. delega ao use case;
4. converte o `Output` em `Response`;
5. devolve o status HTTP adequado.

Qualquer `if` de negócio em controller é finding de revisão.

### Status HTTP

| Situação | Status |
|---|---|
| Leitura / atualização com corpo | `200` |
| Criação | `201` + `Location` |
| Aceito para processamento assíncrono | `202` |
| Sem corpo | `204` |
| Sintaxe/validação de entrada | `400` |
| Não autenticado | `401` |
| Autenticado, sem permissão no próprio tenant | `403` |
| Inexistente **ou de outro tenant** | `404` |
| Conflito de estado, duplicidade, idempotência com payload diferente | `409` |
| `If-Match` divergente | `412` |
| Regra de negócio violada (quando documentado no contrato) | `422` |
| Rate limit | `429` |
| Erro inesperado | `500` |
| Dependência indisponível | `503` |

### Erros — RFC 9457

`application/problem+json` com `type`, `title`, `status`, `detail`, `instance` e extensões
`code`, `correlationId`, `details`. Um único `@RestControllerAdvice` em `bootstrap`
(`GlobalProblemHandler`) traduz exceções; módulos não criam handlers próprios. Nunca expor stack
trace, SQL, nome de tabela, dado de outro tenant ou secret. O contrato publicado, com todos os
códigos, é o [catálogo de erros](../docs/api/ERROR_CATALOG.md); um teste falha o build quando o
catálogo e o código divergem.

Como um módulo reporta uma falha:

- Lança uma subclasse de `NexusException` (`shared.domain.error`), com um `ErrorCode` estável no
  formato `<módulo>.<motivo>` em minúsculas (ex.: `entitlements.quota_exceeded`), uma
  `ErrorCategory` e um `detail`. **O `detail` é público por contrato**: é o único texto de
  exceção que chega ao cliente, então nunca contém identificador de outro tenant, SQL, nome de
  tabela ou valor recebido sem validação.
- Escolhe a categoria pelo significado, não pelo status: `INVALID_INPUT` (400), `ACCESS_DENIED`
  (403), `NOT_FOUND` (404), `CONFLICT` (409), `PRECONDITION_FAILED` (412), `RULE_VIOLATION`
  (422), `DEPENDENCY_UNAVAILABLE` (503). O mapeamento para HTTP existe só em `bootstrap.error`;
  `domain` e `application` não conhecem status.
- Um código novo entra no catálogo no mesmo commit. Código publicado não muda de significado
  nem é renomeado: integradores decidem por ele.
- **Só se diz que nada mudou quando isso está provado (`R-19`).** A resposta de uma alteração distingue
  quatro casos: recusada antes da gravação (`4xx`), desfeita com prova (`503
  platform.dependency_unavailable`), confirmada (`2xx`) e resultado desconhecido (`500
  platform.outcome_unknown`). Quem decide é o executor de transação de tenant, por um ponto só: se o
  `COMMIT` chegou a ser pedido. Um caso de uso só captura
  `TransactionOutcomeUnknownException` para dizer algo mais exato que também não negue a gravação (a
  compra, depois de falar com o provedor), e o que roda depois da transação (`AfterCommit`) nunca
  transforma em falha uma alteração já gravada. `500 platform.internal_error` não prova nada.
- Gravação fora do executor de tenant se confirma comando a comando, e a falha não diz quais ficaram. Só
  é aceita quando repetir a operação inteira chega ao mesmo estado, como o registro da identidade no
  login, e um teste prova a repetição.
- Rota nova que grava entra na tabela de repetição do
  [catálogo de erros](../docs/api/ERROR_CATALOG.md) e em `UnknownWriteOutcomeHttpIntegrationTest`: o que a
  repetição responde quando a primeira tinha sido gravada sem resposta. Se a resposta é "cria outro",
  a rota precisa de `Idempotency-Key`, ou da decisão registrada de não ter.
- Exceção que não é `NexusException` nunca tem a mensagem copiada para a resposta: vira `500`
  com texto fixo, e o detalhe vai para o log com o `correlationId`.

### Paginação, concorrência e idempotência

- Listagem de projetos: cursor opaco sobre ordenação determinística `(created_at, id)`, limite
  padrão seguro, limite máximo, cursor validado e sempre reavaliado sob o tenant atual.
  Offset só com justificativa registrada.
- Projetos e tarefas: `ETag` na leitura, `If-Match` obrigatório em `PATCH`/`DELETE`; ausência
  do header → `428` ou `400` conforme o contrato definido; divergência → `412`.
- `Idempotency-Key` em criação de organização e de pagamento: mesma chave + mesmo payload
  devolve o resultado original; mesma chave + payload diferente → `409`.

## 7. Tratamento de erros

- Exceções de domínio são específicas, estendem `NexusException` e não dependem de HTTP
  (`QuotaExceededException`, `LastOwnerRemovalException`). O mapeamento para status fica no
  advice, pela `ErrorCategory`.
- Proibido `catch (Exception e) {}` e engolir exceção. Capturar somente quando houver decisão a
  tomar; caso contrário, propagar.
- Mensagem de erro ao cliente é estável e não vaza detalhe interno; o detalhe vai para o log com
  `correlationId`.

## 8. Não aceitar

Regras de negócio espalhadas, classes gigantes, God Objects, controller com lógica,
dependência circular, abstração prematura, duplicação, código morto, exceção ignorada, pattern
sem problema concreto, decisão arquitetural por popularidade.

Design Pattern só entra quando resolve um problema nomeável no PR (ex.: Strategy para adapters
de `PaymentGateway`, State para a máquina de estados de pagamento).

## 9. Documentação no código

A regra completa (o que o comentário responde, onde Javadoc é obrigatório, o que é proibido e
como manter) está em `guidelines_java.md`, seção 8. Por camada, o mínimo é:

| Componente | O Javadoc precisa dizer |
|---|---|
| Use case (interface e `Default*`) | O que a operação garante, quem pode chamá-la, pré-condições, erros de negócio, fronteira transacional e efeitos colaterais (auditoria, eventos) |
| Porta de saída | O contrato esperado do adapter: atomicidade, idempotência, comportamento quando o recurso não existe, o que nunca pode devolver |
| Aggregate, value object, domain service | Invariantes, transições válidas e o motivo de cada restrição de construção |
| Controller e interface `*API` | O contrato HTTP: autenticação exigida, cabeçalhos (`If-Match`, `Idempotency-Key`), erros possíveis. Nenhuma regra de negócio é descrita aqui porque nenhuma mora aqui |
| Adapter de persistência | Por que a consulta tem aquela forma, de qual índice e policy depende, qual lock adquire e em que ordem |
| Gateway de sistema externo | Timeout, política de retry, chave de idempotência, o que é registrado em log e o que é mascarado |
| Configuração Spring em `adapter.config` e `bootstrap` | O que a configuração garante e o que deixaria de valer se um bean fosse removido ou reordenado |
| Tratamento de exceções | Qual categoria de erro é traduzida, o que é exposto ao cliente e o que fica somente no log |

Scripts de infraestrutura (`scripts/`, `infra/`), `Dockerfile`, `compose.yaml`, workflows e
arquivos de configuração (`application*.yaml`) seguem a mesma regra: cada valor que protege uma
garantia (limite de memória, timeout, usuário sem privilégio, variável obrigatória sem default)
tem, na linha acima, o motivo e o risco de alterá-lo.

## 10. Checklist rápido

- [ ] A classe tem uma razão para mudar?
- [ ] Contratos públicos e componentes críticos documentados conforme a seção 9?
- [ ] `domain` e `application` compilam sem Spring?
- [ ] O use case autoriza antes de tocar no banco?
- [ ] Toda consulta tenant-scoped roda dentro de `TenantTransactionRunner`?
- [ ] O módulo acessa apenas as próprias tabelas?
- [ ] O controller só valida, converte, delega e responde?
- [ ] Erros saem como Problem Details com `code` e `correlationId`?
- [ ] ArchUnit continua verde?
