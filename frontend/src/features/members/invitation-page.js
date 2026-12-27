/**
 * Acceptance of an invitation (`/invitation#token=<token>`): the page an invitation link opens.
 *
 * Depends on `GET /app/api/v1/session`, `GET /app/api/v1/organizations` (for the header) and
 * `POST /app/api/v1/invitations/accept`. States:
 *
 *   loading      the skeleton already in the document;
 *   no token     the link was cut or is not an invitation link: what to ask for;
 *   signed out   the invitation is explained and a sign-in is offered in another tab; when the
 *                person comes back to this tab signed in, the page goes on by itself;
 *   signed in    who is signed in, what accepting means, and the button that accepts;
 *   refused      the reason, by the code of the refusal, and the way out that fits it. A refusal
 *                that cannot change by trying again takes the button away;
 *   accepted     the browser goes to the page of the organization joined;
 *   error        the shared error state, when the session could not be read.
 *
 * Nothing is accepted by opening the link. The request is sent when the person presses the
 * button, once (the button is busy while it runs and stays busy while the browser leaves), and
 * never repeated by the page.
 *
 * The fragment of the address belongs to the token, and the page keeps it that way
 * (`keepTokenInAddress`): the "skip to content" link moves the focus without rewriting the
 * fragment, and an address whose fragment changed under the page (another link pasted in the same
 * tab, or a step in the history) loads the page again, so the invitation the page would accept is
 * always the one the address shows.
 *
 * Why the sign-in opens in another tab: a sign-in always comes back to the fixed start address
 * (the backend follows no destination a request could supply), and the token lives only in the
 * address of this tab (invitation-token.js). Leaving this tab to sign in would lose the
 * invitation; keeping the token across the sign-in would mean storing it, which the interface
 * does not do. The session cookie is shared by the tabs of the browser, so signing in there
 * signs in here.
 *
 * The page decides nothing about the invitation: whether it exists, is still valid and was issued
 * to this person is the backend's answer.
 */
import { MailOpen, Unlink } from 'lucide';
import { listMyOrganizations } from '../../shared/api/organizations-api.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { HOME_PATH, SIGN_IN_PATH, readSession } from '../../shared/api/session-api.js';
import {
  organizationsLink,
  showAppHeader,
  showContent,
  showPageError,
} from '../../shared/components/app-page.js';
import { runWhileBusy, setButtonBusy } from '../../shared/components/busy-button.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { errorState } from '../../shared/components/error-state.js';
import { icon } from '../../shared/components/icon.js';
import { watchSession } from '../../shared/components/session-recovery.js';
import { ORGANIZATIONS_PATH, overviewAddress } from '../../shared/utils/app-routes.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el } from '../../shared/utils/dom.js';
import { isOrganizationId } from '../../shared/utils/identifiers.js';
import { reloadWhenRestoredFromHistory } from '../../shared/utils/page-restore.js';
import { acceptInvitation } from './invitation-api.js';
import { invitationTokenIn } from './invitation-token.js';

