/**
 * As configurações de uma organização (`/settings?organization=<id>`).
 *
 * Os dados que identificam a organização e o único deles que pode ser mudado: o nome. Para quem a
 * administra; um proprietário muda o nome, um administrador lê.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations` (app-page.js) e de `GET` e
 * `PATCH` da organização (organization-settings-api.js). Estados da página:
 *
 *   carregando       o esqueleto que já está no documento;
 *   conteúdo         os dados, com os seus próprios estados de carga e de erro (loaded-region.js);
 *   sem permissão    o papel da pessoa não administra: dito com clareza, com o caminho de volta, e
 *                    nada é pedido à API;
 *   suspensa         a organização está suspensa: nomeada, explicada, nada mais mostrado;
 *   não encontrada   o endereço não nomeia organização desta pessoa.
 *
 * Regras que importam ao alterar isto:
 *
 * - O que é oferecido segue o papel da última resposta sobre a organização, não o de quando a
 *   página foi aberta: a resposta é mais nova. O backend julga a mudança de novo.
 * - A mudança nomeia a versão que a pessoa viu. Quando alguém mudou o nome nesse meio tempo, nada é
 *   sobrescrito e nada é enviado de novo pela página: o diálogo mostra o que é atual e a pessoa
 *   decide (edit-dialog.js).
 * - Quem não é mais proprietário é recusado antes mesmo de a versão ser comparada. O diálogo diz
 *   isso e mantém o que foi digitado; fechá-lo lê a organização de novo, e o botão sai junto com o
 *   papel que o oferecia.
 * - O nome está no cabeçalho, no título do documento e na página, e o papel decide as seções
 *   oferecidas. Uma versão que traz outro nome ou outro papel atualiza todos eles: a tela nunca diz
 *   duas coisas sobre uma organização.
 * - A organização vem do endereço, é ligada a um escopo de organização, e toda requisição passa por
 *   esse escopo.
 */
