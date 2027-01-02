/**
 * O que uma troca de papel traz além do próprio papel.
 *
 * Um papel não é só um nome: quando ele muda, o backend muda outras coisas na mesma transação
 * (docs/architecture/MEMBER_ADMINISTRATION.md e INVITATIONS.md, seção 12):
 *
 * - quem deixa de ser proprietário ou administrador tem revogados os convites pendentes que emitiu;
 *   um proprietário que vira administrador perde só os que concedem o papel de proprietário, que um
 *   administrador não pode conceder;
 * - quem vira leitor tem as tarefas em aberto de projetos ativos desatribuídas, e uma promoção
 *   posterior não as devolve. Tarefas concluídas e canceladas, e as de projetos arquivados, mantêm
 *   o responsável (docs/architecture/TASKS.md).
 *
 * A tela diz isso antes de a pessoa confirmar, porque nada disso se desfaz trocando o papel de
 * volta. Este módulo só escreve as frases; quem aplica as regras é o backend.
 */

/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

/**
 * O que mais uma troca de papel traz, para a pessoa decidir sabendo.
 *
 * @param {object} change
 * @param {RoleCode} change.from o papel que o membro tem
 * @param {string | null} change.to o papel escolhido
 * @param {boolean} change.self se o membro é a própria pessoa que age
 * @returns {string[]} uma frase por consequência; vazio quando a troca não traz nenhuma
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
