# ADR-005 — RBAC contextual por tenant e por recurso

- **Status:** Proposto. A matriz foi aprovada em `GOV-16` (2026-12-20) e `GOV-25` (2026-12-22) e
  implementada no `ACC-01`; o aceite formal deste ADR continua em `GOV-11`
- **Data:** 2026-12-20
- **Capacidades afetadas:** Memberships, Roles & Invitations; Project e Task Management; Payments;
  Audit Trail
- **Prioridade:** P0

## Contexto

Uma identidade pode participar de várias organizações com papéis diferentes. Dentro de uma
organização, alguns papéis só alcançam os projetos a que foram atribuídos. A autorização precisa
ser única para BFF e API de integração, negar por padrão e resistir a escalada de privilégios e a
acesso horizontal (BOLA/IDOR).

## Decisão

Autorização em **três verificações sucessivas**, todas no backend, na camada de aplicação:

1. **Contexto de tenant** — o `TenantAccessResolver` (implementado em `access`) confirma que o
   principal tem membership `ACTIVE` na organização da rota e que a organização está `ACTIVE`.
   Sem membership ativa → `404`. Membership ativa em organização `SUSPENDED` → `403` com `code`
   estável de organização suspensa, para leituras e mutações (decisão `GOV-15`, 2026-12-20;
   ver [máquinas de estado](../architecture/data/state-machines.md)).
2. **Permissão do papel** — matriz estática `Role → Set<Permission>` no domínio de `access`.
   Permissão ausente → `403`. O que não está na matriz é negado.
3. **Escopo do recurso** — política do módulo dono do recurso (ex.: `ProjectAccessPolicy` em
   `projects`) combina papel e atribuição. Recurso inexistente, de outro tenant ou fora do
   escopo de leitura do principal → `404`.

Controllers não decidem autorização. Anotações de segurança por método não são usadas como
mecanismo principal, para que as duas superfícies HTTP compartilhem exatamente a mesma decisão.

### Fronteira entre `access` e `organizations`

O Blueprint v3.1 atribui a `organizations` o tenant, a identidade global, a membership e o
convite, e a `access` o principal (issuer + subject), a matriz de permissões e o tenant
resolver, com "portas [que] consultam membership". Para cumprir essa divisão sem ciclo entre
módulos:

- `access` declara uma porta de saída para "membership ativa desta identidade neste tenant"; o
  adapter dessa porta chama um use case de `organizations`, dono da tabela e do lookup restrito
  (ADR-002). `access` não tem tabelas.
- O contrato que os outros módulos enxergam (`TenantAccessResolver`, guarda de permissão,
  `TenantContext` e o vocabulário de permissões) fica em `shared.application`; `access` o
  implementa e o `bootstrap` faz a ligação. Nenhum módulo de negócio importa `access`,
  inclusive `organizations`, que precisa de autorização para convidar e alterar papéis.
- A decisão continua única: só `access` responde "este papel tem esta permissão?".

