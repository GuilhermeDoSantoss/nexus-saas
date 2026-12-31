/**
 * Os membros da organização na tela: quem participa, com que papel, e as duas mudanças que um
 * proprietário ou um administrador faz neles.
 *
 * Parte da página de membros (members-page.js), que explica as regras que as duas listas seguem. O
 * que é próprio desta:
 *
 * - Duas visões da mesma lista, em vigor e removidos, escolhidas por um filtro aplicado assim que é
 *   escolhido. É o único filtro que a API oferece para membros; não há busca por nome.
 * - Uma mudança de papel é um formulário em um diálogo (change-dialog.js). Os papéis oferecidos são
 *   os que a pessoa pode conceder (permissions.js), cada um com o que permite, e o que mais a
 *   mudança traz é mostrado, e anunciado, conforme a escolha é feita (role-change.js).
 * - Uma remoção é confirmada antes, com as consequências na pergunta. Elas são maiores que as do
 *   papel de leitor: toda tarefa da pessoa fica sem responsável, inclusive as concluídas e as de
 *   projetos arquivados (docs/architecture/TASKS.md, seção 4).
 * - Quem muda o próprio papel ou remove a si mesmo não tem mais a página que está vendo: ela
 *   recomeça com o papel novo, ou o navegador vai para uma página que a pessoa pode ler.
 */
import { UserX, Users } from 'lucide';
import { LARGEST_PAGE } from '../../shared/api/cursor-pager.js';
import { OUTCOME_UNKNOWN_TITLE } from '../../shared/api/error-messages.js';
import { listMembers } from '../../shared/api/organization-members.js';
import { listMyOrganizations } from '../../shared/api/organizations-api.js';
import { itemsOf, readPages } from '../../shared/api/read-pages.js';
import { setButtonBusy } from '../../shared/components/busy-button.js';
import { attempt, openChangeDialog } from '../../shared/components/change-dialog.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { choiceField } from '../../shared/components/fields.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { personEntry } from '../../shared/components/person-entry.js';
import { showToast } from '../../shared/components/toast.js';
import { ORGANIZATIONS_PATH, overviewAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import {
  canAdministerMember,
  canListMembers,
  grantableRoles,
} from '../../shared/utils/permissions.js';
import { describeRole } from '../../shared/utils/roles.js';
import { changeMemberRole, removeMember } from './members-api.js';
import { nameOf, roleBadge } from './people-view.js';
import { roleChangeConsequences } from './role-change.js';

/** @typedef {import('../../shared/api/organization-members.js').Member} Member */
/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

/**
 * Textos das recusas de uma mudança em um membro, por código de erro.
 *
 * Cada um aparece em dois lugares, um aviso sobre a página (uma remoção) e o formulário de um
 * diálogo (uma mudança de papel), a respeito de quem age ou de outra pessoa, e precisa ser verdade
 * em todos. Nenhum diz que a lista foi lida de novo: no diálogo isso só acontece quando ele fecha.
 */
const MEMBER_MESSAGES = {
  'organization.last_owner': {
    title: 'A organização precisa de uma pessoa proprietária',
    message:
      'Hoje só há uma pessoa proprietária ativa. Dê o papel de proprietário a outra pessoa antes de continuar.',
  },
  'organization.membership_already_revoked': {
    title: 'Esta pessoa já foi removida',
    message: 'Ela deixou de participar desta organização antes deste pedido. Nada foi alterado.',
  },
  'organization.member_not_found': {
    title: 'Não encontramos esta pessoa',
    message: 'Ela não está entre os membros desta organização. Nada foi alterado.',
  },
  'organization.invalid_member_role': {
    title: 'Papel não aceito',
    message: 'Escolha um dos papéis da lista.',
  },
};

/** A resposta da mudança de papel se perdeu e o papel em vigor também não pôde ser lido. */
const ROLE_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: o papel pode ter sido alterado ou não. Salvar de novo é seguro: pedir o mesmo papel outra vez não muda mais nada.',
};

/**
 * O que dizer quando o papel em vigor foi lido e não prova a mudança pedida.
 *
 * O papel de antes ainda em vigor é "até agora", porque o pedido pode estar a caminho do servidor.
 * Qualquer outro papel mostra que houve uma mudança, desta pessoa ou de outra: a leitura não diz de
 * quem, então o texto diz só qual é o papel e o que salvar vai fazer.
 *
 * @param {RoleCode} now o papel em vigor
 * @param {RoleCode} before o papel que o membro tinha na lista
 * @returns {import('../../shared/api/error-messages.js').ErrorText}
 */
