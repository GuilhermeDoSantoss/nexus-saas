/**
 * The invitations of the organization on screen: who was invited, the creation of an invitation
 * and the revocation of a pending one.
 *
 * Part of the members page (members-page.js), which explains the rules both lists follow. What
 * is specific to this one:
 *
 * - The backend sends no e-mail. Creating an invitation answers a link, and whoever invited
 *   delivers it. The screen says so before and after the creation.
 * - The link carries the token and exists only in the answer to the creation. It is shown in the
 *   same dialog that created it, which cannot be closed by Escape, by a click outside or by a
 *   close button from the moment the creation is sent (change-dialog.js) until the person presses
 *   the control that says the link was copied. It is kept nowhere: not in a variable that
 *   outlives the dialog, not in storage, not in a toast, not in a log. A link that is lost is
 *   replaced by revoking the invitation and creating another.
 * - An invitation ends at an instant, not at the end of a day. Where the person decides by it
 *   (the dialog of the link, the entry of a pending invitation) the hour is written too.
 * - Copying uses the clipboard of the browser when there is one. When there is not, the link is
 *   selected and the person is told how to copy it.
 * - The list names who issued an invitation only when it was the person looking: the contract
 *   answers an identifier, not a name.
 */
import { Check, Copy, Mail, MailPlus, UserPlus } from 'lucide';
import { attempt, openChangeDialog } from '../../shared/components/change-dialog.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { choiceField, textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { showToast } from '../../shared/components/toast.js';
import { formatDateTime } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { canRevokeInvitation, grantableRoles } from '../../shared/utils/permissions.js';
import { describeRole } from '../../shared/utils/roles.js';
import { createInvitation, listInvitations, revokeInvitation } from './members-api.js';
import { ACTOR_CHANGED, roleBadge } from './people-view.js';

/** @typedef {import('./members-api.js').Invitation} Invitation */
/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

/**
 * How long an invitation is accepted, as the backend defines it
 * (docs/architecture/INVITATIONS.md).
 */
export const INVITATION_VALIDITY = '7 dias';

/** The longest e-mail address the API accepts. */
const EMAIL_MAX_LENGTH = 254;

/** Something with one `@` and a dot after it: enough to catch a slip before the request. */
const EMAIL_SHAPE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

const INVALID_EMAIL = 'Informe um e-mail válido, como nome@empresa.com.';

/** Texts for the refusals of a change to an invitation, by error code. */
const INVITATION_MESSAGES = {
  'invitation.not_pending': {
    title: 'Este convite não está mais pendente',
    message: 'Ele já foi aceito, revogado ou venceu. Nada foi alterado.',
  },
  'invitation.not_found': {
    title: 'Não encontramos este convite',
    message: 'Ele não está entre os convites desta organização. Nada foi alterado.',
  },
  'organization.membership_changed_concurrently': ACTOR_CHANGED,
};

/** The refusals of a creation that are about one field of the form, by error code. */
const INVITATION_FIELDS_BY_CODE = {
  'invitation.already_pending': {
    field: 'email',
    message:
      'Já existe um convite pendente para este e-mail. Revogue-o na lista antes de criar outro.',
  },
  'invitation.invalid_email': { field: 'email', message: INVALID_EMAIL },
};

/** Texts for the refusals of a creation that are about the form as a whole, by error code. */
const CREATION_MESSAGES = {
  'organization.membership_changed_concurrently': ACTOR_CHANGED,
  'organization.invalid_member_role': {
    title: 'Papel não aceito',
    message: 'Escolha um dos papéis da lista.',
  },
};

/** How the status of an invitation is shown: always a word, the color only reinforces it. */
const INVITATION_STATUSES = {
  PENDING: { label: 'Pendente', className: 'nx-badge--primary' },
  ACCEPTED: { label: 'Aceito', className: 'nx-badge--success' },
  REVOKED: { label: 'Revogado', className: '' },
  EXPIRED: { label: 'Vencido', className: 'nx-badge--warning' },
};
const UNKNOWN_STATUS = { label: 'Situação não informada', className: '' };

/** The address of an invitation, as text whatever the answer carried. */
const emailOf = (invitation) => (typeof invitation.email === 'string' ? invitation.email : '');

/**
 * Creates the invitations list of the page.
 *
 * @param {import('./people-view.js').PeopleContext} context
 * @returns {{
 *   element: HTMLElement,
 *   inviteButton: (className: string) => HTMLElement,
 *   open: () => void,
 *   refresh: () => void,
 *   cancel: () => void,
 * }} `element` holds the list; `inviteButton` builds a button that opens the creation, for the
 *   header of the page; `open` starts the list, `refresh` reads its page again, `cancel` drops
 *   what is in flight
 */
