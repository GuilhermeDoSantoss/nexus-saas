# Autorização por papel: a matriz de permissões

> **English summary.** `ACC-01` adds the second of the three checks of ADR-005: after the tenant
> access resolver proved an active membership in an active organization, the `PermissionGuard`
> answers whether the member's role in that organization allows the action. The answer comes from
> one table, `RolePermissionMatrix`, in the domain of `access`: 21 actions × 5 roles, every cell
> written explicitly (allowed, denied, or allowed under a condition on the resource), no role
> hierarchy, nothing derived from enum order, and construction fails if any cell is missing.
> Conditional cells (a project the member is assigned to, a task it is responsible for, a target
> that is not an OWNER, a granted role that is not OWNER) are evaluated centrally from facts the
> use case verified; a missing fact satisfies nothing. Points the product owner has not decided
> (`GOV-05`) are denied. A denial is `403 authorization.permission_denied`, with a constant detail.
> The matrix reads nothing from the database and keeps no state.

**Estado:** implementado e testado na branch `feat/role-based-access-control`, publicado em PR
contra a `main`; **não integrado** até o merge. Nenhum caso de uso de negócio usa a matriz ainda:
projetos, tarefas, membros e pagamentos trarão os seus. A prova HTTP usa rotas que existem só no
contexto de teste.

<p align="center">
  <a href="diagrams/rendered/36-restricted-membership-lookup.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/36-restricted-membership-lookup.dark.svg">
      <img src="diagrams/rendered/36-restricted-membership-lookup.light.svg" width="760" alt="Da requisição aos dados isolados da organização. A pessoa faz login; a sessão do BFF guarda emissor, sujeito e identidade. A requisição nomeia uma organização na rota. O TenantAccessResolver confirma a membership ativa em organização ativa e entrega o contexto com o papel efetivo. A matriz de permissões decide se o papel permite a ação; sem permissão, 403. O caso de uso de negócio, planejado, verifica os fatos do recurso e as invariantes, e o TenantTransactionRunner liga a organização à transação, cujas policies de RLS mostram só as linhas dela.">
    </picture>
  </a>
</p>

Fonte e variantes: [índice dos diagramas](diagrams/README.md), visão 36.

## 1. Onde a matriz começa e onde termina

| Pergunta | Quem responde | Estado |
|---|---|---|
| Quem é a pessoa? | Login do BFF, sessão no servidor | Implementado (`IAM-02`) |
| Ela é membro ativo desta organização ativa, com que papel? | `TenantAccessResolver` | Implementado (`ISO-06`) |
| **Este papel permite esta ação?** | **`PermissionGuard` e `RolePermissionMatrix`** | **Este PR** (`ACC-01`) |
| Neste recurso específico? | Matriz, com os fatos que o caso de uso verificou | Este PR (avaliação); fatos com cada capacidade |
| As invariantes do negócio continuam válidas? | O caso de uso, na própria transação | Com cada capacidade (`ACC-02`, projetos, tarefas) |
| Que linhas a transação enxerga? | `TenantTransactionRunner` + RLS | Implementado (`ISO-01`, `ISO-02`) |

**A matriz decide papel × ação, e as condições sobre o recurso a partir de fatos.** Ela não lê o
banco, não conhece projetos nem tarefas, e não garante invariantes que dependem de outras linhas:
"nunca remover o último OWNER" (I1), "o responsável por uma tarefa é membro do projeto" (I7) e a
validade de um convite são do caso de uso que muda os dados, dentro da transação, com lock quando
houver concorrência.

## 2. Matriz implementada

Legenda: ✅ permitido · ❌ negado · 🔸 permitido só com a condição indicada. Organização suspensa:
tudo negado antes da matriz (`403 tenant.suspended`, `ISO-06`).

### 2.1 Organização, plano e pagamentos

| Ação (`Permission`) | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| `ORGANIZATION_UPDATE_SETTINGS` | ✅ | ❌ | ❌ | ❌ | ❌ |
| `PLAN_READ_USAGE` | ✅ | ❌ ᴾ | ❌ ᴾ | ❌ ᴾ | ❌ ᴾ |
| `PLAN_SUBSCRIBE` | ✅ | ❌ | ❌ | ❌ | ❌ |
| `PAYMENT_READ` | ✅ | ❌ ᴾ | ❌ | ❌ | ❌ |
| `AUDIT_READ` | ✅ | ✅ | ❌ | ❌ | ❌ |

### 2.2 Membros e convites

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| `MEMBER_LIST` | ✅ | ✅ | ❌ ᴾ | ❌ ᴾ | ❌ ᴾ |
| `INVITATION_CREATE` | 🔸 G ᴾ | 🔸 G | ❌ | ❌ | ❌ |
| `INVITATION_REVOKE` | ✅ | 🔸 G | ❌ | ❌ | ❌ |
| `MEMBER_CHANGE_ROLE` | 🔸 G ᴾ | 🔸 T + G | ❌ | ❌ | ❌ |
| `MEMBER_REMOVE` | ✅ | 🔸 T | ❌ | ❌ | ❌ |

