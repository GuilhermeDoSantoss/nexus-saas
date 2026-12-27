/**
 * Creation of an organization (`/new-organization`): the first screen of a person who belongs to
 * none, and the way to another one for everybody else.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * `POST /app/api/v1/organizations`. States:
 *
 *   loading   the skeleton already in the document;
 *   form      name and short name, the second suggested from the first until the person edits it;
 *   refused   the field that must change is marked (a short name already in use, a name or a
 *             short name the API does not accept), or the reason is shown above the fields (too
 *             many organizations created in a short time, a failure of the service). What was
 *             typed is never cleared;
 *   created   the browser goes to the page of the new organization;
 *   error     the shared error state, when the page itself could not load.
 *
 * What the backend does in one transaction, and this page only reports: the organization is
 * created, the person becomes its owner, it starts on the FREE plan with its usage at zero, and
 * the creation is recorded in the audit trail. Either all of it happened or none of it did.
 *
 * Sent once: the form allows one submission at a time, and the request carries an idempotency key
 * that stays the same while the content does (idempotency.js). A double click, or a second attempt
 * after an answer that never arrived, is answered with the organization already created instead
 * of creating another.
 *
 * A session that ends while the form is filled in does not lose it: the page keeps what was typed
 * and offers a sign-in in another tab (session-recovery.js).
 */
