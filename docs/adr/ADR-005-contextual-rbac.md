# ADR-005 — RBAC contextual por tenant e por recurso

- **Status:** Proposto (a matriz abaixo é uma proposta e precisa de aprovação de produto)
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
   Falha → `404`.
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

Este mecanismo é derivado da tabela de módulos do blueprint e ainda não foi implementado. Passa
a ser provado por regras ArchUnit (grafo acíclico; nenhum módulo de negócio depende de `access`)
quando `ISO-06` e `ACC-01` forem entregues. Detalhe em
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

¹ ADMIN só concede e só gerencia os papéis `MANAGER`, `MEMBER` e `VIEWER`; não altera `OWNER`
nem outro `ADMIN`.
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
| ADMIN sobre membros | "membros não-owner" (inclui outros ADMIN) | Só `MANAGER`, `MEMBER` e `VIEWER`; não altera nem concede `ADMIN` | **Mais restritiva que o blueprint** — `GOV-16` |
| MANAGER sobre projetos e tarefas | "cria/gerencia projetos e tarefas", sem qualificador | Cria; gerencia apenas os projetos a que está atribuído | **Mais restritiva que o blueprint** — `GOV-16` |
| Listar membros (`MANAGER`, `MEMBER`), ler plano e consumo (todos os papéis) | Não listado | Permitido | Extensão proposta, pendente de aprovação (`GOV-05`); necessária para escolher responsável de tarefa e exibir o uso |
| Operador da plataforma | "operador sem acesso implícito" | Não existe papel de operador; ver regra abaixo | Coberto com ajuste nesta revisão |

Enquanto `GOV-16` não for decidida, vale a leitura mais restritiva (falha fechada): ampliar um
acesso depois é compatível; reduzi-lo depois quebra quem já o usa. A implementação de `ACC-01`
depende dessa decisão.

Regras complementares propostas:

- **Operador sem acesso implícito** (blueprint): não existe papel de plataforma que enxergue ou
  altere dados de um tenant. Quem opera a plataforma só acessa uma organização se tiver uma
  membership nela, como qualquer identidade; suspender uma organização é ação operacional fora
  da API de negócio, registrada em runbook. Acesso direto ao banco com privilégio administrativo
  fica fora do alcance do RLS e é tratado como risco operacional (modelo de ameaças).

- Quem cria um projeto como `MANAGER` é atribuído a ele automaticamente.
- Ninguém concede papel superior ao próprio; ninguém altera o próprio papel.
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
| Permitir que `ADMIN` conceda `ADMIN` ou `OWNER` | Escalada de privilégios | Testes de concessão por papel de origem e destino |
| Remover o lock do último `OWNER` | Organização órfã sob concorrência | Teste de concorrência com duas remoções simultâneas |
| Cachear a membership como autoridade | Acesso após revogação | Teste de revogação seguida de requisição imediata |

## Itens não verificados

- As interpretações de "projetos autorizados" (MANAGER) e de "conforme matriz aprovada" (ADMIN)
  vieram do briefing de iniciação e são mais restritivas que o texto do Blueprint v3.1. Precisam
  de decisão antes da implementação (`GOV-05`, `GOV-16`).
- A fronteira `access` × `organizations` descrita acima ainda não foi exercitada em código.
