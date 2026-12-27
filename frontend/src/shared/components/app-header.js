/**
 * Application header of the internal pages: brand, the organization in view with the way to
 * another one, and the account menu with the way out.
 *
 * Built by script because every internal page has the same header and an HTML-only multi-page
 * application has no include mechanism; one function keeps the pages from drifting apart. The
 * public entry page has its own static header and does not use this one.
 *
 * Two things the product promises are kept here, on every internal page:
 *
 * - The organization on screen is always named. A person who works in more than one must never
 *   have to guess where a change is about to land.
 * - Another organization is always one step away. Each entry of the switcher is a plain link to
 *   the page of that organization, whose identifier is in the address (app-routes.js), so
 *   choosing one is a navigation and nothing else: no state is kept, nothing is written to
 *   storage, and a tab left open on another organization is not affected.
 *
 * The header decides nothing about access. It draws the session and the list of organizations it
 * is given, both answers of the API; a suspended organization is listed and labelled, and what the
 * person may do in any of them is decided by the backend when they try.
 */
// Imported for its effect: the module registers the delegated listeners that open, close and
// handle the keyboard of every `data-bs-toggle="dropdown"`, including the two rendered below.
import 'bootstrap/js/src/dropdown.js';
import { Building2, Check, ChevronDown, ChevronsUpDown, LayoutList, LogOut, Plus } from 'lucide';
import markUrl from '../brand/nexus-mark.svg';
import { HOME_PATH } from '../api/session-api.js';
import { NEW_ORGANIZATION_PATH, ORGANIZATIONS_PATH, overviewAddress } from '../utils/app-routes.js';
import { el, render } from '../utils/dom.js';
import { describeRole } from '../utils/roles.js';
import { avatar } from './avatar.js';
import { icon } from './icon.js';

/** What the account menu calls a person whose identity provider informed no name. */
const UNNAMED_ACCOUNT = 'Sua conta';

/**
 * The brand link: mark and wordmark, leading to the start of a signed-in person.
 *
 * @returns {HTMLElement} an anchor with the accessible name "Nexus, página inicial"
 */
function brand() {
  return el(
    'a',
    { className: 'nx-brand', attrs: { href: HOME_PATH, 'aria-label': 'Nexus, página inicial' } },
    [
      // Empty alt: the link is already named, and the mark next to the word adds nothing to it.
      el('img', {
        className: 'nx-brand__mark',
        attrs: { src: markUrl, alt: '', width: '28', height: '28' },
      }),
      el('span', { className: 'nx-brand__name', text: 'Nexus' }),
    ],
  );
}

/**
 * One organization of the switcher: its name, the person's role in it, and whether it is
 * suspended or the one on screen.
 *
 * A status is never a color alone: "Suspensa" is a word next to the role, and the organization on
 * screen is marked for assistive technology (`aria-current`) as well as by the check.
 *
 * @param {import('../api/organizations-api.js').MyOrganization} organization an entry of the list
 * @param {boolean} current whether it is the organization the page shows
 * @returns {HTMLElement} the list item, with a link to the page of the organization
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
          // The name was typed by whoever created the organization: written as text.
          el('span', { className: 'nx-org-switcher__item-name', text: organization.name }),
          el('span', { className: 'nx-org-switcher__item-meta', text: meta }),
        ]),
        current && icon(Check, { className: 'nx-org-switcher__item-check' }),
      ],
    ),
  ]);
}

/**
 * The organization switcher.
 *
 * Without a list (it could not be loaded) the switcher is a link to the page that lists the
 * organizations, where the failure is reported and can be retried: the way to another organization
 * is still there.
 *
 * @param {Array<import('../api/organizations-api.js').MyOrganization> | null} organizations the
 *   person's organizations, or null when the list is not available
 * @param {string | null} currentId identifier of the organization on screen, if the page has one
 * @returns {HTMLElement} the control, to be placed after the brand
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
      // The accessible name is the visible text plus what it is: "Organização atual: Aurora".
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
 * The account menu: who is signed in, and the way out.
 *
 * The name is the one the platform recorded at this sign-in, the same colleagues see in the member
 * lists; it is data and is written as text. The platform identity stays in the menu because it is
 * what support asks for.
 *
 * @param {import('../api/session-api.js').Session} session the signed-in session
 * @param {(button: HTMLButtonElement) => void} onSignOut called when "Sair" is activated
 * @returns {HTMLElement} the dropdown, to be placed at the end of the header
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
        // Contains the visible name, so speech input can activate the control by what is shown.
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
      // The identifier comes from the API and is written as text.
      el('p', { className: 'nx-account-menu__value nx-code', text: session.identityId }),
    ]),
    el('li', {}, [el('hr', { className: 'dropdown-divider' })]),
    el('li', {}, [signOut]),
  ]);

  return el('div', { className: 'dropdown' }, [trigger, menu]);
}

/**
 * Renders the header into its container.
 *
 * @param {HTMLElement} container the `<header>` element of the page
 * @param {object} options
 * @param {import('../api/session-api.js').Session} options.session the signed-in session
 * @param {Array<import('../api/organizations-api.js').MyOrganization> | null} [options.organizations]
 *   the person's organizations, or null when the list could not be loaded
 * @param {string | null} [options.currentOrganizationId] the organization the page shows; marked
 *   as current only when it is one of `organizations`, so an identifier the backend did not list
 *   never puts a name in the header
 * @param {(button: HTMLButtonElement) => void} options.onSignOut called when "Sair" is activated,
 *     with the button so the caller can mark it busy while the request runs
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
