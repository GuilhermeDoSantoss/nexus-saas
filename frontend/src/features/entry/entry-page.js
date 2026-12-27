/**
 * Entry page (`/`): adapts the calls to action to the visitor's session.
 *
 * Depends on `GET /app/api/v1/session` only, and calls it only for a browser that has already used
 * the application. The page is complete without this script; what it adds is:
 *
 *   signed out (default)  "Entrar" starts the sign-in at the backend;
 *   signed in             the same buttons become "Ir para o início";
 *   session ended         a notice explains why the person is back here (`?session=expired`).
 *
 * A failure to read the session is not shown: this is a public page, and "Entrar" still works.
 * Nothing here decides access; the start page and the API check the session again.
 */
import { CircleAlert } from 'lucide';
import { icon } from '../../shared/components/icon.js';
import { readCsrfToken } from '../../shared/api/csrf.js';
import { HOME_PATH, readSession } from '../../shared/api/session-api.js';
import { el, render } from '../../shared/utils/dom.js';

/**
 * Value of the `session` query parameter the start page uses when it sends an expired session
 * back here. The parameter is only ever compared with this constant; it is never written to the
 * page, so it cannot carry markup or choose a destination.
 */
const EXPIRED = 'expired';

/** Tells a person who was sent back from an internal page why that happened. */
function showSessionNotice() {
  const notice = document.getElementById('entry-notice');
  if (!notice || new URLSearchParams(window.location.search).get('session') !== EXPIRED) {
    return;
  }
  render(
    notice,
    el('div', { className: 'alert alert-info nx-alert', attrs: { role: 'status' } }, [
      icon(CircleAlert, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el('p', { text: 'Sua sessão terminou. Entre novamente para continuar de onde parou.' }),
      ]),
    ]),
  );
}

/**
 * Points the sign-in buttons at the start page when the visitor already has a session.
 *
 * The session is only asked for when the browser holds the CSRF cookie, which the backend issues
 * on the first answer of the browser API: its absence means this browser has not used the
 * application, so there is no session to find. A first-time visitor therefore causes no API
 * request at all, which keeps the public page out of the anonymous request budget and the console
 * free of an expected `401`. The cookie is a hint to skip a request, never a proof of a session:
 * with it present, the backend is still the one that answers.
 */
async function reflectSession() {
  if (readCsrfToken() === null) {
    return;
  }
  let state;
  try {
    state = await readSession();
  } catch {
    return;
  }
  if (!state.signedIn) {
    return;
  }
  for (const action of document.querySelectorAll('[data-nx-session-action]')) {
    action.setAttribute('href', HOME_PATH);
    const label = action.querySelector('[data-nx-session-label]') ?? action;
    label.textContent = 'Ir para o início';
  }
}

showSessionNotice();
await reflectSession();