const content = /** @type {HTMLElement} */ (document.getElementById('invitation-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

const ASK_FOR_ANOTHER = 'Peça um novo convite a quem administra a organização.';

/**
 * The refusals of an acceptance, in the person's language, by error code.
 *
 * `invitation.not_found` covers a token the backend does not know and an invitation issued to
 * another address: the backend does not tell them apart, so neither does the text.
 */
const MESSAGES = {
  'invitation.not_found': {
    title: 'Não encontramos um convite para a sua conta',
    message:
      'O link pode estar incompleto, ou o convite foi enviado para outro e-mail. Confira se você entrou com a conta do e-mail convidado; se não, saia pelo menu da conta e abra o link do convite de novo.',
  },
  'invitation.not_pending': {
    title: 'Este convite não está mais disponível',
    message: `Ele já foi aceito, foi cancelado ou venceu. Se você já aceitou, a organização está na sua lista. ${ASK_FOR_ANOTHER}`,
  },
  'invitation.already_member': {
    title: 'Você já participa desta organização',
    message: 'Nada mudou: a organização já está na sua lista.',
  },
  'invitation.inviter_not_authorized': {
    title: 'Este convite perdeu a validade',
    message: `Quem convidou não pode mais conceder esse papel. ${ASK_FOR_ANOTHER}`,
  },
  // Reached only when another request recorded the person's membership at the same moment (the
  // backend detects it by the primary key, and that other request won). It is not the case of a
  // membership that was ended before: an acceptance restores that one. The text says only what is
  // known, and the page takes the button away because the membership now exists.
  'organization.membership_already_exists': {
    title: 'Este convite não pôde ser aceito agora',
    message:
      'Sua participação nesta organização foi registrada por outro pedido ao mesmo tempo. Ela deve estar na sua lista de organizações; se não estiver, abra o link do convite de novo.',
  },
  'invitation.recipient_unverified': {
    title: 'Confirme seu e-mail para aceitar',
    message:
      'Um convite vale para um e-mail confirmado. Confirme o seu no provedor de identidade, saia pelo menu da conta e abra o link do convite de novo.',
  },
};

/** Refusals that trying again cannot change: the button that accepts is taken away. */
const FINAL_REFUSALS = new Set([
  'invitation.not_found',
  'invitation.not_pending',
  'invitation.already_member',
  'invitation.inviter_not_authorized',
  'organization.membership_already_exists',
]);

/**
 * Keeps the fragment of the address for the token, for as long as the page is open.
 *
 * Two things would otherwise take the token out of the address, or change it, without loading the
 * page again (a navigation that changes only the fragment loads nothing):
 *
 * - the "skip to content" link is `href="#main"`. Followed as a link it would replace the token by
 *   `#main` and add an entry to the history: a later reload would find no invitation, and "back"
 *   from the organization joined would return to the address with the used token. Here it moves
 *   the focus to the content, which is all it is for, and leaves the address alone;
 * - another invitation link pasted in the same tab, or reached through the history, changes the
 *   fragment under a page that already read the first token. The page would show one address and
 *   accept another invitation. It is loaded again instead, and reads what the address now says.
 *
 * @returns {void}
 */
function keepTokenInAddress() {
  const main = document.getElementById('main');
  document.querySelector('.nx-skip-link')?.addEventListener('click', (event) => {
    event.preventDefault();
    main?.focus();
  });
  window.addEventListener('hashchange', () => window.location.reload());
}

/**
 * Moves the focus to the title of the state just drawn.
 *
 * For when the control that had the focus was replaced together with its state: without this the
 * focus falls back to the document, and the next Tab of somebody using the keyboard starts at the
 * top of the page.
 *
 * @returns {void}
 */
function focusTitle() {
  /** @type {HTMLElement | null} */ (content.querySelector('h1'))?.focus();
}

/** Renders the state for an address without a usable token. */
function showNoToken() {
  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: Unlink,
          title: 'Este link de convite está incompleto',
          description:
            'Abra o link exatamente como você o recebeu. Se ele foi cortado ao ser copiado, peça a quem convidou que envie de novo.',
          headingLevel: 1,
        }),
      ]),
    ]),
  );
}

/**
 * Renders the signed-out state and goes on when the person comes back signed in.
 *
 * The session is read again whenever this tab becomes visible or gets the focus, and when the
 * person says they signed in. The reads stop as soon as one of them finds a session.
 *
 * @param {string} token the token of the invitation
 * @returns {void}
 */
