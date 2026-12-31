/**
 * Criação de uma organização (`/new-organization`): a primeira tela de quem não participa de
 * nenhuma, e o caminho para mais uma, para os outros.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations` (app-page.js) e de `POST
 * /app/api/v1/organizations`. Estados:
 *
 *   carregando   o esqueleto que já está no documento;
 *   formulário   nome e identificador, o segundo sugerido a partir do primeiro até a pessoa
 *                editá-lo;
 *   recusado     o campo que precisa mudar é marcado (um identificador em uso, um nome ou um
 *                identificador que a API não aceita), ou o motivo aparece acima dos campos (muitas
 *                organizações criadas em pouco tempo, uma falha do serviço). O que foi digitado
 *                nunca é apagado;
 *   em dúvida    a resposta se perdeu: a página procura a organização na lista da pessoa. Se ela
 *                está lá, a página segue para ela; se não, diz que não sabe e que repetir é seguro;
 *   criada       o navegador vai para a página da organização nova;
 *   erro         o estado de erro comum, quando a própria página não pôde carregar.
 *
 * O que o backend faz em uma transação, e esta página só informa: a organização é criada, a pessoa
 * passa a ser proprietária dela, ela começa no plano FREE com o consumo em zero, e a criação fica
 * registrada na trilha de auditoria. Ou tudo isso aconteceu, ou nada aconteceu.
 *
 * Uma organização por pedido. O formulário permite um envio por vez, e a requisição leva uma chave
 * de idempotência que é a mesma enquanto o conteúdo é o mesmo (idempotency.js): um clique duplo, ou
 * uma segunda tentativa depois de uma resposta que nunca chegou, recebe a organização já criada em
 * vez de criar outra. A chave não cobre quem edita os dados depois de uma resposta perdida: para a
 * API é outro pedido, e ele criaria a segunda organização. Por isso, com um pedido em dúvida, dados
 * diferentes só são enviados depois de a lista mostrar que o primeiro não foi atendido até ali.
 *
 * Uma sessão que termina com o formulário preenchido não o perde: a página mantém o que foi
 * digitado e oferece a entrada em outra aba (session-recovery.js).
 */