Este mecanismo é derivado da tabela de módulos do blueprint. A primeira verificação, o contexto de
tenant, está implementada no `ISO-06` ([resolução do tenant](../architecture/TENANT_ACCESS_RESOLUTION.md)),
com uma diferença de colocação: `access` chama diretamente o use case publicado por
`organizations`, sem porta própria que só repassaria a chamada. As regras ArchUnit previstas estão
no build: grafo acíclico, nenhum módulo além do `bootstrap` depende de `access`, só `access` cria
`TenantContext` e `AuthenticatedIdentity`. A segunda verificação está implementada no `ACC-01`
([autorização por papel](../architecture/AUTHORIZATION.md)): `PermissionGuard` no `shared`, `RolePermissionMatrix` no domínio de `access`, cada
célula explícita, sem hierarquia de papéis. As condições sobre o recurso da terceira verificação são
avaliadas pela matriz a partir de fatos que o caso de uso verifica; o levantamento desses fatos e as
invariantes chegam com cada capacidade. Detalhe em
[`ARCHITECTURE.md`, seção 3.4](../architecture/ARCHITECTURE.md#34-autorização-entre-módulos-sem-ciclo).

### Matriz proposta

| Permissão | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Ler dados da organização, plano e consumo | ✔ | ✔ | ✔ | ✔ | ✔ |
| Alterar configurações da organização | ✔ | — | — | — | — |
| Contratar PRO e criar pagamento | ✔ | — | — | — | — |
| Consultar pagamentos | ✔ | — | — | — | — |
| Listar membros | ✔ | ✔ | ✔ | ✔ | — |
| Criar e revogar convites | ✔ | ✔¹ | — | — | — |
| Alterar papel e remover membro | ✔² | ✔¹ | — | — | — |
| Criar projeto | ✔ | ✔ | ✔ | — | — |
| Ler projeto | todos | todos | atribuídos | atribuídos | atribuídos |
| Atualizar, arquivar e atribuir membros ao projeto | todos | todos | atribuídos | — | — |
| Criar, atualizar e atribuir tarefas | todos | todos | atribuídos | — | — |
| Atualizar tarefa atribuída a si | ✔ | ✔ | ✔ | ✔³ | — |
| Ler tarefas | conforme leitura do projeto | | | | |
| Consultar auditoria | ✔ | ✔ | — | — | — |

¹ ADMIN concede e gerencia qualquer papel que não seja `OWNER` (`ADMIN`, `MANAGER`, `MEMBER` e
`VIEWER`), inclusive outro `ADMIN`; nunca atua sobre um `OWNER` nem concede `OWNER`.
² Nunca deixando a organização sem `OWNER`.
³ `MEMBER` altera status e campos de progresso; não reatribui nem move a tarefa de projeto.

### Conciliação com a matriz P0 do Blueprint v3.1

Texto do blueprint: "OWNER: plano, gestão de membros e todos os projetos; ADMIN: convites,
membros não-owner, projetos e auditoria; MANAGER: cria/gerencia projetos e tarefas; MEMBER: lê
projetos atribuídos e atualiza tarefas atribuídas; VIEWER: leitura dos projetos permitidos.
Impedir remover o último OWNER; ações não listadas são negadas."

| Ponto | Blueprint | Matriz proposta acima | Situação |
|---|---|---|---|
| OWNER, MEMBER, VIEWER, último OWNER, deny-by-default | Conforme texto | Igual | Coberto |
| OWNER: organização, pagamentos e auditoria | A linha de RBAC lista "plano, gestão de membros e todos os projetos"; não cita configurações da organização nem auditoria (o checkout do blueprint já exige `OWNER` para pagamentos) | Permitidos ao `OWNER` | **Decidido em 2026-12-20 (`GOV-16`):** o alcance do `OWNER` inclui gestão da organização, pagamentos e consulta de auditoria |
| ADMIN sobre membros | "membros não-owner" (inclui outros ADMIN) | Qualquer membro cujo papel atual não seja `OWNER`, inclusive outro `ADMIN`; concede `ADMIN`, `MANAGER`, `MEMBER` e `VIEWER`; nunca `OWNER` | **Decidido em 2026-12-20 (`GOV-16`):** leitura literal do blueprint. A restrição anterior (ADMIN não atuava sobre ADMIN) foi retirada |
| ADMIN sobre plano e pagamentos | Não listado para o ADMIN | Negado: não contrata plano nem executa operação financeira | **Decidido em 2026-12-20 (`GOV-16`)**; igual ao blueprint |
| MANAGER sobre projetos e tarefas | "cria/gerencia projetos e tarefas", sem qualificador | Cria; gerencia apenas os projetos que gerencia (aqueles a que está atribuído; quem cria é atribuído automaticamente) e as tarefas desses projetos | **Decidido em 2026-12-20 (`GOV-16`):** leitura restritiva confirmada pelo responsável. É mais restritiva que o texto literal do blueprint |
| Listar membros, ler plano e consumo | Não listado | Listar: OWNER, ADMIN e MANAGER com papel e status, MEMBER só na visão de colaboração, VIEWER não; plano e consumo: todos os papéis | **Decidido em 2026-12-22 (`GOV-25`)**, junto com mais de um OWNER (só OWNER concede OWNER), MEMBER sem criar tarefa e ADMIN sem pagamentos |
| Operador da plataforma | "operador sem acesso implícito" | Não existe papel de operador; ver regra abaixo | Coberto com ajuste nesta revisão |

`GOV-16` foi decidida pelo responsável pelo projeto em 2026-12-20, sempre com deny-by-default:
OWNER — gestão da organização, de membros e de projetos, assinatura, pagamentos e auditoria;
ADMIN — convites, membros não-owner, projetos da organização e auditoria, sem contratação de
plano, sem operações financeiras e sem promoção a OWNER; MANAGER — cria projetos e administra os
projetos que gerencia e as tarefas deles, sem administração global e sem operações financeiras;
MEMBER — lê projetos atribuídos e atualiza tarefas atribuídas; VIEWER — lê projetos autorizados,
sem mutação de negócio. `ACC-01` implementa a matriz com esses alcances ([autorização por papel](../architecture/AUTHORIZATION.md)); os pontos que o
`GOV-16` deixava abertos (Q2 a Q5 e a leitura de plano e consumo) foram decididos no `GOV-25` e estão na
matriz.

A leitura restritiva do MANAGER é a única diferença para o texto literal do blueprint e segue o
menor privilégio: ampliar um acesso depois é compatível; reduzi-lo depois quebra quem já o usa.
As extensões que o blueprint não lista — listar membros, ler plano e consumo — e as questões Q2 a
Q5 foram decididas no `GOV-25`; Q6 e Q7 da [matriz de acesso](../product/ACCESS_CONTROL_MATRIX.md),
em 2026-12-24 (`GOV-05`).

Regras complementares propostas:

- **Operador sem acesso implícito** (blueprint): não existe papel de plataforma que enxergue ou
  altere dados de um tenant. Quem opera a plataforma só acessa uma organização se tiver uma
  membership nela, como qualquer identidade; suspender uma organização é ação operacional fora
  da API de negócio, registrada em runbook (efeito da suspensão decidido em `GOV-15`; ator e contrato,
  em `GOV-21`: operador registrado, por runbook, implementado no `ORG-04`). Acesso direto ao
  banco com privilégio administrativo fica fora do alcance do RLS e é tratado como risco operacional (modelo de
  ameaças).

- Quem cria um projeto como `MANAGER` é atribuído a ele automaticamente.
- Ninguém concede papel superior ao próprio; ninguém eleva o próprio papel.
- O responsável por uma tarefa precisa ter membership `ACTIVE` e estar atribuído ao projeto.
- Service principals (M2M) recebem o conjunto de permissões resultante da interseção entre os
  scopes do token e o vínculo registrado para o tenant.

### Invariantes protegidas também no banco

- Último `OWNER`: a remoção ou o rebaixamento ocorre com lock nas memberships `OWNER` do tenant,
  para que duas operações concorrentes não removam os dois últimos.
- Uma membership por identidade em cada tenant: `PRIMARY KEY (tenant_id, identity_id)` em
  `memberships`, como define o blueprint.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Papéis globais no Keycloak | Sem tabela própria | Papel não é por organização; revogação tardia | Não atende multi-organização |
| Permissões configuráveis por tenant (papéis customizados) | Flexibilidade | Complexidade de produto e de teste sem demanda | Fora do P0 |
| ABAC ou motor de políticas externo | Regras ricas | Mais uma peça para operar e depurar | P2, mediante necessidade real |
| ACL por recurso | Granularidade máxima | Volume de dados e custo de consulta | A atribuição a projeto cobre a necessidade atual |
| `@PreAuthorize` nos controllers | Declarativo | Duplicação entre BFF e API; regra fora do alcance de teste unitário do use case | Decisão única na aplicação é mais segura |

## Consequências

- Positivas: decisão única, testável sem HTTP; matriz legível por produto; negação por padrão.
- Negativas: a matriz é código, logo alterá-la exige deploy; a política de escopo vive em mais
  de um módulo (cada dono de recurso), o que exige disciplina de nomenclatura e testes.
- Diferença `403` × `404`: `403` somente quando o principal já é membro do tenant e o recurso é
  visível a ele; nos demais casos `404`, para não confirmar existência.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Adicionar permissão a um papel | Ampliação silenciosa de acesso | Teste parametrizado que fixa a matriz completa (papel × permissão) |
| Pular a verificação de escopo em um use case novo | IDOR dentro do tenant | Testes de acesso horizontal por recurso; item obrigatório de code review |
| Permitir que `ADMIN` conceda `OWNER` ou atue sobre um `OWNER` | Escalada de privilégios | Testes de concessão por papel de origem, papel atual do alvo e papel de destino |
| Remover o lock do último `OWNER` | Organização órfã sob concorrência | Teste de concorrência com duas remoções simultâneas |
| Cachear a membership como autoridade | Acesso após revogação | Teste de revogação seguida de requisição imediata |

## Itens não verificados

- O alcance dos cinco papéis foi decidido em 2026-12-20 (`GOV-16`) e refinado em 2026-12-22
  (`GOV-25`). Q6 e Q7 da matriz foram decididas em 2026-12-24 (`GOV-05`).
- ~~Ator e contrato da suspensão e da reativação de uma organização~~: decididos em 2026-12-26
  (`GOV-21`) e implementados no `ORG-04` ([suspensão](../architecture/ORGANIZATION_SUSPENSION.md)).
- ~~A fronteira `access` × `organizations` descrita acima~~: exercitada em código desde o `ISO-06`.
