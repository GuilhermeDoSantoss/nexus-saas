/**
 * Cabeçalho das páginas internas: a marca, a organização na tela com o caminho para outra, e o menu
 * da conta com a saída.
 *
 * Montado por script porque toda página interna tem o mesmo cabeçalho, e uma aplicação de várias
 * páginas só em HTML não tem como incluir um trecho comum; uma função impede que as páginas se
 * afastem umas das outras. A página pública de entrada tem o próprio cabeçalho estático e não usa
 * este.
 *
 * Duas coisas que o produto promete são garantidas aqui, em toda página interna:
 *
 * - A organização na tela é sempre nomeada. Quem trabalha em mais de uma nunca pode ter de
 *   adivinhar onde uma mudança vai cair.
 * - Outra organização está sempre a um passo. Cada item do seletor é um link simples para a página
 *   daquela organização, cujo identificador está no endereço (app-routes.js). Escolher uma é uma
 *   navegação e nada mais: nenhum estado é guardado, nada é escrito em armazenamento, e uma aba
 *   deixada aberta em outra organização não é afetada.
 *
 * O cabeçalho não decide nada sobre acesso. Ele desenha a sessão e a lista de organizações que
 * recebe, ambas respostas da API; uma organização suspensa é listada e identificada, e o que a
 * pessoa pode fazer em qualquer uma é decidido pelo backend quando ela tenta.
 */
// Importado pelo efeito: o módulo registra os listeners delegados que abrem, fecham e tratam o
// teclado de todo `data-bs-toggle="dropdown"`, inclusive os dois desenhados abaixo.
import 'bootstrap/js/src/dropdown.js';
import { Building2, Check, ChevronDown, ChevronsUpDown, LayoutList, LogOut, Plus } from 'lucide';
import markUrl from '../brand/nexus-mark.svg';
import { HOME_PATH } from '../api/session-api.js';
import { NEW_ORGANIZATION_PATH, ORGANIZATIONS_PATH, overviewAddress } from '../utils/app-routes.js';
import { el, render } from '../utils/dom.js';
import { describeRole } from '../utils/roles.js';
import { avatar } from './avatar.js';
import { icon } from './icon.js';

/** Como o menu da conta chama uma pessoa cujo provedor de identidade não informou nome. */
const UNNAMED_ACCOUNT = 'Sua conta';

/**
 * O link da marca: símbolo e nome, levando ao início de uma pessoa conectada.
 *
 * @returns {HTMLElement} uma âncora com o nome acessível "Nexus, página inicial"
 */
function brand() {
  return el(
    'a',
    { className: 'nx-brand', attrs: { href: HOME_PATH, 'aria-label': 'Nexus, página inicial' } },
    [
      // `alt` vazio: o link já tem nome, e o símbolo ao lado da palavra não acrescenta nada.
      el('img', {
        className: 'nx-brand__mark',
        attrs: { src: markUrl, alt: '', width: '28', height: '28' },
      }),
      el('span', { className: 'nx-brand__name', text: 'Nexus' }),
    ],
  );
}

/**
 * Uma organização do seletor: o nome, o papel da pessoa nela, e se está suspensa ou é a que está na
 * tela.
 *
 * Uma situação nunca é só uma cor: "Suspensa" é uma palavra ao lado do papel, e a organização na
 * tela é marcada para a tecnologia assistiva (`aria-current`) além do sinal visual.
 *
 * @param {import('../api/organizations-api.js').MyOrganization} organization um item da lista
 * @param {boolean} current se é a organização que a página mostra
 * @returns {HTMLElement} o item da lista, com um link para a página da organização
 */
function switcherEntry(organization, current) {
  const role = describeRole(organization.role).label;
  const meta = organization.status === 'SUSPENDED' ? `${role} · Suspensa` : role;
  return el('li', {}, [
    el(
      'a',
      {
        className: 'dropdown-item nx-org-switcher__item',
        attrs: {
          href: overviewAddress(organization.id),
          'aria-current': current ? 'true' : null,
        },
      },
      [
        el('span', { className: 'nx-org-switcher__item-text' }, [
          // O nome foi digitado por quem criou a organização: é escrito como texto.
          el('span', { className: 'nx-org-switcher__item-name', text: organization.name }),
          el('span', { className: 'nx-org-switcher__item-meta', text: meta }),
        ]),
        current && icon(Check, { className: 'nx-org-switcher__item-check' }),
      ],
    ),
  ]);
}

/**
 * O seletor de organizações.
 *
 * Sem a lista (ela não pôde ser carregada), o seletor é um link para a página que lista as
 * organizações, onde a falha é informada e pode ser tentada de novo: o caminho para outra
 * organização continua lá.
 *
 * @param {Array<import('../api/organizations-api.js').MyOrganization> | null} organizations as
 *   organizações da pessoa, ou null quando a lista não está disponível
 * @param {string | null} currentId o identificador da organização na tela, se a página tiver uma
 * @returns {HTMLElement} o controle, para ficar depois da marca
 */