function showSignedOut(token) {
  const watching = new AbortController();
  /** @type {Promise<'signed-in' | 'signed-out' | 'unknown'> | null} */
  let reading = null;

  /**
   * Reads the session; with one, stops watching and moves on to the acceptance.
   *
   * Only the read itself is allowed to fail quietly. A failure while drawing the acceptance is a
   * defect of the page and is left to surface.
   *
   * @returns {Promise<'signed-in' | 'signed-out' | 'unknown'>} what the read found; `unknown` when
   *   the session could not be asked for
   */
  async function read() {
    let state;
    try {
      state = await readSession();
    } catch {
      // Could not ask. Nothing changes, and the next return to the tab asks again.
      return 'unknown';
    }
    if (!state.signedIn) {
      return 'signed-out';
    }
    watching.abort();
    await showSignedIn(state.session, token);
    return 'signed-in';
  }

  /**
   * Reads the session unless a read is already in flight, in which case that one is awaited:
   * coming back to the tab and pressing the button at once make one request, and both wait for
   * its answer.
   *
   * @returns {Promise<'signed-in' | 'signed-out' | 'unknown' | 'stopped'>} what the read that
   *   covers this call found; `stopped` when a session was already found and the page moved on
   */
  function checkAgain() {
    if (watching.signal.aborted) {
      return Promise.resolve(/** @type {const} */ ('stopped'));
    }
    reading ??= read().finally(() => {
      reading = null;
    });
    return reading;
  }

  const { signal } = watching;
  document.addEventListener(
    'visibilitychange',
    () => document.visibilityState === 'visible' && checkAgain(),
    { signal },
  );
  window.addEventListener('focus', () => checkAgain(), { signal });

  const signIn = el('a', {
    className: 'btn btn-primary',
    text: 'Entrar em nova aba',
    // `noopener`: the tab that signs in gets no handle on this page, which holds the token.
    attrs: { href: SIGN_IN_PATH, target: '_blank', rel: 'noopener' },
  });
  const signedIn = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', text: 'Já entrei', attrs: { type: 'button' } })
  );
  const stillOut = el('p', { className: 'small text-secondary mb-0', attrs: { role: 'status' } });
  signedIn.addEventListener('click', async () => {
    stillOut.textContent = '';
    const found = await runWhileBusy(signedIn, checkAgain);
    if (found === 'signed-in') {
      // This button is gone with the state it belonged to: the focus goes to the new one.
      focusTitle();
    } else if (found === 'signed-out') {
      stillOut.textContent =
        'Ainda não encontramos sua sessão. Entre na outra aba e volte para cá.';
    } else if (found === 'unknown') {
      // Not "we found no session": the page could not ask, and the person may well be signed in.
      stillOut.textContent =
        'Não foi possível verificar sua sessão agora. Confira a conexão e tente de novo.';
    }
  });

  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('div', { className: 'nx-invitation__lead' }, [
          el('span', { className: 'nx-empty-state__icon' }, [
            icon(MailOpen, { className: 'nx-icon--lg' }),
          ]),
          el('h1', {
            className: 'nx-invitation__title',
            text: 'Você recebeu um convite para o Nexus',
          }),
        ]),
        el('p', {
          className: 'mb-0',
          text: 'Para aceitar, entre com a conta do e-mail que recebeu o convite. A entrada abre em outra aba; depois de entrar, volte para esta, que guarda o convite.',
        }),
        el('div', { className: 'nx-form-actions' }, [signIn, signedIn]),
        stillOut,
      ]),
    ]),
  );
}

/**
 * Renders the acceptance for a signed-in person.
 *
 * @param {import('../../shared/api/session-api.js').Session} session the signed-in session
 * @param {string} token the token of the invitation
 * @returns {Promise<void>}
 */
