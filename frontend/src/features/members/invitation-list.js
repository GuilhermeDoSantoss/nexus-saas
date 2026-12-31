/**
 * Os convites da organização na tela: quem foi convidado, a criação de um convite e a revogação de
 * um pendente.
 *
 * Parte da página de membros (members-page.js), que explica as regras que as duas listas seguem. O
 * que é próprio desta:
 *
 * - O backend não envia e-mail. Criar um convite responde um link, e quem convidou o entrega. A
 *   tela diz isso antes e depois da criação.
 * - O link leva o token e só existe na resposta da criação. Ele aparece no mesmo diálogo que o
 *   criou, que não pode ser fechado por Escape, por um clique fora ou por um botão de fechar desde
 *   o envio da criação (change-dialog.js) até a pessoa acionar o controle que diz que o link foi
 *   copiado. Ele não é guardado em lugar nenhum: nem em uma variável que sobreviva ao diálogo, nem
 *   em armazenamento, nem em aviso, nem em log. Um link perdido se resolve revogando o convite e
 *   criando outro.
 * - Por isso a resposta perdida de uma criação nunca termina como sucesso, mesmo quando o convite é
 *   encontrado na lista: sem a resposta não há link. O diálogo diz que o convite existe e como sair
 *   dessa situação.
 * - Um convite termina em um instante, não no fim de um dia. Onde a pessoa decide por ele (o
 *   diálogo do link, o item de um convite pendente), a hora também é escrita.
 * - Copiar usa a área de transferência do navegador quando há uma. Quando não há, o link é
 *   selecionado e a pessoa é orientada a copiá-lo.
 * - A lista só nomeia quem emitiu um convite quando foi a própria pessoa: o contrato responde um
 *   identificador, não um nome.
 */
import { Check, Copy, Mail, MailPlus, UserPlus } from 'lucide';
import { LARGEST_PAGE } from '../../shared/api/cursor-pager.js';
import { OUTCOME_UNKNOWN_TITLE } from '../../shared/api/error-messages.js';
import { itemsOf } from '../../shared/api/read-pages.js';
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
import { roleBadge } from './people-view.js';

/** @typedef {import('./members-api.js').Invitation} Invitation */
/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

/**
 * Por quanto tempo um convite é aceito, como o backend define (docs/architecture/INVITATIONS.md).
 */
export const INVITATION_VALIDITY = '7 dias';

/** O maior endereço de e-mail que a API aceita. */
const EMAIL_MAX_LENGTH = 254;

/** Algo com um `@` e um ponto depois dele: o bastante para pegar um deslize antes da requisição. */
const EMAIL_SHAPE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

const INVALID_EMAIL = 'Informe um e-mail válido, como nome@empresa.com.';

/** Textos das recusas de uma mudança em um convite, por código de erro. */
const INVITATION_MESSAGES = {
  'invitation.not_pending': {
    title: 'Este convite não está mais pendente',
    message: 'Ele já foi aceito, revogado ou venceu. Nada foi alterado.',
  },
  'invitation.not_found': {
    title: 'Não encontramos este convite',
    message: 'Ele não está entre os convites desta organização. Nada foi alterado.',
  },
};

/** As recusas de uma criação que falam de um campo do formulário, por código de erro. */
const INVITATION_FIELDS_BY_CODE = {
  'invitation.already_pending': {
    field: 'email',
    message:
      'Já existe um convite pendente para este e-mail. Revogue-o na lista antes de criar outro.',
  },
  'invitation.invalid_email': { field: 'email', message: INVALID_EMAIL },
};

/** Textos das recusas de uma criação que falam do formulário inteiro, por código de erro. */
const CREATION_MESSAGES = {
  'organization.invalid_member_role': {
    title: 'Papel não aceito',
    message: 'Escolha um dos papéis da lista.',
  },
};

/**
 * A resposta da criação se perdeu e a lista de convites também não pôde ser lida. Repetir é seguro
 * porque o banco aceita um só convite pendente por e-mail na organização.
 */
const INVITATION_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: o convite pode ter sido criado ou não. Criar de novo é seguro: se ele já existir, o Nexus recusa o segundo e avisa aqui.',
};

/**
 * A lista foi lida e o convite não está nela. O texto diz o que foi olhado ("entre os mais
 * recentes") porque só a primeira página é lida.
 */
const INVITATION_NOT_LISTED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'O convite não aparece entre os mais recentes desta organização. Criar de novo é seguro: se ele já existir, o Nexus recusa o segundo e avisa aqui.',
};

