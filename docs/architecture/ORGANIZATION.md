# Organização: domínio e persistência da raiz do tenant

> **English summary.** `ORG-01` delivers the organization aggregate and the `tenants` table, the
> tenant root. The organization is identified by `TenantId` (one value, no mapping). Name and slug
> are value objects whose rules the database repeats in `CHECK` constraints, proven equal by a
> parity test. The table is isolated by Row-Level Security on its own `id` with the canonical
> policy; the runtime role can only read its own organization, insert `(id, slug, name)` and, since
> `ORG-03`, change its name and version. Slug
> uniqueness is decided by a unique constraint, never by a prior read. The tenant isolation catalog
> accepts this table only through a nominal declaration. The use cases came later: creation is
> `ORG-02`, reading and renaming `ORG-03`, suspension `ORG-04`.

**Estado:** implementado, testado e **integrado** na `main` (PRs 28 e 29, `69dbf07`, CI e CodeQL verdes); aceito pelo responsável em 2026-12-21.
Este documento descreve o
agregado e a tabela. Os casos de uso vieram depois: criar pelo usuário
([provisionamento](ORGANIZATION_PROVISIONING.md), `ORG-02`), ler e alterar o nome
([espaço de trabalho](ORGANIZATION_WORKSPACE.md), `ORG-03`) e suspender
([suspensão](ORGANIZATION_SUSPENSION.md), `ORG-04`).

<p align="center">
  <a href="diagrams/rendered/38-organization-concepts.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/38-organization-concepts.dark.svg">
      <img src="diagrams/rendered/38-organization-concepts.light.svg" width="900" alt="Conceitos separados. Identidade é a pessoa, global, na tabela identities. Organização é o tenant, na tabela tenants, isolada pela própria chave. Membership liga uma identidade a uma organização com um papel, na tabela memberships. Permissão é a matriz de papéis do módulo access. Plano é o catálogo global do módulo entitlements, com o período FREE que cada organização recebe ao ser criada.">
    </picture>
  </a>
</p>

Fonte e variantes da imagem: [índice dos diagramas](diagrams/README.md), visão 38.

## 1. O que é uma organização, e o que ela não é

| Conceito | O que é | Onde vive | Estado |
|---|---|---|---|
| Identidade | A pessoa, como o provedor de identidade a nomeia (issuer, subject) | `identities` (global) | Implementada (`IAM-04`) |
| **Organização** | A empresa cliente e a unidade de isolamento dos dados (o tenant) | `tenants` (raiz do tenant) | **Implementada** (`ORG-01`, este documento) |
| Membership | O vínculo de uma identidade com uma organização, com um papel | `memberships` (tenant-scoped) | Implementada (`ORG-06`, [memberships](MEMBERSHIPS.md)) |
| Permissão | O que cada papel pode fazer, avaliado no backend | Matriz do módulo `access` | Implementada (`ACC-01`, [autorização por papel](AUTHORIZATION.md)) |
| Plano | O catálogo FREE/PRO e a assinatura da organização | `plans` (global), `subscriptions` | Implementado (`ENT-01`, [planos](ENTITLEMENTS.md)) |

Uma organização **não concede nada sozinha**: existir não dá acesso a ninguém. Uma pessoa que
trabalha para três organizações é uma identidade e três memberships. Por isso a organização não
guarda dono, membros, plano nem e-mail: cada um desses tem o seu agregado e o seu módulo.

"Organização" é o termo do produto e da API; "tenant" é o termo dos dados. São a mesma coisa, então
o agregado `Organization` é identificado pelo `TenantId` e gravado em `tenants`. Um segundo
identificador com o mesmo significado exigiria um mapeamento que poderia divergir.

## 2. Modelo de domínio

Pacote `com.guilhermedosantoss.nexus.organizations.domain.organization`. Java puro, sem framework.

