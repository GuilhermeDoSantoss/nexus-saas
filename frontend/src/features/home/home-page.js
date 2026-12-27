/**
 * Start page of a signed-in person (`/home`).
 *
 * Depends on `GET /app/api/v1/session` and `POST /app/logout`. States:
 *
 *   loading     the skeleton already in the document, until the session answers;
 *   signed in   the header with the account menu, a greeting and the session card;
 *   signed out  no content: the browser goes back to the entry page, which says so when the
 *               session ended by its time limits;
 *   error       a message with a retry and the correlation id of the failed request.
 *
 * The page shows what the session contract offers today (the platform identity). It decides
 * nothing about access: the document is public and empty of data, and everything shown comes from
 * an API that requires the session cookie. Restored from the browser's history, it loads again
 * instead of showing what it showed before (page-restore.js).
 */
import { CircleAlert, LogOut, RefreshCw } from 'lucide';
import { renderAppHeader } from '../../shared/components/app-header.js';
import { setButtonBusy } from '../../shared/components/busy-button.js';
import { icon } from '../../shared/components/icon.js';
import { showToast } from '../../shared/components/toast.js';
import {
  ENTRY_PATH,
  providerSignOutTarget,
  readSession,
  signOut,
} from '../../shared/api/session-api.js';
import { el, render } from '../../shared/utils/dom.js';
import { reloadWhenRestoredFromHistory } from '../../shared/utils/page-restore.js';

const content = /** @type {HTMLElement} */ (document.getElementById('home-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

/**
 * True from the activation of a sign-out control until the sign-out fails. The page has two such
 * controls (the account menu and the session card), each with a busy state of its own, so the
 * button alone would not stop a second request started from the other one.
 */
let signingOut = false;

/**
 * Ends the session: the local one through the API, then the identity provider's by navigation.
 *
 * The request is sent once: a second activation, from either control, is ignored while the first
 * is in flight, and the button stays busy until the browser leaves the page. If the local sign-out
 * fails the person is still signed in, is told so, and may try again.
 *
 * @param {import('../../shared/api/session-api.js').Session} session the session being ended
 * @param {HTMLButtonElement} button the control that was activated
 * @returns {Promise<void>}
 */
async function endSession(session, button) {
  if (signingOut) {
    return;
  }
  signingOut = true;
  setButtonBusy(button, true);
  try {
    await signOut();
  } catch {
    signingOut = false;
    setButtonBusy(button, false);
    showToast({
      variant: 'danger',
      title: 'Não foi possível sair',
      message: 'Sua sessão continua ativa. Verifique a conexão e tente novamente.',
    });
    return;
  }
  window.location.assign(providerSignOutTarget(session));
}

/**
 * Renders the signed-in page.
 *
 * @param {import('../../shared/api/session-api.js').Session} session the current session
 * @returns {void}
 */
function showSession(session) {
  renderAppHeader(header, { session, onSignOut: (button) => endSession(session, button) });

  const signOutButton = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      icon(LogOut),
      el('span', { text: 'Sair' }),
    ])
  );
  signOutButton.addEventListener('click', () => endSession(session, signOutButton));

  render(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('h1', { className: 'nx-page-header__title', text: 'Início' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: session.firstAccess
            ? 'Seu acesso foi criado. Boas-vindas ao Nexus.'
            : 'Você está conectado ao Nexus.',
        }),
      ]),
    ]),
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'session-title' } }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('h2', {
          className: 'card-title mb-0',
          text: 'Sua sessão',
          attrs: { id: 'session-title' },
        }),
        el('dl', { className: 'nx-detail-list' }, [
          el('div', {}, [
            el('dt', { className: 'nx-detail-list__term', text: 'Situação' }),
            el('dd', { className: 'nx-detail-list__value' }, [
              el('span', { className: 'badge nx-badge nx-badge--success' }, [
                el('span', { className: 'nx-badge__dot', attrs: { 'aria-hidden': 'true' } }),
                'Ativa',
              ]),
            ]),
          ]),
          el('div', {}, [
            el('dt', { className: 'nx-detail-list__term', text: 'Identidade na plataforma' }),
            // Written as text: the identifier is data returned by the API.
            el('dd', { className: 'nx-detail-list__value nx-code', text: session.identityId }),
          ]),
        ]),
        el('p', {
          className: 'text-secondary mb-0',
          text: 'Por segurança, a sessão termina sozinha depois de um período sem uso. Ao sair, você também pode encerrar o acesso no provedor de identidade.',
        }),
        el('div', {}, [signOutButton]),
      ]),
    ]),
  );
  content.removeAttribute('aria-busy');
}

/**
 * Renders the error state.
 *
 * @param {unknown} error what the session request threw
 * @returns {void}
 */
function showError(error) {
  const retry = el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
    icon(RefreshCw),
    el('span', { text: 'Tentar novamente' }),
  ]);
  retry.addEventListener('click', () => window.location.reload());
  const correlationId = /** @type {{ correlationId?: string | null }} */ (error)?.correlationId;

  render(
    content,
    el('div', { className: 'alert alert-danger nx-alert', attrs: { role: 'alert' } }, [
      icon(CircleAlert, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el('h1', { className: 'alert-heading', text: 'Não foi possível carregar sua sessão' }),
        el('p', {
          text: 'O serviço não respondeu como esperado. Verifique sua conexão e tente novamente em instantes.',
        }),
        correlationId &&
          el('p', { className: 'small' }, [
            'Se o problema continuar, informe este código ao suporte: ',
            el('span', { className: 'nx-code', text: correlationId }),
          ]),
      ]),
    ]),
    el('div', {}, [retry]),
  );
  content.removeAttribute('aria-busy');
}

/** Loads the session and renders the state it leads to. */
async function start() {
  let state;
  try {
    state = await readSession();
  } catch (error) {
    showError(error);
    return;
  }
  if (!state.signedIn) {
    // `replace`: the back button must not return to a page that immediately leaves again. Only a
    // session that ended is announced on the entry page; a visitor who never signed in is not
    // told that a session expired.
    window.location.replace(state.expired ? `${ENTRY_PATH}?session=expired` : ENTRY_PATH);
    return;
  }
  showSession(state.session);
}

reloadWhenRestoredFromHistory();
await start();