### 2.3 Projetos e tarefas

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| `PROJECT_CREATE` | ✅ | ✅ | ✅ | ❌ | ❌ |
| `PROJECT_READ` | ✅ | ✅ | 🔸 P | 🔸 P | 🔸 P |
| `PROJECT_UPDATE` | ✅ | ✅ | 🔸 P | ❌ | ❌ |
| `PROJECT_ARCHIVE` | ✅ | ✅ | 🔸 P | ❌ | ❌ |
| `PROJECT_MANAGE_MEMBERS` | ✅ | ✅ | 🔸 P | ❌ | ❌ |
| `PROJECT_READ_HISTORY` | ✅ | ✅ | 🔸 P | ❌ | ❌ |
| `TASK_READ` | ✅ | ✅ | 🔸 P | 🔸 P | 🔸 P |
| `TASK_CREATE` | ✅ | ✅ | 🔸 P | ❌ ᴾ | ❌ |
| `TASK_UPDATE` | ✅ | ✅ | 🔸 P | ❌ | ❌ |
| `TASK_ASSIGN` | ✅ | ✅ | 🔸 P | ❌ | ❌ |
| `TASK_UPDATE_PROGRESS` | ✅ | ✅ | 🔸 P | 🔸 P + R | ❌ |

**Condições.** **P**: o membro está atribuído ao projeto (N4). **R**: o membro é o responsável pela
tarefa (N5). **T**: o membro alvo não é OWNER (N2). **G**: o papel concedido não é OWNER (N1, N2).

**ᴾ Pendente de decisão (`GOV-05`), negado até lá:** listar membros por quem não os administra
(Q2), ler plano e consumo por quem não é OWNER, MEMBER criar tarefa (Q3), OWNER conceder OWNER, isto
é, mais de um OWNER (Q4), ADMIN ler pagamentos (Q5). As recomendações estão na seção 7.

## 3. Como um caso de uso usa a matriz

```java
// Inside a future use case, after the controller received a resolved TenantAccess.
guard.require(access, Permission.MEMBER_CHANGE_ROLE,
    ResourceFacts.roleChange(targetMembership.role(), requestedRole));   // facts read in the transaction
```

- **Fatos, nunca conclusões.** O caso de uso informa o que verificou no banco ("o alvo é ADMIN",
  "estou atribuído ao projeto"); a regra que transforma fato em decisão fica na matriz.
- **Fato ausente nega.** `ResourceFacts.none()` numa célula condicional é `DENIED_FOR_RESOURCE`:
  uma permissão condicional nunca vira irrestrita por esquecimento.
- **`require` ou `decide`.** `require` lança `PermissionDeniedException` (`403`) para qualquer
  recusa. `decide` devolve `ALLOWED`, `DENIED_FOR_ROLE` ou `DENIED_FOR_RESOURCE`, para o módulo dono
  do recurso responder `404` a um projeto que o membro não pode ver (ADR-005).
- **O papel vem só do `TenantAccess`.** O resolvedor lê o papel da membership desta organização,
  nesta requisição. Não existe outra entrada de papel: nada do JSON, de cabeçalho, de claim ou do
  navegador.

## 4. Desenho

| Elemento | Onde | Por quê |
|---|---|---|
| `Permission`, `ResourceFacts`, `AuthorizationDecision` | `shared.domain.authorization` | Vocabulário para qualquer módulo formular a pergunta; Java puro |
| `PermissionGuard`, `PermissionDeniedException` | `shared.application.usecase` | Contrato chamado por use cases e controllers de todos os módulos |
| `RolePermissionMatrix`, `Rule`, `Condition` | `access.domain.authorization` | A única autoridade; Java puro, sem Spring |
| `DefaultPermissionGuard` | `access.application.usecase` | Liga o papel do `TenantAccess` à matriz |
| Wiring | `access.adapter.config.TenantAccessConfiguration` | Nenhum módulo além do `bootstrap` depende de `access` (regra ArchUnit) |

**Papéis.** `TenantRole` (`shared.domain.tenant`) é o papel do contrato de autorização;
`MembershipRole` (`organizations.domain.membership`) é o papel gravado na membership, domínio
privado de `organizations`. Os dois são necessários para que `access` não dependa do domínio de
outro módulo; o lookup converte um no outro por nome, explicitamente, e um teste de paridade falha
se divergirem. Nenhuma terceira representação foi criada.

**Forma da matriz.** Uma linha por ação, uma célula explícita por papel, escrita como tabela no
código (`EnumMap<Permission, EnumMap<TenantRole, Rule>>`). A construção falha se faltar uma ação ou
um papel: incluir uma `Permission` nova sem classificá-la derruba a aplicação na inicialização e o
build nos testes. Sem hierarquia, sem herança e sem `ordinal()`: o OWNER pode algo porque a célula
diz, não porque "está acima". Prova de que não há hierarquia: o OWNER **não** pode conceder OWNER
enquanto a Q4 estiver aberta, e o ADMIN pode agir sobre outro ADMIN.

## 5. Erros