function roleFinding(now, before) {
  return now === before
    ? {
        title: 'O papel não foi alterado até agora',
        message:
          'Não recebemos a confirmação do servidor, e o papel em vigor ainda é o de antes. Salvar de novo é seguro: pedir o mesmo papel outra vez não muda mais nada.',
      }
    : {
        title: `O papel em vigor agora é ${describeRole(now).label}`,
        message:
          'Não é o papel que está escolhido abaixo. Para trocar, salve de novo; para manter o papel em vigor, cancele.',
      };
}

/**
 * As duas visões da lista de membros, na ordem do filtro. `note` é dita acima da lista de uma visão
 * que precisa de explicação: a aplicação deixa de responder o nome de um membro removido, e sem uma
 * palavra sobre isso os itens dessa visão pareceriam um defeito.
 */
const MEMBER_VIEWS = [
  { status: 'ACTIVE', option: 'Ativos', label: 'Membros ativos' },
  {
    status: 'REVOKED',
    option: 'Removidos',
    label: 'Membros removidos',
    note: 'O Nexus deixa de exibir o nome de quem foi removido: cada pessoa aparece pelo final do seu identificador, com o papel que tinha e as datas.',
  },
];

/**
 * Cria a lista de membros da página.
 *
 * @param {import('./people-view.js').PeopleContext} context
 * @returns {{ filter: HTMLElement, element: HTMLElement, open: () => void, refresh: () => void,
 *   cancel: () => void, }} `filter` escolhe a visão e fica ao lado do título da seção; `element`
 *   guarda a lista na tela; `open` a inicia, `refresh` lê a sua página de novo, `cancel` abandona o
 *   que está em andamento
 */
