/**
 * Um valor para copiar, com o botão que o copia.
 *
 * O valor fica em um campo só de leitura, e não em um texto: assim ele pode ser selecionado inteiro
 * com o teclado e copiado por quem não tem a área de transferência à disposição (um navegador
 * antigo, uma permissão recusada). Nesse caso o botão seleciona o valor e diz como copiar.
 *
 * O resultado é dito em texto, em uma região anunciada, e não só pela troca do desenho do botão.
 */
import { Check, Copy } from 'lucide';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * Cria o campo.
 *
 * @param {object} options
 * @param {string} options.id identificador do campo, único na página
 * @param {string} options.label o que o valor é
 * @param {string} options.value o valor, escrito como texto
 * @param {string} options.copyText o que o botão diz ("Copiar link")
 * @param {string} options.copiedText o que o botão passa a dizer ("Link copiado")
 * @param {string} options.copiedMessage o que fazer depois de copiar
 * @param {string} options.failedMessage o que dizer quando não foi possível copiar sozinho
 * @returns {{ element: HTMLElement, button: HTMLButtonElement }} `button` recebe o foco de quem
 *   abre uma tela para copiar
 */
export function copyField({
  id,
  label,
  value,
  copyText,
  copiedText,
  copiedMessage,
  failedMessage,
}) {
  const field = /** @type {HTMLInputElement} */ (
    el('input', {
      className: 'form-control nx-code',
      attrs: { id, type: 'text', readonly: true, value, autocomplete: 'off', spellcheck: 'false' },
    })
  );
  field.addEventListener('focus', () => field.select());

  const buttonText = el('span', { text: copyText });
  const glyph = icon(Copy);
  const button = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-primary', attrs: { type: 'button' } }, [glyph, buttonText])
  );
  const feedback = el('p', { className: 'form-text mb-0', attrs: { role: 'status' } });
  button.addEventListener('click', async () => {
    try {
      await navigator.clipboard.writeText(value);
      // Trocado uma vez: em uma segunda cópia o primeiro desenho já saiu do botão.
      glyph.replaceWith(icon(Check, { className: 'nx-icon--done' }));
      buttonText.textContent = copiedText;
      feedback.textContent = copiedMessage;
    } catch {
      field.focus();
      field.select();
      feedback.textContent = failedMessage;
    }
  });

  return {
    element: el('div', {}, [
      el('label', { className: 'form-label', text: label, attrs: { for: id } }),
      el('div', { className: 'nx-copy-field' }, [field, button]),
      feedback,
    ]),
    button,
  };
}