| Situação | Resposta | `code` |
|---|---|---|
| Sem sessão | `401` | `auth.authentication_required` |
| Sem membership ativa, organização inexistente ou de terceiros | `404` | `tenant.not_found` |
| Organização suspensa | `403` | `tenant.suspended` |
| Escrita do navegador sem token CSRF | `403` | `auth.csrf_rejected` (antes da matriz) |
| Papel não permite a ação, ou condição sobre o recurso não satisfeita | `403` | `authorization.permission_denied` |
| Recurso fora do alcance de leitura do membro (projeto não atribuído) | `404` proposto (decisão de cada módulo com `decide`) | do módulo dono |
| Banco indisponível | `503` | `platform.dependency_unavailable` |

O `detail` da recusa é constante e não cita ação, papel nem identificador. A recusa é registrada
em `WARN` pelo registro existente dos problemas HTTP, com `code` e o padrão da rota (que identifica
a ação), sem identificador de pessoa ou de organização: nada de alta cardinalidade.

## 6. Desempenho e concorrência

A decisão são dois acessos a `EnumMap` e no máximo dois testes de fato, sem alocação e sem banco. A
matriz é construída uma vez, imutável (mapas não modificáveis, regras com conjuntos imutáveis) e
segura para leitura concorrente sem sincronização. A única consulta ao banco da autorização é a do
resolvedor (uma instrução por requisição, `ISO-06`); a matriz não acrescenta nenhuma.

## 7. Pendências de produto e recomendação

| # | Questão (`GOV-05`) | Implementado | Recomendação |
|---|---|---|---|
| Q2 | Quem lista membros além de OWNER e ADMIN? | Só OWNER e ADMIN | MANAGER e MEMBER listam (precisam escolher responsáveis); VIEWER não |
| — | Quem lê plano e consumo? | Só OWNER | Todos os papéis leem (mostra limite antes de criar projeto); escrita continua do OWNER |
| Q3 | MEMBER cria tarefa? | Não | Manter não no P0 |
| Q4 | Mais de um OWNER? | OWNER não concede OWNER | Permitir, com a invariante do último OWNER no `ACC-02` |
| Q5 | ADMIN lê pagamentos? | Não | Manter não (`GOV-16`: sem operação financeira) |

Cada recomendação aprovada vira uma célula alterada na matriz e no teste que a fixa, no mesmo PR.

## 8. Evidências

| Evidência | Onde |
|---|---|
| 105 células × 3 perguntas (sem fatos, fatos que satisfazem, fatos que violam cada condição) contra uma tabela esperada escrita à mão a partir deste documento, mais 13 cenários nomeados: 328 casos | `RolePermissionMatrixTest` |
| Papel de cada organização, `require` com recusa constante, entradas nulas | `DefaultPermissionGuardTest` (4) |
| PostgreSQL real com o resolvedor: OWNER em A e MEMBER em B, troca A → B → A, C revogada e D sem vínculo, ADMIN e o OWNER, papel alterado entre operações, revogação, acesso de A não opera em B | `TenantPermissionIntegrationTest` (7) |
| HTTP com login real e rotas de teste: `204`/`200` permitidos, `403 authorization.permission_denied`, `404`, `403 tenant.suspended`, `401`, CSRF antes da matriz, promoção e rebaixamento entre requisições | `PermissionHttpIntegrationTest` (7) |
| Mutações: 9 de 9 reprovadas | Registro no checklist |

## 9. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Hierarquia de papéis (`ordinal()`, "papel superior herda") | Concede por posição e esconde as exceções que o produto já tem: o OWNER não concede OWNER enquanto a Q4 estiver aberta, o ADMIN não faz nada financeiro, e um papel novo herdaria permissões sem revisão |
| `if (role == ...)` nos casos de uso | Regras espalhadas e duplicadas; impossível testar a matriz inteira |
| Spring Security (`@PreAuthorize`, `hasRole`) | Prende a decisão à borda HTTP e ao framework; a mesma ação precisa da mesma regra no BFF e na API de integração, e a matriz é domínio |
| Permissões no banco | Sem requisito de configuração por cliente; uma mudança de segurança passaria a não ter revisão nem teste |
| Motor de regras ou ABAC genérico | Complexidade sem necessidade; quatro condições cobrem as notas N1 a N5 |
| Lista de condições "satisfeitas" informada pelo chamador | O chamador concluiria a regra; com fatos tipados, a regra fica na matriz |

## 10. O que quebra se alguém mudar

| Mudança | Consequência | O que detecta |
|---|---|---|
| Alterar uma célula | Concessão ou recusa diferente do produto | Teste da tabela esperada (3 perguntas por célula); mutações |
| Incluir uma `Permission` sem linha | Aplicação não sobe; build falha | Construção da matriz; teste de completude |
| Tratar fato ausente como satisfeito | Permissão condicional vira irrestrita | 28 testes reprovam a mutação |
| Ler o papel de outro lugar que não o `TenantAccess` | Papel de outra organização ou do cliente | Testes de guard, banco e HTTP; mutação |
| `require` deixar passar `DENIED_FOR_RESOURCE` | Condição ignorada | Testes de guard e de banco; mutação |