import { createOrganization } from '../../shared/api/organizations-api.js';
import { createIdempotentIntent } from '../../shared/api/idempotency.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { setButtonBusy } from '../../shared/components/busy-button.js';
import { bindForm } from '../../shared/components/form.js';
import { ORGANIZATIONS_PATH, overviewAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { isOrganizationId } from '../../shared/utils/identifiers.js';
import {
  NAME_MAX_LENGTH,
  SLUG_MAX_LENGTH,
  SLUG_MIN_LENGTH,
  isValidSlug,
  suggestSlug,
} from './slug.js';

const content = /** @type {HTMLElement} */ (document.getElementById('new-organization-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

const SLUG_RULE = `Use de ${SLUG_MIN_LENGTH} a ${SLUG_MAX_LENGTH} caracteres: letras minúsculas sem acento, números e hífens entre eles.`;

const NAME_TOO_LONG = `Use até ${NAME_MAX_LENGTH} caracteres no nome.`;

/** Texts for the refusals that are about one field of this form, by error code. */
const FIELDS_BY_CODE = {
  'organization.slug_unavailable': {
    field: 'slug',
    message: 'Este identificador já está em uso. Escolha outro.',
  },
  'organization.invalid_slug': { field: 'slug', message: SLUG_RULE },
  // The backend refuses a name for its length and also for control characters and characters
  // that change the direction of the text, which arrive unseen in a pasted name. The code is the
  // same for both, so the text covers both and says what to do about the second.
  'organization.invalid_name': {
    field: 'name',
    message: `O nome precisa ter até ${NAME_MAX_LENGTH} caracteres e não pode ter caracteres de controle. Se ele foi colado, digite-o de novo.`,
  },
};

/** Texts for the refusals about the form as a whole, by error code. */
const MESSAGES = {
  // Cannot happen while the key follows the content; said plainly if a defect ever sends it.
  'provisioning.idempotency_key_reused': {
    title: 'Não foi possível criar a organização',
    message: 'Atualize a página e preencha o formulário de novo.',
  },
};

/**
 * A labelled text field with its help text.
 *
 * @param {object} options
 * @param {string} options.name name of the field, the one the API uses
 * @param {string} options.label visible label
 * @param {string} options.help what to type, shown under the field and read with it
 * @param {Record<string, string | boolean>} [options.attrs] other attributes of the input
 * @returns {{ group: HTMLElement, input: HTMLInputElement }} the block and its input
 */
function textField({ name, label, help, attrs = {} }) {
  const id = `organization-${name}`;
  const input = /** @type {HTMLInputElement} */ (
    el('input', {
      className: 'form-control',
      attrs: { id, name, type: 'text', required: true, 'aria-describedby': `${id}-help`, ...attrs },
    })
  );
  const group = el('div', {}, [
    el('label', { className: 'form-label', text: label, attrs: { for: id } }),
    input,
    el('div', { className: 'form-text', text: help, attrs: { id: `${id}-help` } }),
  ]);
  return { group, input };
}

/**
 * Keeps the short name following the name until the person writes one of their own.
 *
 * A short name cleared by hand goes back to following the name. A suggestion is written through an
 * `input` event, like typing, so a message shown on the short name goes away when its value does.
 *
 * @param {HTMLInputElement} name the name field
 * @param {HTMLInputElement} slug the short name field
 * @returns {void}
 */
function followName(name, slug) {
  let ownSlug = false;
  let suggesting = false;
  slug.addEventListener('input', () => {
    if (!suggesting) {
      ownSlug = slug.value !== '';
    }
  });
  name.addEventListener('input', () => {
    if (ownSlug) {
      return;
    }
    slug.value = suggestSlug(name.value);
    suggesting = true;
    slug.dispatchEvent(new Event('input', { bubbles: true }));
    suggesting = false;
  });
}

/**
 * Checks made before sending, for an immediate answer. The backend validates again.
 *
 * @param {FormData} values the fields as submitted
 * @returns {Record<string, string>} field name to message; empty when all is well
 */
function validate(values) {
  const problems = {};
  // Counted as the backend counts: composed characters, runs of white space as one space. A name
  // the backend would accept is not refused here for how it was typed.
  const name = String(values.get('name') ?? '')
    .normalize('NFC')
    .replace(/\s+/gu, ' ')
    .trim();
  if (name === '') {
    problems.name = 'Informe o nome da organização.';
  } else if (Array.from(name).length > NAME_MAX_LENGTH) {
    problems.name = NAME_TOO_LONG;
  }
  if (!isValidSlug(String(values.get('slug') ?? '').trim())) {
    problems.slug = SLUG_RULE;
  }
  return problems;
}

/**
 * Renders the form.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} page the session and the
 *   organizations the person already has
 * @returns {void}
 */
function showForm({ session, organizations }) {
  const first = organizations.length === 0;
  const name = textField({
    name: 'name',
    label: 'Nome da organização',
    help: 'Como a equipe conhece a empresa, a área ou o cliente.',
    attrs: { autocomplete: 'organization' },
  });
  const slug = textField({
    name: 'slug',
    label: 'Identificador',
    // Only what the backend does: the short name is unique, and a later change of the
    // organization's settings changes the name alone.
    help: `${SLUG_RULE} É único na plataforma e não pode ser alterado depois.`,
    attrs: { autocomplete: 'off', autocapitalize: 'none', spellcheck: 'false' },
  });
  followName(name.input, slug.input);

  const submit = /** @type {HTMLButtonElement} */ (
    el('button', {
      className: 'btn btn-primary',
      text: 'Criar organização',
      attrs: { type: 'submit' },
    })
  );
  const form = /** @type {HTMLFormElement} */ (
    el(
      'form',
      { className: 'nx-stack', attrs: { novalidate: true, 'aria-labelledby': 'page-title' } },
      [
        name.group,
        slug.group,
        el('div', { className: 'nx-form-actions' }, [
          submit,
          !first &&
            el('a', {
              className: 'btn btn-secondary',
              text: 'Cancelar',
              attrs: { href: ORGANIZATIONS_PATH },
            }),
        ]),
      ],
    )
  );

  const intent = createIdempotentIntent();
  bindForm(form, {
    validate,
    fieldsByCode: FIELDS_BY_CODE,
    fieldMessages: { name: FIELDS_BY_CODE['organization.invalid_name'].message, slug: SLUG_RULE },
    messages: MESSAGES,
    // The key below is the same for the same content, so sending again after an answer that
    // never arrived cannot create a second organization.
    safeToRepeat: true,
    submit(values) {
      const organization = {
        name: String(values.get('name')).trim(),
        slug: String(values.get('slug')).trim(),
      };
      return createOrganization(organization, { idempotencyKey: intent.keyFor(organization) });
    },
    onSuccess(created) {
      const { id } =
        /** @type {import('../../shared/api/organizations-api.js').CreatedOrganization} */ (
          created
        );
      // Busy until the browser leaves. The intent is deliberately not ended: a submission that
      // slipped in before the navigation would carry the same key and be answered with this
      // same organization.
      setButtonBusy(submit, true);
      window.location.assign(
        isOrganizationId(id) ? overviewAddress(id, { created: '1' }) : ORGANIZATIONS_PATH,
      );
    },
  });

  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('h1', {
          className: 'nx-page-header__title',
          text: first ? 'Crie sua organização' : 'Nova organização',
          attrs: { id: 'page-title' },
        }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text:
            first && session.firstAccess
              ? 'Seu acesso foi criado. Boas-vindas ao Nexus: a organização é onde sua equipe, seus projetos e suas tarefas ficam.'
              : 'A organização é onde uma equipe, seus projetos e suas tarefas ficam.',
        }),
      ]),
    ]),
    el('div', { className: 'card' }, [el('div', { className: 'card-body' }, [form])]),
    el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'after-title' } }, [
      el('h2', {
        className: 'nx-note__title',
        text: 'O que acontece ao criar',
        attrs: { id: 'after-title' },
      }),
      el('ul', { className: 'nx-note__list' }, [
        el('li', { text: 'Você passa a ser a pessoa proprietária da organização.' }),
        el('li', { text: 'Ela começa no plano FREE, com até 5 projetos ativos.' }),
        el('li', { text: 'A criação fica registrada na trilha de auditoria da organização.' }),
      ]),
      el('p', {
        className: 'nx-note__text',
        text: 'Recebeu um convite? Não é preciso criar outra organização: volte para a aba do convite, ou abra o link de novo, para entrar na que convidou você.',
      }),
    ]),
  );
}

const page = await openAppPage({ header, content });
if (page) {
  showForm(page);
}
