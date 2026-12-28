/**
 * What a page does when the session ends while the person is working.
 *
 * A session ends by itself after 30 minutes without a request, or 8 hours after the sign-in
 * (docs/security/BROWSER_SESSION.md). The person finds out when they act: the request answers
 * `401`. Sending them to the entry page at that moment would throw away whatever they had typed,
 * so the page stays as it is and offers a way back that keeps it:
 *
 * 1. A notice says the session ended and offers a sign-in in another tab. The session cookie is
 *    shared by the tabs of the browser, so signing in there restores the session here.
 * 2. Every time the person comes back to this tab, the session is read again. If it belongs to the
 *    same identity, the notice goes away and they repeat what they were doing; nothing was lost.
 * 3. If it belongs to somebody else (a shared computer), this tab is showing data of the person
 *    who left: it goes to the start page at once, which loads for whoever is signed in now.
 *
 * Rules that matter when changing this:
 *
 * - The identity is compared on every return to the tab, with or without a notice on screen. The
 *   person can close the notice and walk away, and somebody else can sign in in another tab
 *   without this page ever seeing a `401`; from then on every request of this page would be sent
 *   as that other person. The read counts as activity for the idle limit, like any request, and
 *   only happens when somebody comes back to the tab.
 * - Nothing is repeated automatically after the sign-in. The failed request may have been a
 *   change, and only the person knows whether they still want it.
 * - No credential passes through here. The sign-in is a navigation to the backend, which talks to
 *   the identity provider; this code only learns, from `GET /app/api/v1/session`, who is signed in.
 * - The notice is a dialog when the page is free. When a dialog or a drawer of the page is open or
 *   opening (the form that just failed may be inside it), the notice is drawn inside that overlay
 *   instead. Bootstrap does not support one modal over another: the second takes the focus trap of
 *   the first and does not give it back, so the overlay left behind no longer keeps the keyboard
 *   inside it. Inside the overlay, the person's content also stays in view.
 * - "Opening" matters as much as "open". A drawer that loads its content when it opens gets the
 *   `401` long before its transition ends, and Bootstrap only marks an overlay as shown at that
 *   end. The overlays are therefore followed by their events, from the moment they start to open
 *   until they start to close; the classes are only read for one that opened before the watching
 *   began.
 * - Inside an overlay the notice is placed before the body, never in it: the body is what a
 *   screen redraws (with its own error state, for instance), and a redraw would erase the notice.
 *   A notice that left the page anyway, with whatever contained it, counts as no notice: the next
 *   request that finds no session announces again.
 * - The notice can be dismissed: the dialog by closing it, the one inside an overlay by closing
 *   the overlay. A page left open without a session shows only what it already showed, and its
 *   next request brings the notice back.
 * - Only one notice exists however many requests fail at once.
 * - When the notice goes away, focus returns to the control the person was using. That control is
 *   remembered as focus moves, not read when the `401` arrives: by then it is usually a button
 *   that is disabled while its request runs, and a browser takes the focus away from a control
 *   that becomes disabled.
 */
import Modal from 'bootstrap/js/src/modal.js';
import { TriangleAlert } from 'lucide';
import { onSessionLost } from '../api/http-client.js';
import { ENTRY_PATH, HOME_PATH, SIGN_IN_PATH, readSession } from '../api/session-api.js';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';
import { holdTabWhileOpening } from './modal-opening.js';
import { showToast } from './toast.js';

const TITLE = 'Sua sessão terminou';

const EXPLANATION =
  'Por segurança, toda sessão tem tempo limitado. Para não perder o que você fez nesta página, entre novamente em uma nova aba e depois volte para cá.';

/**
 * A dialog or a drawer of Bootstrap that is on screen and not on its way out, told by its classes.
 * A drawer keeps `show` while it slides out and adds `hiding`; a dialog loses `show` at once.
 */
const SHOWN_OVERLAY = '.modal.show, .offcanvas.show:not(.hiding)';

/** The part of an overlay a screen draws its content in. */
const OVERLAY_BODY = '.modal-body, .offcanvas-body';

/** Marks the notice, in both forms, so its own controls are told apart from the page's. */
const NOTICE_MARK = 'data-nx-session-notice';

/** The events of Bootstrap that say an overlay started to open, to close, or finished closing. */
const OVERLAY_OPENING = ['show.bs.modal', 'show.bs.offcanvas'];
const OVERLAY_LEAVING = [
  'hide.bs.modal',
  'hide.bs.offcanvas',
  'hidden.bs.modal',
  'hidden.bs.offcanvas',
];
const OVERLAY_SHOWN = ['shown.bs.modal', 'shown.bs.offcanvas'];
const OVERLAY_HIDDEN = ['hidden.bs.modal', 'hidden.bs.offcanvas'];

