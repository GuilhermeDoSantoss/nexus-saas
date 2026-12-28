/**
 * Error state of a page or of a region that failed to load.
 *
 * Every screen that loads data has four states (loading, empty, error, content). This is the
 * third, the same everywhere: what happened, what the person can do, a way to try again when
 * trying again can work, and the code to give to support when the failure is one support would
 * investigate.
 *
 * - The wording comes from error-messages.js, chosen from the status and the code of the error.
 *   Nothing the server wrote is shown.
 * - Announced at once to assistive technology (`role="alert"`): the content the person was
 *   waiting for is not coming. The exception is a session that ended on a page that watches the
 *   session (session-recovery.js): the page is already announcing it, and the same news read
 *   twice is noise. The state is still drawn, so the region is not left empty.
 * - "Tentar novamente" only appears when trying again can work without leaving the page: the
 *   failure can end by itself (no connection, a busy server), or it is the session that ended,
 *   which comes back when the person signs in again. After a refusal, trying again would only
 *   repeat the refusal.
 */
import { CircleAlert, RefreshCw } from 'lucide';
import { describeError } from '../api/error-messages.js';
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * The button that loads again what could not be read, the same wherever it is offered.
 *
 * @param {() => void} onRetry loads again
 * @returns {HTMLElement}
 */
export function retryButton(onRetry) {
  const retry = el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
    icon(RefreshCw),
    el('span', { text: 'Tentar novamente' }),
  ]);
  retry.addEventListener('click', onRetry);
  return retry;
}

/**
 * Builds the error state for a failed request.
 *
 * @param {unknown} error what the request threw
 * @param {object} [options]
 * @param {() => void} [options.onRetry] loads again; the button is offered only when trying again
 *   can work
 * @param {Record<string, { title: string, message: string }>} [options.messages] the screen's
 *   own texts, by error code
 * @param {1 | 2 | 3} [options.headingLevel] level of the title in the outline of the page: 1 when
 *   the error is all the page shows, 2 or 3 inside a section; defaults to 2
 * @param {Array<Node>} [options.actions] other ways out, shown next to the retry button
 * @returns {HTMLElement} the state, ready to replace the content of the region
 */
export function errorState(error, { onRetry, messages, headingLevel = 2, actions = [] } = {}) {
  const description = describeError(error, { messages });

  const buttons = [...actions];
  if (onRetry && description.retryable) {
    buttons.unshift(retryButton(onRetry));
  }

  // Not announced a second time when the page is already saying that the session ended.
  const attrs = isAnnouncedSessionLoss(error) ? {} : { role: 'alert' };

  return el('div', { className: 'nx-error-state' }, [
    el('div', { className: 'alert alert-danger nx-alert', attrs }, [
      icon(CircleAlert, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el(`h${headingLevel}`, { className: 'alert-heading', text: description.title }),
        el('p', { text: description.message }),
        description.supportCode &&
          el('p', { className: 'small' }, [
            'Código de suporte: ',
            // Written as text: the identifier comes from the response.
            el('span', { className: 'nx-code', text: description.supportCode }),
          ]),
      ]),
    ]),
    buttons.length > 0 && el('div', { className: 'nx-error-state__actions' }, buttons),
  ]);
}
