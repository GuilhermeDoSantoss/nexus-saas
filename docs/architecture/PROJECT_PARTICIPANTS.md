# Participantes de projetos (`PRJ-05`)

> **English summary.** OWNER, ADMIN and an assigned MANAGER assign active members of the
> organization to a project (`PUT …/projects/{id}/members/{identityId}`) and remove them
> (`DELETE`), both idempotent (`204`); whoever reads the project lists its members
> (`GET …/members`, cursor). One tenant transaction locks the project, then the caller's and the
> target's memberships together (`FOR SHARE`, identity order), decides again with the locked role,
> refuses an archived project (`409`) and a target without an active membership (`404
> project.member_not_found`), writes and audits only an effective change. When a member leaves the
> organization (`ACC-02`), every one of its assignments is removed in the same transaction, through
> a contract in `shared` implemented by `projects` (GOV-05 Q6): before this, a member who left and
> returned through a new invitation got its old projects back.

**Estado:** **concluído** (aceito em 2026-12-25; integrado na `main` em `4c83c23`, CI e CodeQL
verdes).

## 1. O que o cliente ganha

Quem gerencia um projeto escolhe a equipe dele. MANAGER, MEMBER e VIEWER veem exatamente os
projetos para os quais foram chamados. Quem sai da empresa perde também todas as atribuições: se
voltar por um convite novo, começa do zero, sem herdar projetos antigos.

## 2. Contrato HTTP

| Rota | Quem | Respostas |
|---|---|---|
| `GET …/projects/{id}/members?limit=&cursor=` | Quem lê o projeto | `200` `{items:[{identityId, assignedAt}], nextCursor}`, por identidade; `404 project.not_found` para quem não lê; projeto arquivado lista normalmente |
| `PUT …/projects/{id}/members/{identityId}` | OWNER, ADMIN, MANAGER atribuído | `204` (também se já atribuído); `403` MEMBER/VIEWER; `404 project.not_found` MANAGER não atribuído; `404 project.member_not_found` alvo sem associação ativa nesta organização; `409 project.archived` |
| `DELETE …/projects/{id}/members/{identityId}` | Os mesmos | `204` (também se não havia atribuição); demais respostas iguais, sem a de alvo inelegível |

Sem `If-Match`: atribuição é elemento de um conjunto, gravado ou removido, sem versão, e mudá-la
não muda a versão nem o `ETag` do projeto. O cursor da lista carrega a última identidade e uma
impressão digital da organização e do projeto: cursor de outro projeto responde
`400 project.invalid_cursor`. A lista mostra identidade e data; nome e papel são de
`organizations`, e o cliente os junta pela lista de membros.

## 3. Transação e ordem de locks

![Participantes de projeto](diagrams/rendered/48-project-participants.light.svg)

Visão 48 ([fonte](diagrams/source/48-project-participants.mmd), [escuro](diagrams/rendered/48-project-participants.dark.svg)).

1. Antes de qualquer conexão: a matriz (`PROJECT_MANAGE_MEMBERS` com o fato mais favorável).
   MEMBER e VIEWER param aqui.
2. Na transação, na ordem do ADR-006 (`projects` → `project_members` → `memberships`):
   1. o projeto, `FOR UPDATE`, com a atribuição de quem chama: toda mudança de equipe de um
      projeto passa por essa linha, então dois gestores nunca se intercalam;
   2. as associações de quem chama e do alvo, juntas, `FOR SHARE`, em ordem de identidade
      (`LockMemberPairUseCase`, de `organizations`);
   3. a matriz de novo com o papel travado: não lê mais → `404`; lê mas não gerencia → `403`;
      associação encerrada → `404 tenant.not_found`;
   4. projeto arquivado → `409`;
   5. atribuir: alvo sem associação ativa → `404 project.member_not_found`;
   6. `insert … on conflict do nothing` ou `delete`, e auditoria só se a linha mudou.

**Por que a trava das duas associações.** É o que impede uma atribuição de sobreviver à saída do
alvo: ou a remoção da organização confirma antes e o alvo já não está ativo, ou a atribuição
confirma antes e a remoção, que espera a trava, apaga o que acabou de ser gravado.

## 4. Saída da organização (GOV-05 Q6)

A remoção de um membro (`ACC-02`) chama, na mesma transação e depois de revogar a associação, o
contrato `MembershipEndedHandler` de `shared`. `projects` o implementa
(`ReleaseAssignmentsOnMembershipEnd`): apaga todas as atribuições do membro na organização,
inclusive em projetos arquivados, e audita cada uma como `project.member_unassigned`, com o
administrador como autor.

| Alternativa | Por que não |
|---|---|
| `organizations` chamar um caso de uso de `projects` | `projects` já depende de `organizations`: formaria ciclo entre módulos |
| Trigger no banco apagando `project_members` ao revogar | Um módulo escreveria a tabela de outro pelo banco, fora do código e da auditoria |
| Filtrar a visibilidade pelo status da associação | `projects` teria de ler `memberships`, tabela de outro módulo; e as linhas velhas continuariam lá |

**Ordem de locks.** A remoção já segura a associação `FOR UPDATE` e apaga linhas de
`project_members` sem travar projetos. Não há ciclo: todo outro escritor dessas linhas trava antes
a associação do alvo (criação de projeto e atribuição, `FOR SHARE`), então ninguém pode estar
segurando essas linhas enquanto espera algo que a remoção segura.