function organizationSwitcher(organizations, currentId) {
  if (organizations === null) {
    return el('div', { className: 'nx-org-switcher' }, [
      el(
        'a',
        {
          className: 'btn nx-btn-ghost nx-org-switcher__trigger',
          attrs: { href: ORGANIZATIONS_PATH },
        },
        [icon(Building2), el('span', { className: 'nx-org-switcher__name', text: 'Organizações' })],
      ),
    ]);
  }

  const current = organizations.find((organization) => organization.id === currentId) ?? null;
  const trigger = el(
    'button',
    {
      className: 'btn nx-btn-ghost nx-org-switcher__trigger',
      attrs: { type: 'button', 'data-bs-toggle': 'dropdown', 'aria-expanded': 'false' },
    },
    [
      icon(Building2),
      // O nome acessível é o texto visível mais o que ele é: "Organização atual: Aurora".
      current && el('span', { className: 'visually-hidden', text: 'Organização atual: ' }),
      el('span', {
        className: 'nx-org-switcher__name',
        text: current ? current.name : 'Organizações',
      }),
      icon(ChevronsUpDown, { className: 'nx-org-switcher__caret' }),
    ],
  );

  const entries =
    organizations.length > 0
      ? organizations.map((organization) => switcherEntry(organization, organization === current))
      : [
          el('li', {}, [
            el('p', {
              className: 'dropdown-item-text nx-org-switcher__empty',
              text: 'Você ainda não participa de nenhuma organização.',
            }),
          ]),
        ];

  const menu = el('ul', { className: 'dropdown-menu nx-org-switcher__menu' }, [
    el('li', {}, [el('p', { className: 'dropdown-header', text: 'Suas organizações' })]),
    ...entries,
    el('li', {}, [el('hr', { className: 'dropdown-divider' })]),
    el('li', {}, [
      el('a', { className: 'dropdown-item', attrs: { href: ORGANIZATIONS_PATH } }, [
        icon(LayoutList),
        el('span', { text: 'Ver todas as organizações' }),
      ]),
    ]),
    el('li', {}, [
      el('a', { className: 'dropdown-item', attrs: { href: NEW_ORGANIZATION_PATH } }, [
        icon(Plus),
        el('span', { text: 'Nova organização' }),
      ]),
    ]),
  ]);

  return el('div', { className: 'dropdown nx-org-switcher' }, [trigger, menu]);
}

/**
 * O menu da conta: quem está conectado, e a saída.
 *
 * O nome é o que a plataforma registrou neste login, o mesmo que os colegas veem nas listas de
 * membros; é um dado, e é escrito como texto. A identidade na plataforma fica no menu porque é o
 * que o suporte pede.
 *
 * @param {import('../api/session-api.js').Session} session a sessão da pessoa conectada
 * @param {(button: HTMLButtonElement) => void} onSignOut chamada quando "Sair" é acionado
 * @returns {HTMLElement} o menu, para ficar no fim do cabeçalho
 */
function accountMenu(session, onSignOut) {
  const name = session.displayName;
  const trigger = el(
    'button',
    {
      className: 'btn nx-btn-ghost nx-account-trigger',
      attrs: {
        type: 'button',
        'data-bs-toggle': 'dropdown',
        'aria-expanded': 'false',
        // Contém o nome visível, para a entrada por voz poder acionar o controle pelo que está
        // escrito.
        'aria-label': name ? `Menu da conta de ${name}` : 'Menu da conta',
      },
    },
    [
      avatar({ name }),
      name && el('span', { className: 'nx-account-trigger__name', text: name }),
      icon(ChevronDown),
    ],
  );
  const signOut = el('button', { className: 'dropdown-item', attrs: { type: 'button' } }, [
    icon(LogOut),
    el('span', { text: 'Sair' }),
  ]);
  signOut.addEventListener('click', () => onSignOut(/** @type {HTMLButtonElement} */ (signOut)));

  const menu = el('ul', { className: 'dropdown-menu dropdown-menu-end nx-account-menu' }, [
    el('li', { className: 'nx-account-menu__identity' }, [
      el('p', { className: 'nx-account-menu__label', text: 'Conectado como' }),
      el('p', {
        className: 'nx-account-menu__value nx-account-menu__name',
        text: name ?? UNNAMED_ACCOUNT,
      }),
      el('p', { className: 'nx-account-menu__label', text: 'Identidade na plataforma' }),
      // O identificador vem da API e é escrito como texto.
      el('p', { className: 'nx-account-menu__value nx-code', text: session.identityId }),
    ]),
    el('li', {}, [el('hr', { className: 'dropdown-divider' })]),
    el('li', {}, [signOut]),
  ]);

  return el('div', { className: 'dropdown' }, [trigger, menu]);
}

/**
 * Desenha o cabeçalho no lugar dele.
 *
 * @param {HTMLElement} container o elemento `<header>` da página
 * @param {object} options
 * @param {import('../api/session-api.js').Session} options.session a sessão da pessoa conectada
 * @param {Array<import('../api/organizations-api.js').MyOrganization> | null}
 *   [options.organizations] as organizações da pessoa, ou null quando a lista não pôde ser
 *   carregada
 * @param {string | null} [options.currentOrganizationId] a organização que a página mostra; só é
 *   marcada como atual quando é uma de `organizations`, para um identificador que o backend não
 *   listou nunca pôr um nome no cabeçalho
 * @param {(button: HTMLButtonElement) => void} options.onSignOut chamada quando "Sair" é acionado,
 *   com o botão, para quem chama poder marcá-lo como ocupado enquanto a requisição corre
 * @returns {void}
 */
export function renderAppHeader(
  container,
  { session, organizations = null, currentOrganizationId = null, onSignOut },
) {
  render(
    container,
    el('div', { className: 'nx-container nx-app-header__bar' }, [
      el('div', { className: 'nx-app-header__context' }, [
        brand(),
        organizationSwitcher(organizations, currentOrganizationId),
      ]),
      el('div', { className: 'nx-app-header__actions' }, [accountMenu(session, onSignOut)]),
    ]),
  );
}