| Tipo | Responsabilidade | Regras |
|---|---|---|
| `Organization` | Raiz do agregado | Criada `ACTIVE` na versão 0; `suspend()` e `reactivate()` só entre estados diferentes (repetir é conflito, não silêncio); slug imutável; versão nunca negativa e nunca avançada pelo domínio; igualdade pelo `TenantId`; `toString` sem nome nem slug |
| `OrganizationName` | Nome de exibição | NFC; qualquer sequência de espaço Unicode vira um espaço; sem espaço nas pontas; sem caractere de controle (C0, DEL, C1); sem caractere de direção de texto (U+202A–U+202E, U+2066–U+2069); 1 a 150 code points |
| `OrganizationSlug` | Identificador curto, global e legível | Minúsculas ASCII e dígitos em grupos ligados por um hífen; 3 a 63 caracteres; normalização só por `strip` e minúsculas com `Locale.ROOT`; nada é transliterado |
| `OrganizationStatus` | Estado da própria organização | `ACTIVE`, `SUSPENDED` |

Decisões e por quê:

- **Nomes brasileiros e reais passam como digitados**: acentos, `&`, números, pontuação e escritas
  não latinas. A regra só remove o que nunca é nome (controle), o que engana na exibição (direção
  de texto) e o que faria dois nomes iguais parecerem diferentes (forma Unicode e espaços).
- **Caracteres de direção de texto** são recusados porque reordenam a exibição: um nome mostrado em
  um convite poderia ler diferente do que está gravado.
- **O slug não é transliterado**: "agência" é recusado, não convertido em "agencia", porque um
  palpite poderia colidir com o slug de outra organização. A interface pode sugerir; o domínio não
  adivinha.
- **63 caracteres** é o limite de um rótulo DNS: o slug cabe em caminho de URL, nome de arquivo e
  subdomínio sem escape. Palavras reservadas não são necessárias hoje, porque nenhuma rota usa o
  slug: as rotas usam o identificador.
- **O slug nunca autoriza nada.** O tenant vem do identificador na rota e da membership ativa do
  principal (Blueprint); o slug é só um rótulo.
- **Estados separados (`GOV-15`)**: organização suspensa não é assinatura suspensa ou expirada,
  nem membership revogada, nem identidade desativada. Quem suspende e o que a suspensão bloqueia é
  o `GOV-21`, implementado no `ORG-04` ([suspensão](ORGANIZATION_SUSPENSION.md)).

Erros publicados (os três primeiros respondem por HTTP na criação ou na alteração do nome; o último
não, porque a suspensão não tem rota; ver o [catálogo de erros](../api/ERROR_CATALOG.md)):

| `code` | Categoria | Quando |
|---|---|---|
| `organization.invalid_name` | `INVALID_INPUT` (400) | Nome vazio depois da normalização, longo demais ou com caractere proibido |
| `organization.invalid_slug` | `INVALID_INPUT` (400) | Slug fora do formato |
| `organization.slug_unavailable` | `CONFLICT` (409) | Outra organização já usa o slug |
| `organization.invalid_status_transition` | `CONFLICT` (409) | Suspender uma organização suspensa, ou reativar uma ativa |

O `detail` de cada um é constante e nunca repete o valor recebido.

## 3. Persistência

Changeset `db/changelog/organizations/tenants.sql`, aplicado depois de `identities`.

| Coluna | Tipo | Regra no banco |
|---|---|---|
| `id` | `uuid` | PK; `CHECK` de UUID versão 4 |
| `slug` | `text` | `UNIQUE` global (`tenants_slug_key`); `CHECK` de formato e tamanho (`tenants_slug_valid`) |
| `name` | `text` | `CHECK` com as regras do `OrganizationName` (`tenants_name_valid`), inclusive `IS NFC NORMALIZED` |
| `status` | `text` | `DEFAULT 'ACTIVE'`; `CHECK (status IN ('ACTIVE','SUSPENDED'))` |
| `version` | `bigint` | `DEFAULT 0`; `CHECK (version >= 0)` |
| `created_at` | `timestamptz` | `DEFAULT now()`; definida pelo banco, nunca pelo chamador |