export function createInvitationList({ session, organization, scope, page }) {
  const actorRole = organization.role;

  /**
   * Shows, in the dialog that created it, the link of an invitation.
   *
   * The only moment the link exists. The dialog stays as the creation left it, not dismissible,
   * and the one control that closes it says what the person is confirming.
   *
   * @param {import('../../shared/components/dialog.js').OpenDialog} dialog the dialog of the
   *   creation
   * @param {import('./members-api.js').CreatedInvitation} created the invitation and its link
   */
  function showInvitationLink(dialog, created) {
    const field = /** @type {HTMLInputElement} */ (
      el('input', {
        className: 'form-control nx-code',
        attrs: {
          id: 'invitation-link',
          type: 'text',
          readonly: true,
          value: created.link,
          autocomplete: 'off',
          spellcheck: 'false',
        },
      })
    );
    field.addEventListener('focus', () => field.select());
    const copyLabel = el('span', { text: 'Copiar link' });
    const copyGlyph = icon(Copy);
    const copy = /** @type {HTMLButtonElement} */ (
      el('button', { className: 'btn btn-primary', attrs: { type: 'button' } }, [
        copyGlyph,
        copyLabel,
      ])
    );
    const feedback = el('p', { className: 'form-text mb-0', attrs: { role: 'status' } });
    copy.addEventListener('click', async () => {
      try {
        await navigator.clipboard.writeText(created.link);
        // Replaced once: on a second copy the first glyph is already out of the button.
        copyGlyph.replaceWith(icon(Check));
        copyLabel.textContent = 'Link copiado';
        feedback.textContent = 'Link copiado. Cole na mensagem para a pessoa convidada.';
      } catch {
        // No clipboard here (an older browser, a refused permission): the link is selected, so
        // the person copies it with the keyboard or the menu of the device.
        field.focus();
        field.select();
        feedback.textContent =
          'Não foi possível copiar automaticamente. O link está selecionado: copie com Ctrl+C ou pelo menu do aparelho.';
      }
    });
    const done = el('button', {
      className: 'btn btn-secondary',
      text: 'Já copiei o link',
      attrs: { type: 'button' },
    });
    done.addEventListener('click', () => dialog.close());
    const expiry = formatDateTime(created.expiresAt);

    dialog.replace({
      title: 'Convite criado',
      dismissible: false,
      initialFocus: copy,
      content: [
        el('div', { className: 'nx-stack' }, [
          el('p', { className: 'mb-0' }, [
            'Copie o link e entregue a ',
            el('strong', { text: created.email }),
            '. Ele aparece somente agora: depois de fechar esta janela, não é possível vê-lo de novo.',
          ]),
          el('div', {}, [
            el('label', {
              className: 'form-label',
              text: 'Link do convite',
              attrs: { for: 'invitation-link' },
            }),
            el('div', { className: 'nx-copy-field' }, [field, copy]),
            feedback,
          ]),
          el('ul', { className: 'nx-note__list mb-0' }, [
            el('li', { text: 'O Nexus não envia e-mail: a entrega do link é com você.' }),
            el('li', {
              text: expiry
                ? `O link vale até ${expiry}. Depois disso, é preciso criar outro convite.`
                : `O link vale por ${INVITATION_VALIDITY}. Depois disso, é preciso criar outro convite.`,
            }),
            el('li', {
              text: `Para aceitar, a pessoa precisa entrar no Nexus com o e-mail ${created.email}, já verificado.`,
            }),
            el('li', { text: 'Se o link se perder, revogue o convite na lista e crie outro.' }),
          ]),
          el('div', { className: 'nx-form-actions' }, [done]),
        ]),
      ],
    });
  }

  /** Opens the dialog that creates an invitation. */
  function askInvitation() {
    const roles = grantableRoles(actorRole);
    const email = textField({
      idPrefix: 'invitation',
      name: 'email',
      label: 'E-mail da pessoa',
      help: 'Para aceitar, ela precisa entrar no Nexus com este e-mail, já verificado.',
      type: 'email',
      attrs: {
        autocomplete: 'off',
        autocapitalize: 'none',
        spellcheck: 'false',
        inputmode: 'email',
        maxlength: EMAIL_MAX_LENGTH,
      },
    });
    const role = choiceField({
      idPrefix: 'invitation',
      name: 'role',
      legend: 'Papel na organização',
      choices: roles.map((code) => ({ value: code, ...describeRole(code) })),
      selected: roles.includes('MEMBER') ? 'MEMBER' : null,
    });
    openChangeDialog({
      page,
      title: 'Convidar pessoa',
      fields: [
        email.group,
        role.group,
        el('p', {
          className: 'form-text mb-0',
          text: 'O Nexus não envia e-mail. No próximo passo você recebe o link do convite, uma única vez, para entregar à pessoa.',
        }),
      ],
      submitLabel: 'Criar convite',
      initialFocus: email.input,
      form: {
        validate(values) {
          const problems = /** @type {Record<string, string>} */ ({});
          const address = String(values.get('email') ?? '').trim();
          if (!EMAIL_SHAPE.test(address) || address.length > EMAIL_MAX_LENGTH) {
            problems.email = INVALID_EMAIL;
          }
          return problems;
        },
        fieldsByCode: INVITATION_FIELDS_BY_CODE,
        fieldMessages: { email: INVALID_EMAIL },
        messages: CREATION_MESSAGES,
      },
      // Whatever refuses the creation, the lists are read again when the dialog closes
      // (change-dialog.js): an invitation may exist behind the refusal (an answer that never
      // arrived, or one another administrator created), and the list is where the person finds
      // it and revokes it.
      send: (values) =>
        createInvitation(scope, {
          email: String(values.get('email')).trim(),
          role: /** @type {RoleCode} */ (String(values.get('role'))),
        }),
      onDone: (created, { dialog }) => showInvitationLink(dialog, created),
    });
  }

  /**
   * Confirms and carries out the revocation of an invitation.
   *
   * @param {Invitation} invitation the invitation, as the list answered it
   * @param {HTMLButtonElement} button the control that was activated
   */
  async function askRevocation(invitation, button) {
    const email = emailOf(invitation);
    const confirmed = await confirmAction({
      title: 'Revogar este convite?',
      message: `O link entregue a ${email} deixa de funcionar agora. Para convidar de novo, crie outro convite.`,
      confirmLabel: 'Revogar convite',
      destructive: true,
    });
    if (!confirmed) {
      return;
    }
    const revoked = await attempt(
      button,
      () => revokeInvitation(scope, invitation.id),
      (error) => page.reportFailure(error, INVITATION_MESSAGES),
    );
    if (revoked) {
      showToast({
        variant: 'success',
        title: 'Convite revogado',
        message: `O link entregue a ${email} não funciona mais.`,
      });
      page.refresh();
    }
  }

  /**
   * Draws one invitation.
   *
   * @param {Invitation} invitation
   * @returns {HTMLElement}
   */
  function invitationItem(invitation) {
    const status = Object.hasOwn(INVITATION_STATUSES, invitation.status)
      ? INVITATION_STATUSES[invitation.status]
      : UNKNOWN_STATUS;
    const pending = invitation.status === 'PENDING';
    const email = emailOf(invitation);
    let action = null;
    if (pending && isResourceId(invitation.id) && canRevokeInvitation(actorRole, invitation.role)) {
      const revoke = /** @type {HTMLButtonElement} */ (
        el('button', {
          className: 'btn btn-sm btn-outline-danger',
          text: 'Revogar',
          attrs: { type: 'button', 'aria-label': `Revogar o convite de ${email}` },
        })
      );
      revoke.addEventListener('click', () => askRevocation(invitation, revoke));
      action = el('div', { className: 'nx-people__actions' }, [revoke]);
    }
    const created = dated('Criado em', invitation.createdAt);
    return el('li', { className: 'nx-people__item' }, [
      el('span', { className: 'nx-people__icon', attrs: { 'aria-hidden': 'true' } }, [icon(Mail)]),
      el('div', { className: 'nx-people__body' }, [
        el('p', { className: 'nx-people__name' }, [el('span', { text: email })]),
        metaLine([
          // The contract names who issued it only by identifier: the one name this page can
          // state for certain is the person's own.
          created && invitation.invitedBy === session.identityId
            ? el('span', {}, [created, ' por você'])
            : created,
          // With the hour: a pending invitation is refused from that instant on, not from the
          // end of that day.
          pending && dated('Vence em', invitation.expiresAt, { withTime: true }),
          invitation.status === 'EXPIRED' && dated('Venceu em', invitation.expiresAt),
        ]),
      ]),
      el('div', { className: 'nx-people__aside' }, [
        roleBadge(invitation.role),
        el('span', { className: `badge nx-badge ${status.className}`.trim() }, [
          el('span', { className: 'nx-badge__dot', attrs: { 'aria-hidden': 'true' } }),
          status.label,
        ]),
        action,
      ]),
    ]);
  }

  /** The button that opens the creation; the same words wherever it is offered. */
  function inviteButton(className) {
    const button = el('button', { className, attrs: { type: 'button' } }, [
      icon(UserPlus),
      el('span', { text: 'Convidar pessoa' }),
    ]);
    button.addEventListener('click', askInvitation);
    return button;
  }

  const list = pagedList({
    label: 'Convites',
    loadingLabel: 'Carregando os convites',
    className: 'nx-people',
    loadPage: ({ cursor, limit, signal }) => listInvitations(scope, { cursor, limit, signal }),
    // A read may be what finds out that the organization was suspended or is no longer the
    // person's: the page then replaces both lists with that state.
    onFailure: page.leavesPage,
    renderItem: invitationItem,
    renderEmpty: () =>
      emptyState({
        iconNode: MailPlus,
        title: 'Nenhum convite criado',
        description:
          'Convide alguém pelo e-mail e escolha o papel. Você recebe um link para entregar à pessoa.',
        actions: [inviteButton('btn btn-secondary')],
      }),
  });

  return {
    element: list.element,
    inviteButton,
    open: () => void list.open(),
    refresh: () => void list.refresh(),
    cancel: () => list.cancel(),
  };
}