import { Pencil } from 'lucide';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showAppHeader, showContent } from '../../shared/components/app-page.js';
import { detailItem } from '../../shared/components/detail-list.js';
import { openEditDialog } from '../../shared/components/edit-dialog.js';
import { textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { renderOrganizationNav } from '../../shared/components/organization-nav.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { organizationStatusBadge } from '../../shared/components/organization-status.js';
import { roleWithoutAccess } from '../../shared/components/role-without-access.js';
import { showToast } from '../../shared/components/toast.js';
import { organizationInAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { normalizeName } from '../../shared/utils/names.js';
import { canOpenSettings, canRenameOrganization } from '../../shared/utils/permissions.js';
import { describeRole } from '../../shared/utils/roles.js';
import {
  NAME_FIELDS_BY_CODE,
  NAME_FIELD_MESSAGES,
  NAME_MAX_LENGTH,
  organizationNameProblem,
} from './organization-name.js';
import { readOrganization, renameOrganization } from './organization-settings-api.js';

/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */
/** @typedef {{ value: MyOrganization, etag: string }} OrganizationVersion */

const content = /** @type {HTMLElement} */ (document.getElementById('settings-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** O título do documento quando ele não nomeia organização, como settings.html o declara. */
const PAGE_TITLE = document.title;

/**
 * A recusa de uma versão que não é mais a atual, apontando para o que o diálogo mostra embaixo
 * dela. Fala só deste pedido: o nome pode ter sido mudado por um anterior da mesma pessoa, cuja
 * resposta nunca chegou.
 */
const RENAME_MESSAGES = {
  'organization.version_mismatch': {
    title: 'O nome mudou enquanto você editava',
    message: 'Este envio não alterou nada. Veja abaixo como está agora antes de salvar de novo.',
  },
};

/**
 * Desenha a página para uma pessoa cujo papel administra a organização.
 *
 * @param {object} context
 * @param {import('../../shared/components/app-page.js').AppPage} context.app a sessão e as
 *   organizações da pessoa
 * @param {MyOrganization} context.organization a organização na tela, como o backend a listou para
 *   esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por que passa toda requisição da página
 * @returns {void}
 */
function showSettings({ app, organization, scope }) {
  /** O que foi lido por último sobre a organização; null até a primeira resposta. */
  let version = /** @type {OrganizationVersion | null} */ (null);
  /** A organização como o cabeçalho, a navegação e o título a mostram agora. */
  let shown = organization;

  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'settings',
    organization,
    pageTitle: PAGE_TITLE,
    refresh: () => details.refresh(),
    cancel: () => details.cancel(),
  });

  const eyebrow = el('p', { className: 'nx-page-header__eyebrow' });
  const rename = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button', hidden: true } }, [
      icon(Pencil),
      el('span', { text: 'Alterar nome' }),
    ])
  );
  rename.addEventListener('click', askName);

  /** Escreve o nome onde a página o tem. Foi digitado por uma pessoa: sempre como texto. */
  function writeName() {
    document.title = `Configurações · ${shown.name} · Nexus`;
    eyebrow.textContent = shown.name;
  }

  /**
   * Toma uma versão como a atual, e põe em dia com ela o que está fora dos dados: o botão, o nome
   * acima da página e no título, e o nome e o papel no cabeçalho, com as seções que esse papel
   * recebe.
   *
   * @param {OrganizationVersion} read
   */
  function adopt(read) {
    version = read;
    const { name, role } = read.value;
    rename.hidden = !canRenameOrganization(role);
    // Só quando algo mudou: redesenhar o cabeçalho fecharia os menus dele.
    if (name === shown.name && role === shown.role) {
      return;
    }
    shown = { ...shown, name, role };
    writeName();
    showAppHeader(header, {
      session: app.session,
      organizations: app.organizations.map((listed) => (listed.id === shown.id ? shown : listed)),
      organizationId: shown.id,
    });
    renderOrganizationNav(navigation, { organization: shown, current: 'settings' });
  }

  const details = createLoadedRegion({
    loadingLabel: 'Carregando os dados da organização',
    unavailableText: 'Os dados da organização não puderam ser lidos agora.',
    read: (signal) => readOrganization(scope, { signal }),
    accepts(answer) {
      const { name, slug } = /** @type {OrganizationVersion} */ (answer).value ?? {};
      return typeof name === 'string' && typeof slug === 'string';
    },
    draw(/** @type {OrganizationVersion} */ read) {
      adopt(read);
      const { name, slug, status, role } = read.value;
      return [
        el('dl', { className: 'nx-detail-list' }, [
          detailItem('Nome', name),
          detailItem('Identificador', el('span', { className: 'nx-code', text: slug })),
          detailItem('Situação', organizationStatusBadge(status)),
          detailItem('Seu papel', describeRole(role).label),
          // O valor que as integrações põem no caminho das suas requisições, e que o suporte pede.
          detailItem(
            'Código para integrações',
            el('span', { className: 'nx-code', text: organization.id }),
          ),
        ]),
      ];
    },
    page,
  });

  /**
   * Pede o novo nome e o salva sobre a versão na tela.
   *
   * O campo não tem `maxlength`: o navegador conta o que foi digitado antes de os espaços serem
   * normalizados, e em unidades em que uma pessoa não conta; ele cortaria em silêncio um nome
   * colado que cabe. Um nome longo demais é dito como tal, como na criação de uma organização.
   */
  function askName() {
    if (version === null) {
      return;
    }
    const name = textField({
      idPrefix: 'organization',
      name: 'name',
      label: 'Nome',
      help: `Até ${NAME_MAX_LENGTH} caracteres. Todas as pessoas da organização passam a ver o nome novo.`,
      attrs: { autocomplete: 'off' },
    });
    openEditDialog({
      page,
      title: 'Alterar o nome da organização',
      subject: 'esta organização',
      fields: [
        {
          ...name,
          name: 'name',
          currentLabel: 'Nome atual',
          read: () => normalizeName(name.input.value),
          show: (value) => (name.input.value = value),
          describe: (value) => value,
        },
      ],
      opened: version,
      editableOf: (current) => ({ name: normalizeName(current.name) }),
      validate(values) {
        const problem = organizationNameProblem(/** @type {string} */ (values.name));
        return /** @type {Record<string, string>} */ (problem ? { name: problem } : {});
      },
      unchanged: 'O nome continua o mesmo. Escreva outro, ou cancele.',
      form: {
        fieldsByCode: NAME_FIELDS_BY_CODE,
        fieldMessages: NAME_FIELD_MESSAGES,
        messages: RENAME_MESSAGES,
      },
      readCurrent: (options) => readOrganization(scope, options),
      save: (changes, etag) =>
        renameOrganization(scope, /** @type {string} */ (changes.name), etag),
      onCurrent: (current) => details.show(current),
      onSaved(saved) {
        details.show(saved);
        showToast({ variant: 'success', title: 'Nome alterado', message: saved.value.name });
      },
    });
  }

  writeName();
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        eyebrow,
        el('h1', { className: 'nx-page-header__title', text: 'Configurações' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: 'Os dados que identificam a organização, para quem a administra.',
        }),
      ]),
    ]),
    el('div', { className: 'nx-split' }, [
      el('section', { className: 'card', attrs: { 'aria-labelledby': 'organization-title' } }, [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('div', { className: 'nx-section-header' }, [
            el('h2', {
              className: 'card-title mb-0',
              text: 'Dados da organização',
              attrs: { id: 'organization-title' },
            }),
            rename,
          ]),
          details.element,
        ]),
      ]),
      el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'changes-title' } }, [
        el('h2', {
          className: 'nx-note__title',
          text: 'O que pode mudar',
          attrs: { id: 'changes-title' },
        }),
        el('ul', { className: 'nx-note__list' }, [
          el('li', {
            text: 'O nome: só quem é proprietário altera. A mudança fica registrada na auditoria.',
          }),
          el('li', { text: 'O identificador: foi definido na criação e não muda.' }),
          el('li', {
            text: 'A situação: só a equipe que opera o Nexus suspende ou reativa uma organização.',
          }),
        ]),
      ]),
    ]),
  );
  details.open();
}

/**
 * Decide em que estado a página começa e o desenha.
 *
 * Nada é pedido para um endereço que não nomeia organização desta pessoa, para uma suspensa, nem
 * para um papel que não a administra.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} app a sessão e as organizações da
 *   pessoa
 * @param {string | null} organizationId o identificador do endereço, com a forma já conferida
 * @returns {void}
 */
function start(app, organizationId) {
  const organization = app.organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  if (!canOpenSettings(organization.role)) {
    document.title = `Configurações · ${organization.name} · Nexus`;
    showContent(
      content,
      roleWithoutAccess({
        organization,
        title: 'Seu papel não dá acesso às configurações',
        whoHas: `Em ${organization.name}, as configurações são de quem é proprietário ou administrador. O nome e o identificador da organização estão na visão geral.`,
      }),
    );
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Sair da página fecha o escopo: nada em andamento é entregue a uma página que está saindo.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showSettings({ app, organization, scope });
}

const organizationId = organizationInAddress();
const app = await openAppPage({ header, content, organizationId, navigation, section: 'settings' });
if (app) {
  start(app, organizationId);
}
