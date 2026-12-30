# ADR-014 — Acesso da runtime às tabelas globais planejadas (`provisioning_requests` e `plans`)

- **Status:** **Aceito** pelo responsável pelo projeto em 2026-12-21 (`GOV-24`), alternativa A para
  as duas tabelas. A aprovação é da **decisão**. As tabelas entraram depois, com as capacidades donas
  (`ORG-02` e `ENT-01`), que provaram os critérios da seção "Validação futura"
- **Data:** 2026-12-21
- **Capacidades afetadas:** Organizations & Tenant Provisioning; Plans, Subscriptions & Quotas;
  Tenant Isolation
- **Prioridade:** P0

> **English summary.** Two planned tables have no `tenant_id`. `provisioning_requests` stores the
> idempotency record of organization provisioning before the tenant exists; `plans` is the product
> catalog. The global-table rule forbids broad runtime reads because a global table holds every
> customer's rows. Decision: the runtime only **inserts** into `provisioning_requests` and reads a
> previous result through a restricted lookup function (ADR-013 recipe), bound to the authenticated
> identity, the operation and the key; `plans` gets a **named** read exception limited to `SELECT`
> of the catalog columns by the runtime role, enforced by the catalog check. Neither table is
> created here; both exist since `ORG-02` and `ENT-01`.

## Contexto

A [classificação das tabelas sem `tenant_id`](../architecture/GLOBAL_TABLES.md) mostrou que o
modelo relacional previa `SELECT` da runtime nas duas tabelas. A regra das tabelas globais
(guideline de banco, seção "Tabelas globais") proíbe leitura ampla e `USING (true)` para a
runtime: numa tabela sem `tenant_id`, o que a runtime lê, lê de todos os clientes.

O Blueprint v3.1 exige `POST /organizations` com `201`, `Idempotency-Key` e criação atômica de
tenant e owner, e um catálogo FREE (5 projetos ativos) e PRO (50). Ele não fixa como a
idempotência é guardada nem como a runtime lê o catálogo: esta decisão preenche esse espaço sem
alterar requisito.

## Problema

- **`provisioning_requests`:** para responder um retry com o resultado original, a runtime precisa
  encontrar a requisição anterior **da própria identidade**. Com leitura ampla, um defeito ou uma
  injeção de SQL leria as requisições de todas as identidades, com a organização que cada uma criou.
- **`plans`:** o catálogo é o mesmo para todos e não tem dado de cliente, mas uma exceção mal
  delimitada viraria precedente para leitura ampla de outras tabelas globais.

## Restrições

- Runtime sem `BYPASSRLS`, sem propriedade de tabela, sem acesso genérico entre tenants.
- Nada para `PUBLIC`; toda exceção declarada e verificada no build.
- `FORCE ROW LEVEL SECURITY` em toda tabela, inclusive global.
- Nenhuma tabela criada antes da capacidade que a usa.

## Alternativas avaliadas

| Tabela | Alternativa | Vantagens | Desvantagens |
|---|---|---|---|
| `provisioning_requests` | **A — runtime só insere; leitura por função restrita** | Reutiliza o mecanismo aprovado (ADR-013) e as 17 regras do `RestrictedLookupCatalog`; a runtime não tem leitura nenhuma | Mais uma função para revisar e manter |
| `provisioning_requests` | B — contexto de identidade por transação (`app.identity_id`) e policy | SQL comum, sem função | Segundo mecanismo de contexto, com a disciplina e a suíte de testes do `ISO-01` repetidas |
| `provisioning_requests` | C — `SELECT` amplo com filtro na aplicação | Simples | Exatamente o que a regra proíbe; descartada |
| `provisioning_requests` | D — registro de idempotência dentro do tenant | Sem tabela global | Não resolve duas requisições simultâneas sem unicidade global; descartada |
| `plans` | **A — exceção nominal de leitura do catálogo** | Mantém as FKs de `subscriptions` e `payments`; dado público | Exige ajustar a regra geral, com risco de precedente |
| `plans` | B — catálogo em configuração | Nenhuma tabela global | Perde integridade referencial; descartada |

## Decisão

### `provisioning_requests` (alternativa A)

1. Tabela global, criada pelo changeset do `ORG-02`, de propriedade de `nexus_migrator`, com
   `ENABLE` e `FORCE ROW LEVEL SECURITY`.
2. A runtime tem só `INSERT` nas colunas que grava, com policy `FOR INSERT TO nexus_app`; nenhum
   `SELECT`, `UPDATE`, `DELETE` ou `TRUNCATE`.
3. A requisição é vinculada a: `identity_id` (da sessão, registrada no login pelo `IAM-04`, nunca do
   corpo da requisição), tipo de operação, `Idempotency-Key`, impressão digital do comando
   canônico (hash, sem dados pessoais), identificador da organização criada e instante.
   Unicidade: `(identity_id, operation, idempotency_key)`.
4. O resultado anterior é lido por uma função de lookup restrita, criada pela receita do ADR-013,
   com entrada exata (identidade autenticada, operação e chave) e saída mínima (impressão digital
   e organização). Ela é declarada em `ApprovedLookupAccess`; qualquer desvio reprova o build.
5. Comportamento contratado:

   | Situação | Resultado |
   |---|---|
   | Mesma identidade, operação, chave e comando | Resultado original, sem criar outra organização |
   | Mesma identidade e chave, comando diferente | `409` documentado |
   | Outra identidade com a mesma chave | Registro independente; nunca vê o resultado da outra |
   | Duas requisições simultâneas com a mesma chave | A unicidade serializa: a segunda espera a primeira e, se ela confirmar, cai no replay |
   | Clique duplo, retry HTTP, resposta perdida, timeout do cliente | Replay com o resultado original |
   | Falha parcial | Rollback de tudo, inclusive do registro de idempotência; a chave pode ser reenviada |

