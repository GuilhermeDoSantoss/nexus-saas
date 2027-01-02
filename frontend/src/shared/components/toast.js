/**
 * Avisos: um retorno curto sobre uma ação que a pessoa acabou de fazer ("Convite revogado").
 *
 * - Um aviso de sucesso ou de informação fecha sozinho; um de erro fica até ser dispensado, porque
 *   uma mensagem que some antes de ser lida é o mesmo que nenhuma.
 * - Anunciados a leitores de tela: os erros interrompem (`role="alert"`), os demais esperam uma
 *   pausa (`role="status"`).
 * - O título e a mensagem são inseridos como texto, e assim podem citar dados devolvidos pela API.
 * - Um aviso nunca traz a única cópia de algo que a pessoa precisa guardar (o link de um convite,
 *   por exemplo): isso fica na página.
 */
import Toast from 'bootstrap/js/src/toast.js';
import { CircleAlert, CircleCheck, Info } from 'lucide';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/** Quanto tempo fica um aviso que fecha sozinho: o suficiente para ler duas linhas curtas. */
const AUTO_HIDE_MILLISECONDS = 6000;

const VARIANTS = {
  success: { iconNode: CircleCheck, role: 'status', live: 'polite', autohide: true },
  info: { iconNode: Info, role: 'status', live: 'polite', autohide: true },
  danger: { iconNode: CircleAlert, role: 'alert', live: 'assertive', autohide: false },
};

/**
 * O canto fixo em que os avisos se empilham, criado no primeiro uso para as páginas não precisarem
 * de marcação para ele.
 *
 * @returns {HTMLElement} a região, anexada ao corpo do documento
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
 * Mostra um aviso.
 *
 * @param {object} options
 * @param {'success' | 'info' | 'danger'} [options.variant] o tipo de retorno; por padrão, `info`
 * @param {string} options.title uma linha curta que diz o que aconteceu
 * @param {string} [options.message] um complemento, por exemplo o que fazer em seguida
 * @returns {HTMLElement} o elemento do aviso; ele se remove da página depois de escondido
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