O `ORG-04` acrescentou `suspended_at` e `suspension_reason`, presentes juntas e só enquanto a
organização está suspensa ([suspensão](ORGANIZATION_SUSPENSION.md)).

Índices: só os das constraints (`tenants_pkey`, `tenants_slug_key`). Nenhum índice redundante.

**Paridade entre Java e banco.** As regras de nome e slug existem duas vezes de propósito: o domínio
responde ao usuário com o erro certo, e o banco protege contra qualquer outro caminho de escrita.
`OrganizationConstraintParityIntegrationTest` oferece os mesmos 51 valores (acentos, emojis de 4
bytes, todos os tipos de espaço, controles, direção de texto, limites de tamanho) aos dois lados e
exige respostas idênticas. Mudar um lado sem o outro reprova o build.

**Unicidade do slug decidida pelo banco.** Não existe consulta prévia "o slug está livre?". Duas
criações simultâneas do mesmo slug terminam com uma linha por causa do índice único; a segunda
transação espera a primeira e recebe a violação. O adapter reconhece **somente** a constraint
`tenants_slug_key`, pelo nome que o servidor informa no erro, e a traduz em
`OrganizationSlugUnavailableException`. Qualquer outra falha (chave primária repetida, `CHECK` que
diverge do domínio, policy, conexão) é propagada sem alteração e responde como defeito ou
indisponibilidade.

**Versão.** A coluna é o token de concorrência otimista. A primeira alteração, a do nome (`ORG-03`),
compara e avança a versão no mesmo `UPDATE` (`... where version = :expected ... returning
version`), e a borda HTTP a expõe como `ETag` e a exige em `If-Match`
([espaço de trabalho das organizações](ORGANIZATION_WORKSPACE.md)).

## 4. Isolamento da raiz do tenant

`tenants` não tem `tenant_id`: a chave de isolamento é o próprio `id`. A policy é a canônica,
aplicada a `id`:

```sql
ALTER TABLE public.tenants ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tenants FORCE ROW LEVEL SECURITY;
CREATE POLICY tenants_tenant_isolation ON public.tenants
  FOR ALL TO nexus_app
  USING      (id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  WITH CHECK (id = nullif(current_setting('app.tenant_id', true), '')::uuid);
GRANT SELECT ON public.tenants TO nexus_app;
GRANT INSERT (id, slug, name) ON public.tenants TO nexus_app;
-- ORG-03 (changeset organizations/organization-workspace.sql)
GRANT UPDATE (name, version) ON public.tenants TO nexus_app;
GRANT SELECT (name, slug) ON public.tenants TO nexus_lookup;
```

| Role | Pode | Não pode |
|---|---|---|
| `nexus_app` | Ler a própria organização; inserir `(id, slug, name)` quando a transação está ligada àquele `id`; alterar `name` e `version` da própria organização (`ORG-03`) | Ver ou alterar outra organização; criar outra que não a do contexto; `UPDATE` de `id`, `slug`, `status` ou `created_at`; `DELETE`, `TRUNCATE`; escolher `status`, `version` ou `created_at` ao inserir |
| `nexus_lookup` | `SELECT (id, status, name, slug)`, só para as funções de memberships (`ORG-06`) e de organizações da pessoa (`ORG-03`), declaradas e verificadas | Qualquer outra coluna (versão, datas) e qualquer escrita |
| `nexus_lifecycle` | Dona, sem login, das funções de suspensão (`ORG-04`): ler e alterar o estado e a suspensão da organização da transação, pela policy `tenants_lifecycle` ([suspensão](ORGANIZATION_SUSPENSION.md)) | Nome, slug, inserir ou apagar |
| `PUBLIC` | Nada | Qualquer acesso |

