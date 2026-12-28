/**
 * The members of the organization on screen: who participates, with which role, and the two
 * changes a proprietário or an administrador makes to them.
 *
 * Part of the members page (members-page.js), which explains the rules both lists follow. What
 * is specific to this one:
 *
 * - Two views of the same list, in force and removed, chosen by a filter that is applied as soon
 *   as it is chosen. It is the only filter the API offers for members; there is no search by name.
 * - A change of role is a form in a dialog (people-view.js). The roles offered are the ones the
 *   person may grant (permissions.js), each with what it allows, and what else the change brings
 *   is shown, and announced, as the choice is made (role-change.js).
 * - A removal is confirmed first, with its consequences in the question. They are wider than the
 *   ones of the role of leitor: every task of the person loses its assignee, done ones and the
 *   ones of archived projects included (docs/architecture/TASKS.md, section 4).
 * - A person who changes their own role or removes themselves no longer has the page they are
 *   looking at: it starts over with the new role, or the browser leaves for a page they can read.
 */
import { UserX, Users } from 'lucide';
import { avatar } from '../../shared/components/avatar.js';
import { setButtonBusy } from '../../shared/components/busy-button.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { choiceField } from '../../shared/components/fields.js';
import { pagedList } from '../../shared/components/paged-list.js';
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
import { changeMemberRole, listMembers, removeMember } from './members-api.js';
import {
  ACTOR_CHANGED,
  attempt,
  dated,
  metaLine,
  nameOf,
  openChangeDialog,
  roleBadge,
} from './people-view.js';
import { roleChangeConsequences } from './role-change.js';

/** @typedef {import('./members-api.js').Member} Member */
/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

/**
 * Texts for the refusals of a change to a member, by error code.
 *
 * Each one is shown in two places, a notice over the page (a removal) and the form of a dialog (a
 * change of role), about the person acting or about somebody else, and has to be true in all of
 * them. None says that the list was read again: in the dialog that only happens when it closes.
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
  'organization.membership_changed_concurrently': ACTOR_CHANGED,
  'organization.invalid_member_role': {
    title: 'Papel não aceito',
    message: 'Escolha um dos papéis da lista.',
  },
};

/**
 * The two views of the members list, in the order of the filter. `note` is said above the list
 * of a view that needs explaining: the application stops answering the name of a member once
 * removed, and without a word about it the entries of that view would look like a fault.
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
 * Creates the members list of the page.
 *
 * @param {import('./people-view.js').PeopleContext} context
 * @returns {{
 *   filter: HTMLElement,
 *   element: HTMLElement,
 *   open: () => void,
 *   refresh: () => void,
 *   cancel: () => void,
 * }} `filter` chooses the view and belongs next to the title of the section; `element` holds the
 *   list on screen; `open` starts it, `refresh` reads its page again, `cancel` drops what is in
 *   flight
 */
export function createMemberList({ session, organization, scope, page }) {
  const actorRole = organization.role;

  /**
   * Asks for the new role of a member and applies it.
   *
   * @param {Member} member the member, as the list answered it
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
    // Announced when it changes: what the choice brings is part of the choice.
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
        // Named for no field on purpose: the message is about the choice as a whole, and is
        // shown above the group instead of under its first option.
        validate: () =>
          chosen() === member.role
            ? { unchanged: 'Este já é o papel atual. Escolha outro papel ou cancele.' }
            : {},
        messages: MEMBER_MESSAGES,
      },
      async send() {
        const to = /** @type {RoleCode} */ (chosen());
        await changeMemberRole(scope, member.identityId, to);
        return to;
      },
      onDone(granted, { dialog, submit }) {
        if (self) {
          // What this page offers follows the person's own role: it starts over with the new
          // one, or leaves for the page every role can read. Busy until the browser is gone,
          // so the change is not sent a second time on the way out.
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
   * Confirms and carries out the removal of a member.
   *
   * @param {Member} member the member, as the list answered it
   * @param {HTMLButtonElement} button the control that was activated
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
      // The person no longer belongs here: nothing of this organization may stay on screen.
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
   * Draws one member.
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
          // The visible words first, then who: several buttons with the same words are told
          // apart, and voice control still finds each by what is written on it.
          attrs: { type: 'button', 'aria-label': `Alterar papel de ${name}` },
        })
      );
      change.addEventListener('click', () => askRoleChange(member));
      const remove = /** @type {HTMLButtonElement} */ (
        el('button', {
          className: 'btn btn-sm btn-outline-danger',
          text: self ? 'Sair da organização' : 'Remover',
          // The person's own entry says what the button does in full: "Sair" alone is the
          // sign-out of the account menu.
          attrs: { type: 'button', 'aria-label': self ? null : `Remover ${name}` },
        })
      );
      remove.addEventListener('click', () => askRemoval(member, remove));
      actions.push(change, remove);
    }
    return el('li', { className: 'nx-people__item' }, [
      avatar({ name: member.displayName }),
      el('div', { className: 'nx-people__body' }, [
        el('p', { className: 'nx-people__name' }, [
          el('span', { text: name }),
          self && el('span', { className: 'badge nx-badge nx-badge--primary', text: 'Você' }),
        ]),
        metaLine(
          active
            ? [dated('Entrou em', member.joinedAt)]
            : [dated('Entrou em', member.joinedAt), dated('Saiu em', member.revokedAt)],
        ),
      ]),
      el('div', { className: 'nx-people__aside' }, [
        roleBadge(member.role),
        actions.length > 0 && el('div', { className: 'nx-people__actions' }, actions),
      ]),
    ]);
  }

  /**
   * Creates the members list for one view (in force or removed).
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
      // A read may be what finds out that the organization was suspended or is no longer the
      // person's: the page then replaces both lists with that state.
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

  /** What the holder shows for a view: its note, when it has one, and its list. */
  const viewContent = (view, list) => [
    view.note ? el('p', { className: 'nx-people__note', text: view.note }) : null,
    list.element,
  ];

  let members = membersList(MEMBER_VIEWS[0]);
  const membersHolder = el('div', {}, viewContent(MEMBER_VIEWS[0], members));

  /** The filter of the members list: one choice, applied as soon as it is made. */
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
    // A new list for the new view: the one on screen is dropped with whatever it had in flight.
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
