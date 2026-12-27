/**
 * Application header of the internal pages: brand, and the account menu with the way out.
 *
 * Built by script because every internal page has the same header and an HTML-only multi-page
 * application has no include mechanism; one function keeps the pages from drifting apart. The
 * public entry page has its own static header and does not use this one.
 *
 * What it shows about the account is what the session contract offers today: the platform
 * identity. The header decides nothing about permissions; it renders the session it is given.
 */
// Imported for its effect: the module registers the delegated listeners that open, close and
// handle the keyboard of every `data-bs-toggle="dropdown"`, including the one rendered below.
import 'bootstrap/js/src/dropdown.js';
import { ChevronDown, LogOut } from 'lucide';
import markUrl from '../brand/nexus-mark.svg';
import { HOME_PATH } from '../api/session-api.js';
import { el, render } from '../utils/dom.js';
import { avatar } from './avatar.js';
import { icon } from './icon.js';

/**
 * The brand link: mark and wordmark, leading to the signed-in start page.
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
      el('span', { text: 'Nexus' }),
    ],
  );
}

/**
 * Renders the header into its container.
 *
 * @param {HTMLElement} container the `<header>` element of the page
 * @param {object} options
 * @param {import('../api/session-api.js').Session} options.session the signed-in session
 * @param {(button: HTMLButtonElement) => void} options.onSignOut called when "Sair" is activated,
 *     with the button so the caller can mark it busy while the request runs
 * @returns {void}
 */
export function renderAppHeader(container, { session, onSignOut }) {
  const trigger = el(
    'button',
    {
      className: 'btn nx-btn-ghost nx-account-trigger',
      attrs: {
        type: 'button',
        'data-bs-toggle': 'dropdown',
        'aria-expanded': 'false',
        'aria-label': 'Menu da conta',
      },
    },
    [avatar(), icon(ChevronDown)],
  );
  const signOut = el('button', { className: 'dropdown-item', attrs: { type: 'button' } }, [
    icon(LogOut),
    el('span', { text: 'Sair' }),
  ]);
  signOut.addEventListener('click', () => onSignOut(/** @type {HTMLButtonElement} */ (signOut)));

  const menu = el('ul', { className: 'dropdown-menu dropdown-menu-end' }, [
    el('li', { className: 'nx-account-menu__identity' }, [
      el('p', { className: 'nx-account-menu__label', text: 'Identidade na plataforma' }),
      // The identifier comes from the API and is written as text.
      el('p', { className: 'nx-account-menu__value nx-code', text: session.identityId }),
    ]),
    el('li', {}, [el('hr', { className: 'dropdown-divider' })]),
    el('li', {}, [signOut]),
  ]);

  render(
    container,
    el('div', { className: 'nx-container nx-app-header__bar' }, [
      brand(),
      el('div', { className: 'nx-app-header__actions' }, [
        el('div', { className: 'dropdown' }, [trigger, menu]),
      ]),
    ]),
  );
}
