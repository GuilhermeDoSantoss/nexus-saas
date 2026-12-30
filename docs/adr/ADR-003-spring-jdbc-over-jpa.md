# ADR-003 — Spring JDBC (`JdbcClient`) em vez de JPA

- **Status:** Proposto
- **Data:** 2026-12-20
- **Capacidades afetadas:** todas as que persistem dados
- **Prioridade:** P0

## Contexto

O isolamento por RLS depende de controle exato sobre **qual SQL roda, em qual conexão e em qual
ordem** dentro de cada transação. As invariantes de quota e de ativação financeira dependem de
locks explícitos adquiridos em ordem definida. O domínio deve permanecer livre de anotações de
infraestrutura.

## Decisão

Persistência com **Spring JDBC**, usando `JdbcClient`, SQL explícito e sempre parametrizado.

- Cada módulo implementa suas portas `*Repository` em `adapter/outbound/persistence`.
- Mapeamento manual entre linhas e aggregates (row mappers pequenos e testados); o domínio não
  conhece o banco.
- Controle de versão otimista implementado no SQL:
  `UPDATE ... SET version = version + 1 WHERE tenant_id = ? AND id = ? AND version = ?`,
  verificando o número de linhas afetadas.
- Schema gerenciado exclusivamente por Liquibase; nenhuma geração automática de DDL.
- Hibernate Validator continua permitido: é a implementação de Bean Validation e não é ORM.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| JPA / Hibernate | Menos código de mapeamento; produtividade em CRUD | SQL e momento do flush implícitos; lazy loading pode disparar consultas fora da ordem esperada em relação ao `set_config`; anotações contaminam o domínio ou exigem modelo duplicado; N+1 silencioso | Opacidade incompatível com RLS e locks explícitos |
| Spring Data JDBC | Repositórios gerados; sem lazy loading | Convenções de aggregate impõem forma às tabelas; SQL customizado continua necessário para locks e cursores | Ganho pequeno frente à perda de controle |
| jOOQ | SQL tipado, verificado em compilação | Dependência e geração de código adicionais; licenciamento para alguns bancos | Benefício real, mas sem necessidade comprovada agora; reavaliar se a manutenção de SQL em strings se tornar um problema |

## Consequências

- Positivas: SQL revisável linha a linha; planos de execução previsíveis; domínio puro; controle
  total de locks e da ordem das instruções.
- Negativas: mais código de mapeamento; erros de nome de coluna só aparecem em teste de
  integração; consultas dinâmicas exigem cuidado para não concatenar entrada do usuário.
- Mitigações: toda classe de persistência tem teste de integração com PostgreSQL real;
  ordenação e filtros dinâmicos usam allowlist de colunas, nunca texto do cliente.

## Invariantes e impacto de mudança

- Concatenar entrada do usuário em SQL abre SQL injection e, com ela, a chamada indevida das
  funções de lookup (ver ADR-002). Protegido por revisão, por análise estática (CodeQL) e pela
  regra de allowlist.
- Introduzir JPA criaria um segundo caminho de acesso ao banco, com sessão e cache próprios,
  fora do `TenantTransactionRunner`. Protegido por regra ArchUnit que proíbe `jakarta.persistence`
  e `org.hibernate.orm`.

## Itens não verificados

- ~~Detalhes de uso do `JdbcClient` no Spring Framework 7~~ (a API existe desde o 6.1): confirmados na
  implementação; todos os adapters de persistência o usam.
