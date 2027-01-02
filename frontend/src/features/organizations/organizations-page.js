/**
 * As organizações da pessoa conectada (`/organizations`): onde se escolhe uma.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations`, pelo início comum das
 * páginas internas (app-page.js). Estados:
 *
 *   carregando  o esqueleto que já está no documento;
 *   vazia       a pessoa ainda não pertence a nenhuma organização: por quê, e os dois jeitos de
 *               entrar (criar uma, ou abrir o link de convite que recebeu);
 *   conteúdo    um item por organização, com o papel da pessoa e, em uma suspensa, o que a
 *               suspensão significa;
 *   erro        o estado de erro compartilhado.
 *
 * Cada item é um link para a página daquela organização. Escolher uma não grava nada em lugar
 * nenhum: a organização viaja no endereço (app-routes.js), e assim duas abas podem ficar em duas
 * organizações. Uma suspensa é listada e pode ser aberta; a página dela explica a suspensão, e o
 * backend recusa toda operação nela. Uma membership revogada simplesmente não está na lista que o
 * backend devolve.
 */
import { Building2, ChevronRight, Plus } from 'lucide';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { NEW_ORGANIZATION_PATH, overviewAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { describeRole } from '../../shared/utils/roles.js';

const content = /** @type {HTMLElement} */ (document.getElementById('organizations-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

/**
 * O link que leva ao formulário de criação.
 *
 * @param {string} label o texto do link
 * @returns {HTMLElement} um link com a aparência da ação principal
 */
function createLink(label) {
  return el('a', { className: 'btn btn-primary', attrs: { href: NEW_ORGANIZATION_PATH } }, [
    icon(Plus),
    el('span', { text: label }),
  ]);
}

/**
 * Uma organização da lista.
 *
 * O item inteiro é um link só (`stretched-link` no nome), para o alvo ser grande e o nome acessível
 * ser o da organização; o papel e a situação são lidos depois dele, como texto.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization um item da
 *   lista do backend
 * @returns {HTMLElement} o item da lista
 */
function organizationEntry(organization) {
  const suspended = organization.status === 'SUSPENDED';
  return el('li', { className: 'nx-org-list__item' }, [
    el('div', { className: 'nx-org-list__body' }, [
      el('h2', { className: 'nx-org-list__name' }, [
        // O nome foi digitado por quem criou a organização: escrito como texto.
        el('a', {
          className: 'stretched-link nx-org-list__link',
          text: organization.name,
          attrs: { href: overviewAddress(organization.id) },
        }),
      ]),
      el('p', { className: 'nx-org-list__meta' }, [
        el('span', { className: 'badge nx-badge', text: describeRole(organization.role).label }),
        suspended &&
          el('span', { className: 'badge nx-badge nx-badge--warning', text: 'Suspensa' }),
        el('span', { className: 'nx-code nx-org-list__slug', text: organization.slug }),
      ]),
      suspended &&
        el('p', {
          className: 'nx-org-list__note',
          text: 'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão.',
        }),
    ]),
    icon(ChevronRight, { className: 'nx-org-list__chevron' }),
  ]);
}

/**
 * Desenha a página para as organizações que o backend listou.
 *
 * @param {Array<import('../../shared/api/organizations-api.js').MyOrganization>} organizations as
 *   organizações da pessoa
 * @returns {void}
 */
function showOrganizations(organizations) {
  const heading = el('div', { className: 'nx-page-header' }, [
    el('div', {}, [
      el('h1', { className: 'nx-page-header__title', text: 'Suas organizações' }),
      el('p', {
        className: 'nx-page-header__subtitle',
        text: 'Escolha onde trabalhar. Os dados de cada organização ficam separados.',
      }),
    ]),
    organizations.length > 0 && createLink('Nova organização'),
  ]);

  if (organizations.length === 0) {
    showContent(
      content,
      heading,
      el('div', { className: 'card' }, [
        el('div', { className: 'card-body' }, [
          emptyState({
            iconNode: Building2,
            title: 'Você ainda não participa de nenhuma organização',
            description:
              'Crie a sua para começar. Se você recebeu um convite, abra o link do convite para entrar na organização que convidou você.',
            actions: [createLink('Criar organização')],
            headingLevel: 2,
          }),
        ]),
      ]),
    );
    return;
  }

  showContent(
    content,
    heading,
    el(
      'ul',
      { className: 'nx-org-list', attrs: { 'aria-label': 'Suas organizações' } },
      organizations.map(organizationEntry),
    ),
  );
}

const page = await openAppPage({ header, content });
if (page) {
  showOrganizations(page.organizations);
}