6. Retenção: as chaves expiram. O prazo e o mecanismo de expurgo são decididos no `ORG-02` (hoje
   não existe agendador); até lá nenhuma chave é criada.

### `plans` (alternativa A)

1. Tabela global, criada pelo changeset do `ENT-01`, de propriedade de `nexus_migrator`, com
   `ENABLE` e `FORCE ROW LEVEL SECURITY`.
2. Exceção **nominal**: só esta tabela, só `SELECT`, só as colunas do catálogo, só `nexus_app`,
   com policy `FOR SELECT TO nexus_app USING (true)`. A declaração em `GlobalTableDeclaration`
   identifica a tabela pelo nome; nenhuma outra tabela global pode usar a mesma forma.
3. Nenhuma escrita pela runtime: o catálogo muda só por migration.
4. O catálogo não guarda dado de cliente, dado pessoal ou dado financeiro privado. Preço
   personalizado por cliente, se existir um dia, fica em tabela tenant-scoped separada.

## Justificativas

- Um único mecanismo de leitura antes do contexto (ADR-013), já provado e verificado no build.
- A runtime nunca tem leitura de `provisioning_requests`: o pior caso de uma injeção de SQL é
  consultar o resultado de uma chave que o atacante já conhece, para uma identidade cujo par
  emissor e sujeito ele também conheça.
- O catálogo é público por natureza; a exceção nominal preserva a integridade referencial sem
  abrir leitura de outras tabelas globais.

## Trade-offs

- Uma função a mais no schema `lookup`, com revisão de corpo obrigatória.
- A regra das tabelas globais ganha uma exceção, que precisa estar escrita e verificada.

## Consequências de segurança

- O modelo de confiança continua o do ADR-013: o banco não sabe quem chama. A garantia "só a
  própria identidade" depende de a aplicação passar a identidade da sessão, nunca um valor do
  cliente. Uma função restrita **não elimina** o risco de uma injeção de SQL na runtime; ela limita
  o que essa injeção alcança. A defesa primária continua sendo SQL sempre parametrizado.
- `Idempotency-Key` recebido do cliente nunca é fonte de autorização: ele só identifica uma
  requisição dentro da identidade autenticada.

## Impacto na persistência

As colunas planejadas no [modelo relacional](../architecture/data/relational-model.md) não mudam,
com uma exceção: `provisioning_requests` ganha a coluna `operation` na chave, para que a mesma
chave possa servir a operações diferentes sem colidir.

## Impacto na experiência do usuário

Nenhum visível: um clique duplo ou um retry devolve a mesma organização; uma chave reaproveitada
com outro conteúdo devolve um erro explicável.

## Reversibilidade

Barata enquanto as tabelas não existem. Depois, trocar de alternativa é uma migration de grants,
policies e função, sem perda de dados: as colunas são as mesmas nas duas alternativas.

## Validação futura (critérios de aceite herdados por `ORG-02` e `ENT-01`)

- Catálogo: `provisioning_requests` sem `SELECT` da runtime; `plans` com exatamente o `SELECT` das
  colunas declaradas; outra tabela global com a mesma forma de `plans` reprova o build.
- PostgreSQL real: duas identidades com a mesma chave não se veem; replay, conflito, concorrência
  determinística e rollback provados.
- Corpo da função de lookup revisado e coberto pelas regras do `RestrictedLookupCatalog`.

## Validação realizada (2026-12-22, integrada na `main` em `7adf83d`)

- `plans` (`ENT-01`): exatamente o `SELECT` das colunas declaradas; regra nova do verificador reprova
  outra tabela global com leitura da runtime, com fixture.
- `provisioning_requests` (`ORG-02`): sem `SELECT` da runtime; replay, conflito, outra identidade com
  a mesma chave, 8 requisições simultâneas, rollback em 5 pontos de falha e privacidade da função
  provados em PostgreSQL real; função coberta pelas regras do `RestrictedLookupCatalog`.
- Dois ajustes de implementação, sem mudar a decisão: a coluna da organização criada chama-se
  `organization_id` (não é chave de isolamento), e o registro usa `ON CONFLICT DO NOTHING` sem alvo,
  porque nomear as colunas do alvo exigiria `SELECT` da runtime.
- Retenção (item 6 da decisão): nenhum prazo foi aprovado. As chaves são mantidas até a decisão
  `GOV-26`; o item "até lá nenhuma chave é criada" deixou de valer com a autorização do `ORG-02` em
  2026-12-22, e a divergência fica registrada aqui.

## Riscos residuais

- Injeção de SQL na runtime ainda pode chamar a função com argumentos escolhidos (ver acima).
- Retenção das chaves indefinida até a decisão `GOV-26`.
- Enumeração de slugs pela unicidade global, mitigada por limite de taxa (`SEC-02`).

## Referências

- [ADR-002](ADR-002-shared-database-row-level-security.md), [ADR-006](ADR-006-transactions-and-quota-enforcement.md),
  [ADR-013](ADR-013-lookup-function-ownership.md)
- [Classificação das tabelas sem `tenant_id`](../architecture/GLOBAL_TABLES.md)
- [Sequência de provisionamento](../architecture/sequence/tenant-provisioning.md)