import { describeError } from '../../shared/api/error-messages.js';
import { createIdempotentIntent } from '../../shared/api/idempotency.js';
import { createOrganization, listMyOrganizations } from '../../shared/api/organizations-api.js';
import { isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { isOutcomeUnknown, readRealState } from '../../shared/api/unknown-outcome.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { setButtonBusy } from '../../shared/components/busy-button.js';
import { textField } from '../../shared/components/fields.js';
import { bindForm } from '../../shared/components/form.js';
import { ORGANIZATIONS_PATH, overviewAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { isOrganizationId } from '../../shared/utils/identifiers.js';
import { normalizeName } from '../../shared/utils/names.js';
import { PLANS } from '../../shared/utils/plans.js';
import {
  NAME_FIELDS_BY_CODE,
  NAME_FIELD_MESSAGES,
  organizationNameProblem,
} from './organization-name.js';
import { SLUG_MAX_LENGTH, SLUG_MIN_LENGTH, isValidSlug, suggestSlug } from './slug.js';

const content = /** @type {HTMLElement} */ (document.getElementById('new-organization-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

const SLUG_RULE = `Use de ${SLUG_MIN_LENGTH} a ${SLUG_MAX_LENGTH} caracteres: letras minúsculas sem acento, números e hífens entre eles.`;

/** Os textos das recusas que falam de um campo deste formulário, por código de erro. */
const FIELDS_BY_CODE = {
  'organization.slug_unavailable': {
    field: 'slug',
    message: 'Este identificador já está em uso. Escolha outro.',
  },
  'organization.invalid_slug': { field: 'slug', message: SLUG_RULE },
  ...NAME_FIELDS_BY_CODE,
};

/** Os textos das recusas sobre o formulário inteiro, por código de erro. */
const MESSAGES = {
  // Não acontece enquanto a chave acompanha o conteúdo; dito com clareza se um defeito a enviar.
  'provisioning.idempotency_key_reused': {
    title: 'Não foi possível criar a organização',
    message: 'Atualize a página e preencha o formulário de novo.',
  },
};

/**
 * Mantém o identificador acompanhando o nome até a pessoa escrever um próprio.
 *
 * Um identificador apagado à mão volta a acompanhar o nome. A sugestão é escrita por meio de um
 * evento `input`, como a digitação, para a mensagem mostrada no identificador sair junto com o
 * valor.
 *
 * @param {HTMLInputElement} name o campo do nome
 * @param {HTMLInputElement} slug o campo do identificador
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
 * Conferências feitas antes do envio, para uma resposta imediata. O backend valida de novo.
 *
 * @param {FormData} values os campos, como enviados
 * @returns {Record<string, string>} nome do campo para mensagem; vazio quando está tudo certo
 */
function validate(values) {
  const problems = {};
  const nameIssue = organizationNameProblem(normalizeName(values.get('name')));
  if (nameIssue) {
    problems.name = nameIssue;
  }
  if (!isValidSlug(String(values.get('slug') ?? '').trim())) {
    problems.slug = SLUG_RULE;
  }
  return problems;
}

/**
 * Desenha o formulário.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} page a sessão e as organizações
 *   que a pessoa já tem
 * @returns {void}
 */
function showForm({ session, organizations }) {
  const first = organizations.length === 0;
  const name = textField({
    idPrefix: 'organization',
    name: 'name',
    label: 'Nome da organização',
    help: 'Como a equipe conhece a empresa, a área ou o cliente.',
    attrs: { autocomplete: 'organization' },
  });
  const slug = textField({
    idPrefix: 'organization',
    name: 'slug',
    label: 'Identificador',
    // Só o que o backend faz: o identificador é único, e uma mudança posterior nas configurações da
    // organização altera apenas o nome.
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
  /** As organizações que a pessoa já tinha, para reconhecer na lista a que acabou de ser criada. */
  const known = new Set(organizations.map(({ id }) => id));
  /** O último pedido sem resposta, enquanto não se sabe se a organização foi criada. */
  let inDoubt =
    /** @type {{ organization: { name: string, slug: string }, error: unknown } | null} */ (null);

  /**
   * Procura na lista da pessoa a organização de um pedido em dúvida.
   *
   * O identificador é único na plataforma: uma organização com ele, que a pessoa não tinha, é a
   * deste pedido.
   *
   * @param {{ slug: string }} sought
   * @returns {Promise<import('../../shared/api/organizations-api.js').MyOrganization | null>}
   */
  async function findCreated({ slug: soughtSlug }) {
    const mine = await readRealState((signal) => listMyOrganizations({ signal }));
    return mine.find((listed) => listed.slug === soughtSlug && !known.has(listed.id)) ?? null;
  }

  /**
   * Envia o pedido uma vez. Quando a resposta se perde, a lista diz se ele foi atendido; não
   * mostrar nada, ou não poder ser lida, mantém a dúvida.
   */
  async function createOnce(organization) {
    try {
      return await createOrganization(organization, {
        idempotencyKey: intent.keyFor(organization),
      });
    } catch (error) {
      if (!isOutcomeUnknown(error)) {
        throw error;
      }
      inDoubt = { organization, error };
      const created = await findCreated(organization).catch(() => null);
      if (created === null) {
        throw error;
      }
      return created;
    }
  }

  /** O que dizer do pedido em dúvida; null quando não há nenhum. */
  const describeDoubt = () => inDoubt && describeError(inDoubt.error, { safeToRepeat: true });

  const { showError } = bindForm(form, {
    validate,
    fieldsByCode: FIELDS_BY_CODE,
    fieldMessages: { ...NAME_FIELD_MESSAGES, slug: SLUG_RULE },
    messages: MESSAGES,
    // A chave é a mesma para o mesmo conteúdo: enviar de novo depois de uma resposta que nunca
    // chegou não cria uma segunda organização.
    standingDoubt: describeDoubt,
    async submit(values) {
      const organization = {
        name: String(values.get('name')).trim(),
        slug: String(values.get('slug')).trim(),
      };
      const doubtful = inDoubt?.organization;
      if (
        doubtful &&
        (doubtful.name !== organization.name || doubtful.slug !== organization.slug)
      ) {
        // Dados diferentes são outro pedido, com outra chave: antes, o que houve com o primeiro.
        try {
          const created = await findCreated(doubtful);
          if (created !== null) {
            return { earlier: created };
          }
        } catch (error) {
          if (isAnnouncedSessionLoss(error)) {
            throw error;
          }
          return { unchecked: true };
        }
      }
      return { created: await createOnce(organization) };
    },
    onSuccess(result) {
      const { created, earlier } =
        /** @type {{ created?: import('../../shared/api/organizations-api.js').CreatedOrganization,
         *   earlier?: import('../../shared/api/organizations-api.js').MyOrganization,
         *   unchecked?: true }} */ (result);
      if (earlier) {
        // A dúvida acabou, e a organização agora é uma das que a pessoa tem: enviar de novo cria
        // outra, por decisão dela.
        inDoubt = null;
        known.add(earlier.id);
        showError({
          title: 'A organização do seu pedido anterior foi criada',
          message: `“${earlier.name}” já é sua, e os dados de agora não foram enviados. Abra-a, ou envie de novo se quer mesmo criar outra.`,
          action: {
            label: 'Abrir organização',
            run: () => window.location.assign(overviewAddress(earlier.id)),
          },
        });
        return;
      }
      if (!created) {
        showError({
          .../** @type {NonNullable<ReturnType<typeof describeDoubt>>} */ (describeDoubt()),
          note: 'Os dados de agora não foram enviados: não foi possível conferir se a organização do pedido anterior foi criada, e enviá-los poderia criar uma segunda. Tente de novo em instantes.',
        });
        return;
      }
      const { id } = created;
      // Ocupado até o navegador sair. A intenção não é encerrada, de propósito: um envio que
      // escapasse antes da navegação levaria a mesma chave e receberia esta mesma organização.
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
        el('li', {
          text: `Ela começa no plano FREE, com até ${PLANS.FREE.activeProjectLimit} projetos ativos.`,
        }),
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
