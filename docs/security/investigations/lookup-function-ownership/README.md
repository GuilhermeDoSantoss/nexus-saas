# Investigação — propriedade das funções de lookup anteriores ao contexto de tenant

> **English summary.** Reproduction kit behind
> [ADR-013](../../../adr/ADR-013-lookup-function-ownership.md). One script starts a fresh
> PostgreSQL provisioned like the project, runs every experiment and checks every assertion. The
> `.out` files are the output of the last run and are versioned as evidence.

Este diretório contém os experimentos que sustentam o
[ADR-013](../../../adr/ADR-013-lookup-function-ownership.md). Nada aqui faz parte da aplicação: o
modelo de dados é descartável e existe só dentro do container do experimento.

## Como reproduzir

```bash
docs/security/investigations/lookup-function-ownership/run-all.sh
```

- Precisa de Docker e da imagem do PostgreSQL fixada em `compose.yaml` já presente localmente
  (o script não faz download).
- Sobe um container novo, sem porta publicada, provisionado por `infra/postgres/init/` e com o
  changeset de base aplicado como `nexus_migrator`. As senhas são aleatórias, geradas a cada
  execução e nunca impressas.
- Executa cada `evidence/NN-*.sql`, grava a saída em `evidence/NN-*.out` e confere todas as
  asserções. O código de saída só é `0` se todas forem verdadeiras.
- Remove o container ao final. `KEEP_CONTAINER=1` o mantém para inspeção.
- Reexecutar reescreve os arquivos `.out` e o `RUN-SUMMARY.txt`. Endereço do container e
  identificadores de processo mudam a cada execução; o restante deve permanecer igual.

Não faz parte do `./gradlew check` nem do CI. As provas que precisam valer para sempre viram
testes de catálogo e testes adversariais em `ISO-03`, sobre o schema real.

## Como ler a evidência

Cada script imprime dois tipos de linha:

- `CHECK [t] <afirmação>`: asserção de valor que resultou verdadeira;
- `CHECK-SQLSTATE expected=<código> observed=<código>`: resultado de um comando cujo desfecho
  importa (`00000` é sucesso, `42501` é privilégio insuficiente).

Toda linha `ERROR` de uma saída é anunciada por um `CHECK-SQLSTATE` com o código esperado.

## Experimentos

| Arquivo | O que demonstra |
|---|---|
| `00-preflight` | Estado provisionado: atributos das roles, memberships, privilégios no banco e no schema `public` |
| `01-model` | Modelo descartável com a policy normativa; `FORCE` vincula até a dona das tabelas; runtime sem contexto não vê nada |
| `02-e1-ownership-transfer` | O problema: `ALTER FUNCTION ... OWNER TO nexus_lookup` exige `SET ROLE` **e** `CREATE` da nova dona no schema; a ordem dos grants importa |
| `03-lookup-role-read-access` | `nexus_lookup` precisa de `SELECT` por coluna **e** de policy `FOR SELECT`; com isso não ganha mais nada |
| `04-e2-dedicated-schema` | Alternativas A1 (schema da role de lookup) e A2 (schema da role de migrations, com transferência) |
| `05-e3-transient-create-in-public` | Alternativa B: `CREATE` transitório em `public` |
| `06-e3-transient-grant-concurrent-*` | O `GRANT` não confirmado é invisível a outra sessão |
| `07-e4-definer-owned-by-migrator` | Alternativa C: função da dona das tabelas devolve zero linhas com `FORCE`; o que seria preciso abrir para funcionar |
| `08-e5-policy-branch-on-principal` | Alternativa D: ramo extra na policy vaza entre tenants por causa do `OR` entre policies permissivas; o reparo |
| `09-e6-set-role-from-runtime` | Alternativa E: `SET ROLE` a partir do runtime é acesso genérico entre tenants |
| `10-search-path-hijack` | `search_path = pg_catalog, public` é sequestrável por `pg_temp`; as formas que resistem; `TEMPORARY` revogado como barreira externa |
| `98-pg-dump-ownership` | Como a propriedade aparece em um `pg_dump --schema-only` |

Os scripts desfazem o que alteram: ao final, roles, memberships e privilégios voltam ao estado
provisionado, e isso também é conferido por asserção.

## Última execução versionada

Resultado em [`RUN-SUMMARY.txt`](RUN-SUMMARY.txt): PostgreSQL 17.12, 65 verificações de valor
(todas verdadeiras), 70 verificações de SQLSTATE (todas iguais ao esperado), 47 linhas de erro
(todas previstas).

## Limites

- O modelo (`tenants`, `identities`, `memberships`) é um substituto mínimo do schema do produto,
  que ainda não existia quando a investigação foi feita.
- Os comandos rodam com `psql`, não pelo Liquibase.
- Só a função de memberships foi exercitada; convite e cobrança seguem o mesmo modelo por analogia.
- Nenhuma medição de desempenho.
