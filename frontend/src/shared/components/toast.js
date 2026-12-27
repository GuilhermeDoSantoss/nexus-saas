/**
 * Toasts: short feedback about an action the person just took ("Convite revogado").
 *
 * - A success or information toast closes by itself; an error stays until dismissed, because a
 *   message that vanishes before it is read is the same as no message.
 * - Announced to screen readers: errors interrupt (`role="alert"`), the rest waits for a pause
 *   (`role="status"`).
 * - Title and message are inserted as text, so they may quote data returned by the API.
 * - A toast never carries the only copy of something the person must keep (an invitation link,
 *   for instance): those stay on the page.
 */
import Toast from 'bootstrap/js/src/toast.js';
import { CircleAlert, CircleCheck, Info } from 'lucide';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/** How long a self-closing toast stays: enough to read two short lines. */
const AUTO_HIDE_MILLISECONDS = 6000;

const VARIANTS = {
  success: { iconNode: CircleCheck, role: 'status', live: 'polite', autohide: true },
  info: { iconNode: Info, role: 'status', live: 'polite', autohide: true },
  danger: { iconNode: CircleAlert, role: 'alert', live: 'assertive', autohide: false },
};

/**
 * The fixed corner where toasts stack, created on first use so pages need no markup for it.
 *
 * @returns {HTMLElement} the region, attached to the document body
 */
function region() {
  const existing = document.querySelector('.nx-toast-region');
  if (existing instanceof HTMLElement) {
    return existing;
  }
  const created = el('div', { className: 'nx-toast-region' });
  document.body.append(created);
  return created;
}

/**
 * Shows a toast.
 *
 * @param {object} options
 * @param {'success' | 'info' | 'danger'} [options.variant] kind of feedback; defaults to `info`
 * @param {string} options.title one short line saying what happened
 * @param {string} [options.message] complement, for instance what to do next
 * @returns {HTMLElement} the toast element; it removes itself from the page once hidden
 */
export function showToast({ variant = 'info', title, message }) {
  const settings = VARIANTS[variant] ?? VARIANTS.info;
  const close = el('button', {
    className: 'btn-close',
    attrs: { type: 'button', 'data-bs-dismiss': 'toast', 'aria-label': 'Fechar notificação' },
  });
  const toast = el(
    'div',
    {
      className: `toast nx-toast nx-toast--${variant}`,
      attrs: { role: settings.role, 'aria-live': settings.live, 'aria-atomic': 'true' },
    },
    [
      el('div', { className: 'toast-body nx-toast__body' }, [
        icon(settings.iconNode, { className: 'nx-toast__icon' }),
        el('div', { className: 'nx-toast__content' }, [
          el('p', { className: 'nx-toast__title', text: title }),
          message && el('p', { className: 'nx-toast__message', text: message }),
        ]),
        close,
      ]),
    ],
  );
  region().append(toast);
  toast.addEventListener('hidden.bs.toast', () => toast.remove(), { once: true });
  new Toast(toast, { autohide: settings.autohide, delay: AUTO_HIDE_MILLISECONDS }).show();
  return toast;
}