export function createMemberList({ session, organization, scope, page }) {
  const actorRole = organization.role;

  /**
   * O papel em vigor de quem está na página, pela lista das próprias organizações. Não pela lista
   * de membros: quem acabou de deixar de administrar não a recebe mais, e a recusa pareceria uma
   * leitura que falhou.
   *
   * @param {AbortSignal} signal
   * @returns {Promise<string | null>} null quando a organização não é mais da pessoa
   */
  async function readOwnRole(signal) {
    const organizations = await listMyOrganizations({ signal });
    return organizations.find(({ id }) => id === organization.id)?.role ?? null;
  }

  /**
   * O papel em vigor de um membro. A API não responde um membro sozinho; a lista é lida página por
   * página até ele aparecer, dentro do limite de `readPages`.
   *
   * @param {string} identityId
   * @param {AbortSignal} signal
   * @returns {Promise<string | null>} null quando ele não foi encontrado: nada se afirma então
   */
  async function readRoleOf(identityId, signal) {
    let role = /** @type {string | null} */ (null);
    await readPages(
      (cursor) => listMembers(scope, { status: 'ACTIVE', cursor, limit: LARGEST_PAGE, signal }),
      (result) => {
        role = itemsOf(result).find((listed) => listed?.identityId === identityId)?.role ?? null;
        return role === null;
      },
    );
    return role;
  }

  /**
   * Pede o novo papel de um membro e o aplica.
   *
   * @param {Member} member o membro, como a lista o respondeu
   */
  function askRoleChange(member) {
    const self = member.identityId === session.identityId;
    const name = nameOf(member);
    const role = choiceField({
      idPrefix: 'member-role',
      name: 'role',
      legend: 'Novo papel',
      choices: grantableRoles(actorRole).map((code) => ({ value: code, ...describeRole(code) })),
      selected: member.role,
    });
    // Anunciado quando muda: o que a escolha traz faz parte da escolha.
    const consequences = el('div', {
      className: 'nx-consequences',
      attrs: { 'aria-live': 'polite' },
    });
    const chosen = () => role.inputs.find((input) => input.checked)?.value ?? null;
    const showConsequences = () => {
      const items = roleChangeConsequences({ from: member.role, to: chosen(), self });
      consequences.replaceChildren(
        ...(items.length > 0
          ? [
              el('p', { className: 'nx-consequences__title', text: 'O que mais muda' }),
              el(
                'ul',
                { className: 'nx-consequences__list' },
                items.map((text) => el('li', { text })),
              ),
            ]
          : []),
      );
    };
    role.group.addEventListener('change', showConsequences);

    openChangeDialog({
      page,
      title: self ? 'Alterar o seu papel' : `Alterar o papel de ${name}`,
      fields: [role.group, consequences],
      submitLabel: 'Salvar papel',
      initialFocus: role.inputs.find((input) => input.checked) ?? null,
      form: {
        // Sem nome de campo de propósito: a mensagem é sobre a escolha inteira, e aparece acima do
        // grupo em vez de embaixo da primeira opção. Com um pedido em dúvida, o papel da lista pode
        // não ser mais o atual, e escolhê-lo é desfazer a mudança: o pedido segue.
        validate: (_values, { inDoubt }) =>
          !inDoubt && chosen() === member.role
            ? { unchanged: 'Este já é o papel atual. Escolha outro papel ou cancele.' }
            : {},
        messages: MEMBER_MESSAGES,
      },
      async send() {
        const to = /** @type {RoleCode} */ (chosen());
        await changeMemberRole(scope, member.identityId, to);
        return to;
      },
      async findOutcome(values, { signal }) {
        const to = /** @type {RoleCode} */ (values.get('role'));
        const now = /** @type {RoleCode | null} */ (
          await (self ? readOwnRole(signal) : readRoleOf(member.identityId, signal))
        );
        // Feito só quando o papel em vigor é o enviado e continua a ser o escolhido: quem mudou de
        // ideia depois de enviar ainda tem o que decidir.
        return now === to && chosen() === to
          ? { answer: to }
          : { finding: now && roleFinding(now, member.role) };
      },
      unknownOutcome: ROLE_UNCONFIRMED,
      onDone(granted, { dialog, submit }) {
        if (self) {
          // O que esta página oferece segue o papel da própria pessoa: ela recomeça com o novo, ou
          // vai para a página que todo papel pode ler. Ocupado até o navegador sair, para a mudança
          // não ser enviada pela segunda vez no caminho.
          setButtonBusy(submit, true);
          if (canListMembers(granted)) {
            window.location.reload();
          } else {
            window.location.assign(overviewAddress(organization.id));
          }
          return;
        }
        showToast({
          variant: 'success',
          title: 'Papel alterado',
          message: `${name} agora tem o papel de ${describeRole(granted).label}.`,
        });
        dialog.close();
      },
    });
  }

  /**
   * Confirma e executa a remoção de um membro.
   *
   * @param {Member} member o membro, como a lista o respondeu
   * @param {HTMLButtonElement} button o controle que foi acionado
   */
  async function askRemoval(member, button) {
    const self = member.identityId === session.identityId;
    const name = nameOf(member);
    const confirmed = await confirmAction(
      self
        ? {
            title: `Sair de ${organization.name}?`,
            message:
              'Você perde o acesso a esta organização agora: sai dos projetos de que participa, todas as tarefas atribuídas a você ficam sem responsável, inclusive as concluídas, e os convites pendentes que você emitiu são revogados. O histórico é preservado. Para voltar, você precisa de um novo convite.',
            confirmLabel: 'Sair da organização',
            destructive: true,
          }
        : {
            title: `Remover ${name}?`,
            message:
              'A pessoa perde o acesso a esta organização agora: sai dos projetos de que participa, todas as tarefas atribuídas a ela ficam sem responsável, inclusive as concluídas, e os convites pendentes que ela emitiu são revogados. O histórico é preservado. Para voltar, ela precisa de um novo convite.',
            confirmLabel: 'Remover da organização',
            destructive: true,
          },
    );
    if (!confirmed) {
      return;
    }
    const removed = await attempt(
      button,
      () => removeMember(scope, member.identityId),
      (error) => page.reportFailure(error, MEMBER_MESSAGES),
    );
    if (!removed) {
      return;
    }
    if (self) {
      // A pessoa não faz mais parte daqui: nada desta organização pode continuar na tela.
      window.location.assign(ORGANIZATIONS_PATH);
      return;
    }
    showToast({
      variant: 'success',
      title: 'Pessoa removida',
      message: `${name} não participa mais de ${organization.name}.`,
    });
    page.refresh();
  }

  /**
   * Desenha um membro.
   *
   * @param {Member} member
   * @returns {HTMLElement}
   */
  function memberItem(member) {
    const self = member.identityId === session.identityId;
    const name = nameOf(member);
    const active = member.status === 'ACTIVE';
    const actions = [];
    if (active && isResourceId(member.identityId) && canAdministerMember(actorRole, member.role)) {
      const change = /** @type {HTMLButtonElement} */ (
        el('button', {
          className: 'btn btn-sm btn-secondary',
          text: 'Alterar papel',
          // As palavras visíveis primeiro, depois quem: vários botões com as mesmas palavras se
          // distinguem, e o controle por voz ainda encontra cada um pelo que está escrito nele.
          attrs: { type: 'button', 'aria-label': `Alterar papel de ${name}` },
        })
      );
      change.addEventListener('click', () => askRoleChange(member));
      const remove = /** @type {HTMLButtonElement} */ (
        el('button', {
          className: 'btn btn-sm btn-outline-danger',
          text: self ? 'Sair da organização' : 'Remover',
          // O item da própria pessoa diz por extenso o que o botão faz: "Sair" sozinho é o do menu
          // da conta.
          attrs: { type: 'button', 'aria-label': self ? null : `Remover ${name}` },
        })
      );
      remove.addEventListener('click', () => askRemoval(member, remove));
      actions.push(change, remove);
    }
    return personEntry({
      name,
      knownName: member.displayName,
      self,
      details: metaLine(
        active
          ? [dated('Entrou em', member.joinedAt)]
          : [dated('Entrou em', member.joinedAt), dated('Saiu em', member.revokedAt)],
      ),
      aside: [
        roleBadge(member.role),
        actions.length > 0 && el('div', { className: 'nx-people__actions' }, actions),
      ],
    });
  }

  /**
   * Cria a lista de membros de uma visão (em vigor ou removidos).
   *
   * @param {typeof MEMBER_VIEWS[number]} view
   */
  function membersList(view) {
    return pagedList({
      label: view.label,
      loadingLabel: 'Carregando os membros',
      className: 'nx-people',
      loadPage: ({ cursor, limit, signal }) =>
        listMembers(scope, {
          status: /** @type {'ACTIVE' | 'REVOKED'} */ (view.status),
          cursor,
          limit,
          signal,
        }),
      // Uma leitura pode ser o que descobre que a organização foi suspensa ou não é mais da pessoa:
      // a página então troca as duas listas por esse estado.
      onFailure: page.leavesPage,
      renderItem: memberItem,
      renderEmpty: () =>
        view.status === 'REVOKED'
          ? emptyState({
              iconNode: UserX,
              title: 'Ninguém foi removido',
              description: 'Quem for removido desta organização aparece aqui.',
            })
          : emptyState({ iconNode: Users, title: 'Nenhum membro para mostrar' }),
    });
  }

  /** O que aparece para uma visão: a nota dela, quando tem uma, e a lista. */
  const viewContent = (view, list) => [
    view.note ? el('p', { className: 'nx-people__note', text: view.note }) : null,
    list.element,
  ];

  let members = membersList(MEMBER_VIEWS[0]);
  const membersHolder = el('div', {}, viewContent(MEMBER_VIEWS[0], members));

  /** O filtro da lista de membros: uma escolha, aplicada assim que é feita. */
  const filter = el('fieldset', { className: 'nx-segmented' }, [
    el('legend', { className: 'visually-hidden', text: 'Situação dos membros' }),
    ...MEMBER_VIEWS.flatMap((view, index) => {
      const id = `members-status-${view.status.toLowerCase()}`;
      return [
        el('input', {
          className: 'nx-segmented__input',
          attrs: {
            id,
            type: 'radio',
            name: 'members-status',
            value: view.status,
            checked: index === 0,
          },
        }),
        el('label', { className: 'nx-segmented__option', text: view.option, attrs: { for: id } }),
      ];
    }),
  ]);
  filter.addEventListener('change', (event) => {
    const view = MEMBER_VIEWS.find(
      ({ status }) => status === /** @type {HTMLInputElement} */ (event.target).value,
    );
    if (!view) {
      return;
    }
    // Uma lista nova para a visão nova: a que está na tela é abandonada com o que tivesse em
    // andamento.
    members.cancel();
    members = membersList(view);
    membersHolder.replaceChildren(...viewContent(view, members).filter(Boolean));
    members.open();
  });

  return {
    filter,
    element: membersHolder,
    open: () => void members.open(),
    refresh: () => void members.refresh(),
    cancel: () => members.cancel(),
  };
}