Como uma organização nova é gravada: o chamador gera o `TenantId`, abre a transação de tenant
ligada a ele (`TenantTransactionRunner`) e insere a linha; o `WITH CHECK` só aceita a linha cujo
`id` é o tenant da transação. Sem contexto, nada é visível; com contexto malformado, a consulta
falha (`22P02`) em vez de casar com algo.

**Resolvido no `ORG-02`** ([provisionamento](ORGANIZATION_PROVISIONING.md), seção 2) com a estratégia
da seção 4.1, sem ADR novo. O problema era este: só o módulo `access` cria `TenantContext`, e o faz
depois de validar a membership. No provisionamento a membership ainda não existe. O `ORG-02` precisava de uma
forma, dentro de `access`, de abrir o contexto de um tenant **recém-gerado** para a identidade
autenticada, sem que isso servisse para entrar em um tenant existente. A estratégia
recomendada está na seção 4.1.

### 4.1 Primeira organização sem membership: estratégia recomendada para o `ORG-02`

Análise de 2026-12-21, **implementada no `ORG-02`** (em `main`) como descrita, com uma diferença: o
registro de idempotência guarda a organização criada em `organization_id`, e o replay não abre a
organização existente ([provisionamento](ORGANIZATION_PROVISIONING.md), seção 4).

| Aspecto | Recomendação | Por quê |
|---|---|---|
| Origem do identificador | O `TenantId` é gerado pelo servidor (UUID v4 aleatório) dentro do caso de uso, nunca recebido do cliente | Um identificador escolhido pelo chamador poderia mirar uma organização existente |
| Abertura do contexto | Uma operação de `access` dedicada ao provisionamento, que **não recebe identificador**: gera o novo `TenantId` e devolve o contexto ligado a ele e à identidade autenticada | Sem parâmetro de tenant, ela não serve para entrar em organização alguma que já exista; o caminho comum (com membership) continua sendo o único para tenants existentes |
| Vínculo com a identidade | `IdentityId` vem da sessão do BFF (registrada no login, `IAM-04`), nunca do corpo da requisição | A organização nasce com dono comprovado |
| Fronteira transacional | Uma transação do `TenantTransactionRunner` ligada ao novo id: `tenants`, membership `OWNER`, assinatura FREE, consumo inicial, auditoria e o registro de idempotência | Tudo ou nada; nenhuma organização sem dono, nenhum dono sem organização |
| Idempotência | `provisioning_requests` com chave `(identity_id, operation, idempotency_key)`; repetição com o mesmo comando devolve a organização já criada pela função de lookup restrita do ADR-014; comando diferente com a mesma chave: `409` | Duplo clique, retry e timeout não criam duas organizações |
| Rollback | Qualquer falha (slug ocupado, constraint, banco) desfaz a transação inteira; o slug ocupado vira `409 organization.slug_unavailable` | Não sobra linha parcial em nenhuma tabela |
| Autorização | Qualquer identidade autenticada pode criar a primeira organização; limite de criação por identidade e limitação de taxa entram com `SEC-02` | O onboarding não pode depender de convite |
| Compatibilidade com RLS | Nada muda nas policies: o `WITH CHECK` de `tenants` aceita só a linha cujo `id` é o tenant da transação, e as tabelas filhas exigem o mesmo tenant | A garantia vem do banco, não do caso de uso |

Testes que o `ORG-02` precisa ter: a operação de provisionamento não aceita identificador; tentar
inserir uma organização ou membership com outro id falha (`42501`); falha no meio desfaz tudo;
repetição idempotente devolve a mesma organização; mesma chave com outro comando é `409`; duas
criações simultâneas com a mesma chave terminam com uma organização; slug ocupado não deixa
resíduo; o contexto de provisionamento não lê nenhuma outra organização.

### 4.2 Regra nominal no verificador