/**
 * Há um convite pendente para o e-mail, e o link dele não pode mais ser mostrado. Não se diz que
 * foi este pedido que o criou: a lista não prova isso, e a saída é a mesma.
 */
const INVITATION_WITHOUT_LINK = {
  title: 'Há um convite pendente para este e-mail, sem o link',
  message:
    'O link aparece uma única vez, na resposta do servidor, que não chegou até aqui. Feche esta janela, revogue o convite na lista e crie outro.',
};

/** Como a situação de um convite é mostrada: sempre uma palavra, a cor só a reforça. */
const INVITATION_STATUSES = {
  PENDING: { label: 'Pendente', className: 'nx-badge--primary' },
  ACCEPTED: { label: 'Aceito', className: 'nx-badge--success' },
  REVOKED: { label: 'Revogado', className: '' },
  EXPIRED: { label: 'Vencido', className: 'nx-badge--warning' },
};
const UNKNOWN_STATUS = { label: 'Situação não informada', className: '' };

/** O endereço de um convite, como texto, traga a resposta o que trouxer. */
const emailOf = (invitation) => (typeof invitation.email === 'string' ? invitation.email : '');

/**
 * Cria a lista de convites da página.
 *
 * @param {import('./people-view.js').PeopleContext} context
 * @returns {{ element: HTMLElement, inviteButton: (className: string) => HTMLElement, open: () =>
 *   void, refresh: () => void, cancel: () => void, }} `element` guarda a lista; `inviteButton`
 *   monta um botão que abre a criação, para o cabeçalho da página; `open` inicia a lista, `refresh`
 *   lê a sua página de novo, `cancel` abandona o que está em andamento
 */
export function createInvitationList({ session, organization, scope, page }) {
  const actorRole = organization.role;

  /**
   * Mostra, no diálogo que o criou, o link de um convite.
   *
   * O único momento em que o link existe. O diálogo fica como a criação o deixou, sem poder ser
   * dispensado, e o único controle que o fecha diz o que a pessoa está confirmando.
   *
   * @param {import('../../shared/components/dialog.js').OpenDialog} dialog o diálogo da criação
   * @param {import('./members-api.js').CreatedInvitation} created o convite e o seu link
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
        // Trocado uma vez: em uma segunda cópia o primeiro desenho já saiu do botão.
        copyGlyph.replaceWith(icon(Check));
        copyLabel.textContent = 'Link copiado';
        feedback.textContent = 'Link copiado. Cole na mensagem para a pessoa convidada.';
      } catch {
        // Aqui não há área de transferência (um navegador antigo, uma permissão recusada): o link é
        // selecionado, e a pessoa o copia pelo teclado ou pelo menu do aparelho.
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

  /** Abre o diálogo que cria um convite. */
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
      // Seja o que for que recuse a criação, as listas são lidas de novo quando o diálogo fecha
      // (change-dialog.js): pode haver um convite por trás da recusa (uma resposta que nunca
      // chegou, ou um que outro administrador criou), e é na lista que a pessoa o encontra e o
      // revoga.
      send: (values) =>
        createInvitation(scope, {
          email: String(values.get('email')).trim(),
          role: /** @type {RoleCode} */ (String(values.get('role'))),
        }),
      findOutcome: async (values, { signal }) => {
        const address = String(values.get('email')).trim().toLowerCase();
        const newest = await listInvitations(scope, { cursor: null, limit: LARGEST_PAGE, signal });
        const pending = itemsOf(newest).some(
          (invitation) =>
            invitation?.status === 'PENDING' && emailOf(invitation).toLowerCase() === address,
        );
        return { finding: pending ? INVITATION_WITHOUT_LINK : INVITATION_NOT_LISTED };
      },
      unknownOutcome: INVITATION_UNCONFIRMED,
      onDone: (created, { dialog }) => showInvitationLink(dialog, created),
    });
  }

  /**
   * Confirma e executa a revogação de um convite.
   *
   * @param {Invitation} invitation o convite, como a lista o respondeu
   * @param {HTMLButtonElement} button o controle que foi acionado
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
   * Desenha um convite.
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
          // O contrato só diz quem o emitiu por identificador: o único nome que esta página pode
          // afirmar com certeza é o da própria pessoa.
          created && invitation.invitedBy === session.identityId
            ? el('span', {}, [created, ' por você'])
            : created,
          // Com a hora: um convite pendente é recusado a partir desse instante, não do fim desse
          // dia.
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

  /** O botão que abre a criação; as mesmas palavras onde quer que seja oferecido. */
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
    // Uma leitura pode ser o que descobre que a organização foi suspensa ou não é mais da pessoa: a
    // página então troca as duas listas por esse estado.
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
