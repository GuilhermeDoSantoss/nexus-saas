/**
 * What a change of role brings besides the role itself.
 *
 * A role is not only a label: when it changes, the backend changes other things in the same
 * transaction (docs/architecture/MEMBER_ADMINISTRATION.md and INVITATIONS.md, section 12):
 *
 *   - whoever stops being proprietário or administrador has the pending invitations they issued
 *     revoked; a proprietário who becomes administrador loses only the ones that grant the role
 *     of proprietário, which an administrador may not grant;
 *   - whoever becomes leitor has their open tasks in active projects unassigned, and a later
 *     promotion does not give them back. Done and cancelled tasks, and the ones of archived
 *     projects, keep the assignee (docs/architecture/TASKS.md).
 *
 * The screen says so before the person confirms, because none of it can be undone by changing the
 * role back. This module only writes the sentences; the backend is what applies the rules.
 */

/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

/**
 * What else a change of role brings, so the person decides knowing it.
 *
 * @param {object} change
 * @param {RoleCode} change.from the role the member has
 * @param {string | null} change.to the role chosen
 * @param {boolean} change.self whether the member is the person acting
 * @returns {string[]} one sentence per consequence; empty when the change brings none
 */
export function roleChangeConsequences({ from, to, self }) {
  if (to === null || to === from) {
    return [];
  }
  const consequences = [];
  const issuedInvitations = from === 'OWNER' || from === 'ADMIN';
  if (issuedInvitations && to !== 'OWNER' && to !== 'ADMIN') {
    consequences.push(
      self
        ? 'Os convites pendentes que você emitiu são revogados.'
        : 'Os convites pendentes que esta pessoa emitiu são revogados.',
    );
  } else if (from === 'OWNER' && to === 'ADMIN') {
    consequences.push(
      self
        ? 'Os convites pendentes para o papel de proprietário que você emitiu são revogados.'
        : 'Os convites pendentes para o papel de proprietário que esta pessoa emitiu são revogados.',
    );
  }
  if (to === 'VIEWER') {
    consequences.push(
      self
        ? 'As tarefas abertas atribuídas a você em projetos ativos ficam sem responsável. Voltar a outro papel depois não as devolve.'
        : 'As tarefas abertas atribuídas a esta pessoa em projetos ativos ficam sem responsável. Voltar a outro papel depois não as devolve.',
    );
  }
  if (self) {
    consequences.push(
      'Você está mudando o seu próprio papel: a mudança vale na hora, e só quem tiver autoridade para isso poderá desfazê-la.',
    );
  }
  return consequences;
}