**Dados anteriores.** A role de migrations não enxerga linhas sob `FORCE ROW LEVEL SECURITY`, então
nenhuma migration apaga atribuições velhas de associações já revogadas. Não há dado de produção; o
verificador de restauração passou a recusar um banco com qualquer atribuição de associação
revogada.

## 5. Decisão: remover o criador ou a si mesmo

O contrato não dizia se o criador do projeto, ou quem chama, pode ser removido. **Aprovada pelo
responsável em 2026-12-25 a alternativa A**, com as condições:

- preservar o histórico e o `created_by`: a remoção não toca a linha do projeto nem a trilha;
- remover somente a participação: uma linha de `project_members`;
- preservar as permissões organizacionais de OWNER e ADMIN, que continuam lendo e administrando o
  projeto;
- revogar na requisição seguinte os acessos que dependiam da participação;
- impedir que uma associação reativada recupere participações antigas (seção 4);
- auditoria na mesma transação, isolamento por organização e segurança sob concorrência.

Cada condição tem prova na seção 8. Alternativas avaliadas:

| Alternativa | Comportamento | Prós | Contras |
|---|---|---|---|
| **A (aprovada e implementada)** | Nenhuma atribuição é protegida | `created_by` é histórico, não autoridade; OWNER e ADMIN sempre veem todos os projetos, então nenhum fica órfão; regra simples | Um MANAGER pode se remover por engano e perder o projeto |
| B | Proteger o criador | Mantém o criador por padrão | Criador que mudou de função fica preso ao projeto; não há base no PRD |
| C | Impedir que o último MANAGER atribuído saia | Projeto sempre tem um gestor de equipe | Regra nova com lock adicional; OWNER e ADMIN já cobrem a gestão |

## 6. Dados e permissões

Changeset `projects/project-participants.sql`:

| Objeto | Mudança | Por quê |
|---|---|---|
| `project_members` | `SELECT (assigned_at)`, `DELETE` para `nexus_app` | A lista mostra a data; remover uma atribuição ou todas as de quem sai |
| `project_members_by_identity (tenant_id, identity_id)` | Índice novo | A saída apaga as linhas de uma pessoa em todos os projetos; a chave primária começa por projeto |

Sem `UPDATE`: atribuição é gravada ou removida, nunca editada.

## 7. Desempenho medido

`EXPLAIN (ANALYZE, BUFFERS)` das instruções reais do adapter, como `nexus_app` com o contexto do
tenant, na base do laboratório (organização de 10.000 projetos, `project_members` com cerca de 10.300
linhas), em 2026-12-25, cada uma desfeita com `rollback`:

| Instrução | Plano | Tempo | Buffers |
|---|---|---|---|
| 1ª página de membros de um projeto | `Index Scan` na chave primária, sem ordenação | 0,09 ms | 3 |
| Atribuir (`insert … on conflict do nothing`) | Inserção com conferência de FK | 0,16 ms | 26 |
| Remover uma atribuição | `Index Scan` na chave primária | 0,12 ms | 5 |
| Saída de quem tem 203 atribuições | `Bitmap Index Scan` em `project_members_by_identity` | 0,38 ms | 415 |
| Saída de quem tem 10.000 atribuições (97% da tabela) | `Seq Scan`: mais barato que o índice nessa proporção | 9,0 ms | 20.110 |

O índice novo é o que mantém a saída de um membro comum independente do tamanho da organização. O
caso extremo de 10.000 atribuições de uma só pessoa custa 9 ms dentro da transação da remoção,
aceitável para uma operação administrativa rara. Números de laboratório, não de produção.

## 8. Provas

| Tema | Teste | O que prova |
|---|---|---|
| Regras | `ProjectParticipantsIntegrationTest` (12) | Quem atribui e remove; idempotência; recusas sem efeito; só membro ativo desta organização; FK composta recusa outra organização; arquivado `409` e continua listando; criador e a si mesmo removíveis; papel perdido na transação; rollback da auditoria; saída remove tudo, inclusive arquivados, e quem volta não vê projeto antigo; rollback da limpeza desfaz a remoção; saída em B não toca A; lista paginada sem buraco nem repetição |
| Concorrência | `ProjectParticipantsConcurrencyIntegrationTest` (15) | 5 atribuições iguais → 1 linha, 1 evento; atribuir × remover o alvo da organização → nenhuma atribuição sobra; atribuir × desatribuir; atribuir × arquivar; atribuir × rebaixar quem chama; cada um 3 vezes |
| HTTP | `ProjectParticipantsHttpIntegrationTest` (3) | Rotas, CSRF, `404`/`403`/`409`, cursor preso ao projeto |
| Autorização | `AuthorizationBoundaryHttpIntegrationTest` | 3 rotas × 12 chamadores |
| Unitários | `ProjectMemberUseCasesTest`, `DefaultLockMemberPairUseCaseTest`, `ProjectMemberCursorCodecTest` | Ordem de locks, decisões, auditoria só com mudança, par com a mesma pessoa, cursor |

Os testes acharam dois defeitos antes do commit:
- um MANAGER removendo a si mesmo derrubava a trava em par (identidade repetida);
- a segunda página da lista respondia `500` (`kind` do cursor inválido).

Os dois foram corrigidos. Desde o `TSK-01`, a remoção de um participante e a saída da organização
deixam as tarefas dele sem responsável na mesma transação, cada uma auditada como
`task.unassigned` ([tarefas](TASKS.md), seção 4).