/**
 * @typedef {object} SessionWatcher
 * @property {() => void} announce shows the notice as a request that found the session gone
 *   does; for a page that learns it another way, and for the design system page, which shows the
 *   notice without a backend
 * @property {() => void} stop stops watching and removes the notice, if there is one
 */

/**
 * The notice on screen.
 *
 * @typedef {object} SessionNotice
 * @property {boolean} closing true once this module asked for it to go away
 * @property {() => void} close removes it and gives the focus back to where it was
 * @property {() => boolean} gone true when the notice is no longer on the page although this
 *   module did not remove it (the screen removed what contained it); it then stops following
 *   whatever it followed
 */

/**
 * Starts watching the session of a page.
 *
 * Call it once, after the page read the session it is drawn for.
 *
 * @param {object} options
 * @param {string} options.identityId the identity the page was drawn for; a session of another
 *   identity is never accepted as "the session came back"
 * @param {(path: string) => void} [options.navigate] replaces the page; exists so the navigation
 *   can be observed in a test
 * @returns {SessionWatcher}
 */
export function watchSession({ identityId, navigate = (path) => window.location.replace(path) }) {
  /** @type {SessionNotice | null} */
  let notice = null;
  /** True while the session is being read again, so two returns to the tab make one request. */
  let checking = false;
  /** True when the person left this tab after the read in flight began. */
  let leftMeanwhile = false;
  /**
   * True when the person left and came back while the session was being read. That read may have
   * been answered before whatever happened in the other tab, so it cannot be the last word: the
   * session is read once more when it ends.
   */
  let returnedMeanwhile = false;
  let stopped = false;
  /**
   * Dialogs and drawers of the page that are opening or open, in the order they opened.
   *
   * @type {Set<HTMLElement>}
   */
  const overlays = new Set();
  /**
   * The control of the page that last received the focus.
   *
   * @type {HTMLElement | null}
   */
  let lastFocused = null;

  /** Whether an element is the notice or is inside it. */
  const insideNotice = (element) => element.closest(`[${NOTICE_MARK}]`) !== null;

  /**
   * An overlay started to open: from now on the notice belongs inside it.
   *
   * The dialog of this module passes through here as well. That changes nothing: while it is on
   * the page it is the notice, and `announce` draws no second one.
   */
  function onOverlayOpening(event) {
    const overlay = event.target;
    // The listener is on the document, the last stop of the event: whoever was going to cancel
    // the opening has done it by now.
    if (!event.defaultPrevented && overlay instanceof HTMLElement) {
      overlays.add(overlay);
    }
  }

  /** An overlay started to close, or finished: a notice drawn inside it would leave with it. */
  function onOverlayLeaving(event) {
    if (!event.defaultPrevented) {
      overlays.delete(event.target);
    }
  }

  /** Remembers where the focus is, as it moves between the controls of the page. */
  function onFocusIn(event) {
    if (event.target instanceof HTMLElement && !insideNotice(event.target)) {
      lastFocused = event.target;
    }
  }

  /**
   * The overlay of the page the notice belongs inside: the last one that opened and is still
   * there, or one that was already on screen when the watching began.
   *
   * @returns {HTMLElement | null}
   */
  function pageOverlay() {
    for (const overlay of overlays) {
      // Removed from the page without closing: no event of Bootstrap ever said so.
      if (!overlay.isConnected) {
        overlays.delete(overlay);
      }
    }
    const followed = [...overlays].at(-1);
    if (followed) {
      return followed;
    }
    const shown = [...document.querySelectorAll(SHOWN_OVERLAY)].at(-1);
    return shown instanceof HTMLElement ? shown : null;
  }

  /**
   * The control the person was using when the session was found gone.
   *
   * @returns {HTMLElement | null}
   */
  function whereFocusWas() {
    const active = document.activeElement;
    // On the document itself means nowhere: that is where a browser leaves the focus after the
    // button that started the request was disabled.
    return active instanceof HTMLElement && active !== document.body ? active : lastFocused;
  }

  /** The two ways out, the same wherever the notice is drawn. */
  function waysOut() {
    const signIn = el('a', {
      className: 'btn btn-primary',
      text: 'Entrar em nova aba',
      // `noopener`: the tab that signs in gets no handle on this page.
      attrs: { href: SIGN_IN_PATH, target: '_blank', rel: 'noopener' },
    });
    const leave = el('button', {
      className: 'btn btn-secondary',
      text: 'Ir para a página de entrada',
      attrs: { type: 'button' },
    });
    leave.addEventListener('click', () => navigate(`${ENTRY_PATH}?session=expired`));
    return { signIn, leave };
  }

  /** Gives the focus back to where it was before the notice, when that is still on the page. */
  function restoreFocus(opener) {
    if (opener?.isConnected) {
      opener.focus();
    }
  }

  /**
   * Shows the notice as a dialog of its own.
   *
   * @param {HTMLElement | null} opener the control the person was using
   * @returns {SessionNotice}
   */
  function showDialog(opener) {
    const { signIn, leave } = waysOut();
    const element = el(
      'div',
      {
        className: 'modal fade',
        attrs: {
          tabindex: '-1',
          'aria-labelledby': 'nx-session-ended-title',
          'aria-describedby': 'nx-session-ended-message',
          [NOTICE_MARK]: '',
        },
      },
      [
        el('div', { className: 'modal-dialog modal-dialog-centered' }, [
          el('div', { className: 'modal-content' }, [
            el('div', { className: 'modal-header' }, [
              el('h2', {
                className: 'modal-title',
                text: TITLE,
                attrs: { id: 'nx-session-ended-title' },
              }),
              el('button', {
                className: 'btn-close',
                attrs: { type: 'button', 'data-bs-dismiss': 'modal', 'aria-label': 'Fechar' },
              }),
            ]),
            el('div', { className: 'modal-body' }, [
              el('p', {
                className: 'mb-0',
                text: EXPLANATION,
                attrs: { id: 'nx-session-ended-message' },
              }),
            ]),
            el('div', { className: 'modal-footer' }, [leave, signIn]),
          ]),
        ]),
      ],
    );
    document.body.append(element);
    const modal = new Modal(element);
    /** True when the dialog finished opening. */
    let shown = false;
    /** @type {SessionNotice} */
    const dialog = {
      closing: false,
      // Only this module takes the dialog off the page, and it forgets it when it does.
      gone: () => false,
      // Bootstrap ignores `hide()` while a dialog is still opening, and a person can be back,
      // signed in, before the opening ends. The request to close is therefore remembered and
      // honoured as soon as the dialog is shown; without this the dialog would stay over a page
      // whose session is fine.
      close() {
        if (dialog.closing) {
          return;
        }
        dialog.closing = true;
        if (shown) {
          modal.hide();
        }
      },
    };
    element.addEventListener(
      'shown.bs.modal',
      () => {
        shown = true;
        if (dialog.closing) {
          modal.hide();
        } else {
          signIn.focus();
        }
      },
      { once: true },
    );
    element.addEventListener(
      'hidden.bs.modal',
      () => {
        modal.dispose();
        element.remove();
        if (notice === dialog) {
          notice = null;
        }
        restoreFocus(opener);
      },
      { once: true },
    );
    // Tab is held until the notice is on screen (modal-opening.js), so the keyboard does not walk
    // the page behind a notice that is still opening.
    holdTabWhileOpening(element);
    modal.show();
    return dialog;
  }

  /**
   * Shows the notice inside a dialog or a drawer of the page that is open or opening.
   *
   * The overlay keeps its own focus trap and scroll lock, and the notice is inside both. It goes
   * away with the overlay: an overlay that was closed takes its content with it, and the next
   * request that finds no session announces again.
   *
   * @param {HTMLElement} overlay the dialog or drawer of the page
   * @param {HTMLElement | null} opener the control the person was using
   * @returns {SessionNotice}
   */
  function showInside(overlay, opener) {
    const { signIn, leave } = waysOut();
    const element = el(
      'div',
      {
        className: 'alert alert-warning nx-alert nx-session-notice',
        attrs: { role: 'alert', [NOTICE_MARK]: '' },
      },
      [
        icon(TriangleAlert, { className: 'nx-alert__icon' }),
        el('div', { className: 'nx-alert__content' }, [
          // Styled as the title of the alert without being a heading: the overlay has its own.
          el('p', { className: 'alert-heading', text: TITLE }),
          el('p', { text: EXPLANATION }),
          el('div', { className: 'nx-alert__actions' }, [signIn, leave]),
        ]),
      ],
    );

    /** Takes the notice out of the overlay and stops following the overlay. */
    function remove() {
      element.remove();
      for (const type of OVERLAY_HIDDEN) {
        overlay.removeEventListener(type, onOverlayHidden);
      }
      for (const type of OVERLAY_SHOWN) {
        overlay.removeEventListener(type, onOverlayShown);
      }
      if (notice === inside) {
        notice = null;
      }
    }
    /** The events of Bootstrap bubble: only the closing of this very overlay counts. */
    function onOverlayHidden(event) {
      if (event.target === overlay) {
        remove();
      }
    }
    /**
     * An overlay that was still opening takes the focus for itself when its transition ends;
     * the way back in gets it again, as it does in an overlay that was already open.
     */
    function onOverlayShown(event) {
      if (event.target === overlay) {
        signIn.focus();
      }
    }
    /** @type {SessionNotice} */
    const inside = {
      closing: false,
      close() {
        inside.closing = true;
        remove();
        // The focus stays inside the overlay. The control the person used may be behind it (the
        // row that opened a drawer), and the overlay's focus trap would only take it back.
        restoreFocus(opener && overlay.contains(opener) ? opener : overlay);
      },
      gone() {
        if (element.isConnected) {
          return false;
        }
        remove();
        return true;
      },
    };
    for (const type of OVERLAY_HIDDEN) {
      overlay.addEventListener(type, onOverlayHidden);
    }
    for (const type of OVERLAY_SHOWN) {
      overlay.addEventListener(type, onOverlayShown);
    }
    // Before the body, not in it: the body is the screen's to redraw.
    const body = overlay.querySelector(OVERLAY_BODY);
    if (body) {
      body.before(element);
    } else {
      (overlay.querySelector('.modal-content') ?? overlay).prepend(element);
    }
    signIn.focus();
    return inside;
  }

  /**
   * Reads the session once and reacts to who is signed in.
   *
   * @returns {Promise<boolean>} false when there is nothing left to compare: the page is leaving
   *   or stopped watching
   */
  async function compareIdentity() {
    let state;
    try {
      state = await readSession();
    } catch {
      // Could not ask: nothing changes, and the next return to the tab asks again.
      return !stopped;
    }
    if (stopped) {
      return false;
    }
    if (!state.signedIn) {
      // Still no session: the notice stays, or the next request of the page brings it.
      return true;
    }
    if (state.session.identityId !== identityId) {
      navigate(HOME_PATH);
      return false;
    }
    // A notice the screen already took off the page has nothing to close and nothing to confirm.
    if (notice && !notice.closing && !notice.gone()) {
      notice.close();
      showToast({
        variant: 'success',
        title: 'Sessão restabelecida',
        message: 'Você pode repetir o que estava fazendo.',
      });
    }
    return true;
  }

  /** The person left this tab: for another tab or for another window. */
  function onLeave() {
    leftMeanwhile = true;
  }

  /**
   * Reads the session when the person comes back to this tab.
   *
   * One read at a time. A browser reports one return twice (the tab became visible, the window
   * got the focus), and that makes one request. A return after the person left again is another
   * matter: the read in flight may have been answered before somebody else signed in in the other
   * tab, so it is not dropped, and the session is read once more when the read in flight ends.
   *
   * Only called by the listeners below, which `stop()` removes; what can still happen after a
   * stop is the answer of a read that was already in flight, and that one is discarded.
   */
  async function checkAgain() {
    if (document.visibilityState !== 'visible') {
      onLeave();
      return;
    }
    if (checking) {
      returnedMeanwhile ||= leftMeanwhile;
      return;
    }
    checking = true;
    try {
      let again = true;
      while (again) {
        leftMeanwhile = false;
        returnedMeanwhile = false;
        again = (await compareIdentity()) && returnedMeanwhile;
      }
    } finally {
      checking = false;
    }
  }

  /** Shows the notice, unless one is already on screen. */
  function announce() {
    if (stopped || (notice && !notice.gone())) {
      return;
    }
    const opener = whereFocusWas();
    const overlay = pageOverlay();
    notice = overlay ? showInside(overlay, opener) : showDialog(opener);
  }

  const stopListening = onSessionLost(announce);
  document.addEventListener('visibilitychange', checkAgain);
  window.addEventListener('focus', checkAgain);
  window.addEventListener('blur', onLeave);
  document.addEventListener('focusin', onFocusIn);
  for (const type of OVERLAY_OPENING) {
    document.addEventListener(type, onOverlayOpening);
  }
  for (const type of OVERLAY_LEAVING) {
    document.addEventListener(type, onOverlayLeaving);
  }

  return {
    announce,
    stop() {
      stopped = true;
      stopListening();
      document.removeEventListener('visibilitychange', checkAgain);
      window.removeEventListener('focus', checkAgain);
      window.removeEventListener('blur', onLeave);
      document.removeEventListener('focusin', onFocusIn);
      for (const type of OVERLAY_OPENING) {
        document.removeEventListener(type, onOverlayOpening);
      }
      for (const type of OVERLAY_LEAVING) {
        document.removeEventListener(type, onOverlayLeaving);
      }
      overlays.clear();
      // Closed as any dialog is, so the page gets its scrolling and its focus back.
      notice?.close();
    },
  };
}