`TenantIsolationCatalog` trata toda tabela sem `tenant_id` como global e exige declaração. `tenants`
não é global, então recebeu uma regra **nominal** (`TenantRootDeclaration.APPLICATION`): exatamente
uma tabela, pelo nome, com exatamente estes grants da runtime (`SELECT`, `INSERT(id)`,
`INSERT(slug)`, `INSERT(name)` e, desde o `ORG-03`, `UPDATE(name)` e `UPDATE(version)`). O que
`nexus_lookup` e `nexus_lifecycle` leem ou alteram está em `ApprovedLookupAccess` e
`ApprovedOperatorAccess`.

| Regra | O que detecta |
|---|---|
| `RLS_NOT_ENABLED`, `RLS_NOT_FORCED`, `OWNER_NOT_MIGRATION_ROLE` | As mesmas proteções de toda tabela tenant-scoped |
| `MISSING_TENANT_POLICY`, `NON_CANONICAL_TENANT_POLICY` | Policy ausente, sem `WITH CHECK`, para `PUBLIC`, permissiva a mais ou com condição que não isola |
| `RUNTIME_PRIVILEGE_NOT_ALLOWED` | Qualquer grant da runtime fora da declaração: `UPDATE` da tabela ou de outra coluna, `DELETE`, `TRUNCATE`, `INSERT(status)` |
| `PRIVILEGE_GRANTED_TO_PUBLIC`, `PRIVILEGE_FOR_UNEXPECTED_ROLE` | Grant para `PUBLIC` ou para outra role, inclusive `nexus_lookup`, fora do que essas declarações aprovam |
| `TENANT_ROOT_WITH_TENANT_ID` | Raiz com coluna `tenant_id` (identificador duplicado) |
| `TENANT_ROOT_KEY_NOT_ID` | Chave que não é exatamente `(id uuid)`: composta, em outra coluna ou de outro tipo |
| `TENANT_ROOT_DECLARED_GLOBAL` | A raiz também declarada como global |
| `TENANT_ROOT_MISSING` | Declaração de uma raiz que não existe |
| `UNDECLARED_GLOBAL_TABLE` | Outra tabela com a forma da raiz, sem declaração: a exceção não é reutilizável |

`TenantRootCatalogIntegrationTest` cria uma tabela quebrada por desvio e exige exatamente a regra
esperada, e nada para a tabela conforme.

## 5. Evidências

| Evidência | Resultado |
|---|---|
| Testes unitários do domínio (nome, slug, agregado) | 56 testes, 0 falhas |
| Integração: isolamento da raiz como `nexus_app` (A/B, sem contexto, contexto inválido, `WITH CHECK`, sem `UPDATE`/`DELETE`/`TRUNCATE`, rollback, sessão reutilizada, concorrência, outras roles) | 11 testes, 0 falhas |
| Integração: repositório (ida e volta, slug ocupado, outra violação única, 4 criações simultâneas do mesmo slug, guarda de transação, estado suspenso) | 10 testes, 0 falhas |
| Integração: paridade Java e banco | 2 testes, 0 falhas |
| Integração: verificador da raiz | 5 testes, 0 falhas |
| Mutações aplicadas e reprovadas | 9 de 9 (sem `FORCE`, `UPDATE` concedido, `USING (true)`, toda duplicidade vira slug, sem guarda, `CHECK` sem direção de texto, slug com 2 caracteres, `INSERT(status)`, leitura do `nexus_lookup`) |
| Upgrade a partir do schema da `main` em execução | 1 changeset aplicado, 4 anteriores preservados, identidades existentes intactas |
| Reexecução | 0 changesets aplicados |
| Falha no meio do changeset (banco descartável) | Nada criado: tabela ausente e nenhuma policy |
| Sonda como `nexus_app` no ambiente em execução | Sem contexto: 0 linhas; A vê só A (`ACTIVE`, versão 0); criar outra: `42501`; `UPDATE`: `42501` |
| Smoke test HTTP | 27 de 27 |