async function showSignedIn(session, token) {
  // Another account signed in on another tab while this page was open: the page is drawn again
  // for whoever is signed in now, instead of leaving for the start page as the other pages do.
  // The invitation is in the address of this tab and survives the reload; it is the reason the
  // person came, and changing account is what the page itself suggests to somebody who signed in
  // with the wrong one.
  // The watcher also navigates when the person chooses "go to the entry page" in the notice of a
  // session that ended: that choice is theirs, and it is followed.
  watchSession({
    identityId: session.identityId,
    navigate: (path) =>
      path === HOME_PATH ? window.location.reload() : window.location.replace(path),
  });
  // The header needs the person's organizations. Without them it is still drawn, with the account
  // menu: somebody signed in with the wrong account must be able to sign out from here.
  let organizations;
  try {
    organizations = await listMyOrganizations();
  } catch {
    organizations = null;
  }
  showAppHeader(header, { session, organizations });

  const accept = /** @type {HTMLButtonElement} */ (
    el('button', {
      className: 'btn btn-primary',
      text: 'Aceitar convite',
      attrs: { type: 'button' },
    })
  );
  const later = el('a', {
    className: 'btn btn-secondary',
    text: 'Agora não',
    attrs: { href: HOME_PATH },
  });
  const actions = el('div', { className: 'nx-form-actions' }, [accept, later]);
  const outcome = el('div', { className: 'nx-invitation__outcome' });

  accept.addEventListener('click', async () => {
    outcome.replaceChildren();
    try {
      const accepted = await runWhileBusy(accept, () => acceptInvitation(token));
      if (accepted === undefined) {
        // A second activation while the first request runs: ignored.
        return;
      }
      // Busy until the browser leaves: an activation in that interval would send the used token
      // again and draw "no longer available" over an invitation that was just accepted.
      setButtonBusy(accept, true);
      // `replace`: the address that holds a used token leaves the history of this tab.
      window.location.replace(
        isOrganizationId(accepted.organizationId)
          ? overviewAddress(accepted.organizationId, { joined: '1' })
          : ORGANIZATIONS_PATH,
      );
    } catch (error) {
      // A session that ended is announced by the page's session notice, once; saying it here too
      // would leave a second message on the page after the session came back.
      if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
        return;
      }
      outcome.replaceChildren(errorState(error, { messages: MESSAGES, headingLevel: 2 }));
      if (error instanceof ApiError && FINAL_REFUSALS.has(error.code)) {
        // The button goes away. When it held the focus, the focus moves to what replaces it;
        // somebody who moved on to another control meanwhile keeps their place.
        const held = document.activeElement;
        const wayOut = organizationsLink();
        actions.replaceChildren(wayOut);
        if (held === accept || held === document.body || held === null) {
          wayOut.focus();
        }
      }
    }
  });

  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('div', { className: 'nx-invitation__lead' }, [
          el('span', { className: 'nx-empty-state__icon' }, [
            icon(MailOpen, { className: 'nx-icon--lg' }),
          ]),
          // Focusable by script only: where the focus goes when this state replaces the
          // signed-out one from its own button (`focusTitle`).
          el('h1', {
            className: 'nx-invitation__title',
            text: 'Aceitar convite',
            attrs: { tabindex: '-1' },
          }),
        ]),
        el('p', { className: 'mb-0' }, [
          'Você entrou como ',
          // The name is data recorded from the identity provider: written as text.
          el('strong', { text: session.displayName ?? 'a conta desta sessão' }),
          '. Ao aceitar, você passa a participar da organização que enviou o convite, com o papel definido por quem convidou.',
        ]),
        el('p', {
          className: 'small text-secondary mb-0',
          text: 'O convite vale para o e-mail que o recebeu e só pode ser usado uma vez. Não é você? Saia pelo menu da conta e abra o link do convite de novo.',
        }),
        outcome,
        actions,
      ]),
    ]),
  );
}

/** Reads the address and the session and renders the state they lead to. */
async function start() {
  reloadWhenRestoredFromHistory();
  keepTokenInAddress();
  const token = invitationTokenIn();
  if (token === null) {
    showNoToken();
    return;
  }
  let state;
  try {
    state = await readSession();
  } catch (error) {
    showPageError(content, error);
    return;
  }
  if (state.signedIn) {
    await showSignedIn(state.session, token);
  } else {
    showSignedOut(token);
  }
}

await start();