## 6. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| `OrganizationId` separado do `TenantId` | Dois identificadores para a mesma coisa, com mapeamento que pode divergir |
| `tenants` como tabela global com `SELECT` para a runtime | Toda organização leria todas as outras: nomes, slugs e estados de clientes |
| Consultar o slug antes de inserir | Corrida entre consulta e inserção; o índice único decide sem janela |
| Tratar toda `DataIntegrityViolationException` como slug ocupado | Esconderia defeitos reais atrás de uma mensagem plausível |
| Lista genérica de "tabelas especiais" no verificador | A próxima tabela sem classificação entraria na lista sem revisão |
| `UPDATE` já concedido para a futura administração | Privilégio sem uso; entra com a capacidade que precisa dele |
| Transliterar o slug | Palpites colidem; a sugestão é papel da interface |

## 7. Trade-offs e riscos residuais

- **Existência de slug revelada.** Responder "slug ocupado" diz que alguma organização usa aquele
  slug, e nada mais. Todo sistema com identificador global único revela isso. Sondagem sistemática
  é tratada por limitação de taxa (`SEC-02`).
- **Caracteres invisíveis sem efeito de direção**, como U+200B, são aceitos nos dois lados. Dois
  nomes podem parecer iguais; o nome não é único nem autoriza nada, então o risco é de exibição.
  Análise de 2026-12-21 (seção 7.1).
- **Contexto de provisionamento**: resolvido no `ORG-02` (seção 4). Até então, só testes criavam
  organizações.

### 7.1 Caracteres invisíveis no nome: análise e recomendação

| Dimensão | Impacto de aceitar U+200B |
|---|---|
| Experiência do usuário | "Lume" e "Lu\u200Bme" aparecem iguais na tela |
| Ambiguidade visual | Duas organizações podem parecer ter o mesmo nome em listas e convites |
| Suporte | Um atendente não distingue as duas pelo nome; precisa do slug ou do id |
| Auditoria | Sem impacto na integridade: a auditoria registra o `id` da organização, nunca o nome como chave |
| Pesquisa | Uma busca por "Lume" não encontra "Lu\u200Bme" sem normalizar a consulta |
| Identificação | Nenhum: o nome não é único e não autoriza nada; identificam a organização o `id` e o slug ASCII |

Nem todo caractere de largura zero é dispensável: U+200C e U+200D (ZWNJ e ZWJ) fazem parte da
escrita correta de idiomas como persa e de línguas indianas, e de sequências de emoji. Já U+200B
(espaço de largura zero), U+2060 (word joiner) e U+FEFF (BOM no meio do texto) não têm papel
linguístico num nome de empresa.

**Recomendação:** não alterar agora. A regra atual cumpre os requisitos aprovados e o risco é
de exibição, mitigado porque toda identificação usa `id` e slug. Se o responsável quiser
eliminar a ambiguidade, a mudança localizada é recusar só U+200B, U+2060 e U+FEFF, nos dois lados:
um changeset novo que troca `tenants_name_valid` (o changeset aplicado é imutável), a mesma
classe no `OrganizationName`, e novos valores no teste de paridade. Organizações já gravadas com
esses caracteres precisariam de migração de dados antes da troca. Até lá, a interface deve mostrar
o slug ao lado do nome sempre que houver escolha entre organizações.

## 8. O que quebra se alguém mudar

| Mudança | Consequência | O que pega |
|---|---|---|
| Regra de nome ou slug em um só lado | Banco recusa o que o domínio aceitou, ou o contrário | Teste de paridade |
| Remover `FORCE`, mudar a policy ou conceder privilégio | Organização visível ou alterável por outra | Verificador nominal e testes de isolamento |
| Tratar outra constraint como slug ocupado | Defeito mascarado como conflito | `anyOtherUniqueViolationIsNotReportedAsATakenSlug` |
| Remover a guarda de transação | Leitura fora da transação parece "não encontrado" | `theRepositoryRefusesToRunOutsideTheTransactionOfTheOrganizationNamed` |
| Editar o changeset aplicado | Checksum do Liquibase falha em todo ambiente | Liquibase; a correção é um changeset novo |
