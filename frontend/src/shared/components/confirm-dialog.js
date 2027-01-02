/**
 * Diálogo de confirmação: a pausa antes de uma ação que não se desfaz com facilidade (arquivar um
 * projeto, remover um membro, revogar um convite).
 *
 * - Modal: o foco entra no diálogo, fica dentro dele enquanto está aberto (a retenção de foco do
 *   Bootstrap) e volta ao controle que o abriu quando ele fecha, e assim quem usa o teclado nunca
 *   perde o lugar.
 * - Escape, o botão de fechar e um clique fora querem todos dizer "cancelar". A ação destrutiva
 *   nunca é a padrão: o foco começa no botão de cancelar.
 * - O controle que o abriu perde o foco na hora, antes mesmo de o diálogo estar na tela. O fundo
 *   escurecido mantém um segundo clique longe da página, e nada faz o mesmo pelo teclado: um
 *   segundo Enter em um botão que ainda tivesse o foco faria a mesma pergunta de novo, por cima da
 *   primeira, e dois diálogos ao mesmo tempo quebram a retenção de foco dos dois. Pelo mesmo motivo
 *   o Tab é retido até o diálogo estar na tela (modal-opening.js): ele daria o foco a outro
 *   controle da página que está atrás.
 * - A resposta só é "confirmado" quando foi o botão de confirmar que fechou o diálogo. Um clique
 *   nele enquanto o diálogo ainda abre é ignorado, como o Bootstrap o ignora, e nunca é lembrado:
 *   quem depois cancela, cancelou.
 * - Anunciado como um diálogo nomeado pela pergunta e descrito pela consequência
 *   (`aria-labelledby`, `aria-describedby`). O papel e o `aria-modal` não são definidos aqui: o
 *   Bootstrap escreve `role="dialog"` e `aria-modal="true"` em todo modal que mostra, no lugar do
 *   que a marcação tivesse.
 * - O diálogo só pergunta. Ele não executa a ação e não sabe nada de permissões; quem chama envia a
 *   requisição e trata uma recusa do backend.
 */
import Modal from 'bootstrap/js/src/modal.js';
import { el } from '../utils/dom.js';
import { returnFocus } from './focus-return.js';
import { holdTabWhileOpening } from './modal-opening.js';

let sequence = 0;

/**
 * Pede à pessoa que confirme uma ação.
 *
 * @param {object} options
 * @param {string} options.title a pergunta, com o nome do objeto ("Arquivar o projeto Atlas?")
 * @param {string} options.message a consequência de confirmar; inserida como texto
 * @param {string} options.confirmLabel o verbo da ação ("Arquivar projeto"), nunca um "OK" solto
 * @param {string} [options.cancelLabel] o texto do botão de cancelar
 * @param {boolean} [options.destructive] true dá à confirmação a aparência de uma ação destrutiva
 * @returns {Promise<boolean>} termina quando o diálogo é fechado: true só quando confirmado
 */
export function confirmAction({
  title,
  message,
  confirmLabel,
  cancelLabel = 'Cancelar',
  destructive = false,
}) {
  sequence += 1;
  const titleId = `nx-confirm-title-${sequence}`;
  const messageId = `nx-confirm-message-${sequence}`;
  const opener = document.activeElement;
  // Até o diálogo receber o foco, nenhum controle da página pode tê-lo: uma tecla apertada de novo
  // acionaria outra vez quem o abriu.
  if (opener instanceof HTMLElement) {
    opener.blur();
  }

  const cancel = el('button', {
    className: 'btn btn-secondary',
    text: cancelLabel,
    attrs: { type: 'button', 'data-bs-dismiss': 'modal' },
  });
  const confirm = el('button', {
    className: destructive ? 'btn btn-danger' : 'btn btn-primary',
    text: confirmLabel,
    attrs: { type: 'button' },
  });
  const dialog = el(
    'div',
    {
      className: 'modal fade',
      attrs: {
        tabindex: '-1',
        'aria-labelledby': titleId,
        'aria-describedby': messageId,
      },
    },
    [
      el('div', { className: 'modal-dialog modal-dialog-centered' }, [
        el('div', { className: 'modal-content' }, [
          el('div', { className: 'modal-header' }, [
            el('h2', { className: 'modal-title', text: title, attrs: { id: titleId } }),
          ]),
          el('div', { className: 'modal-body' }, [
            el('p', { className: 'mb-0', text: message, attrs: { id: messageId } }),
          ]),
          el('div', { className: 'modal-footer' }, [cancel, confirm]),
        ]),
      ]),
    ],
  );
  document.body.append(dialog);

  return new Promise((resolve) => {
    let confirming = false;
    let confirmed = false;
    const modal = new Modal(dialog);
    // `hide()` não faz nada enquanto a transição de abertura roda, então o clique sozinho não prova
    // nada. A escolha é registrada pelo próprio fechamento: `hide.bs.modal` dispara dentro de
    // `hide()` quando o diálogo começa a fechar de verdade, e só então um clique pendente em
    // confirmar vira a resposta. Qualquer outro jeito de fechar encontra `confirming` falso e
    // responde "cancelado".
    dialog.addEventListener('hide.bs.modal', () => {
      confirmed = confirming;
    });
    confirm.addEventListener('click', () => {
      confirming = true;
      modal.hide();
      confirming = false;
    });
    // A escolha segura recebe o foco, e assim um Enter logo depois de abrir cancela, em vez de
    // destruir.
    dialog.addEventListener('shown.bs.modal', () => cancel.focus(), { once: true });
    dialog.addEventListener(
      'hidden.bs.modal',
      () => {
        modal.dispose();
        dialog.remove();
        returnFocus(opener);
        resolve(confirmed);
      },
      { once: true },
    );
    holdTabWhileOpening(dialog);
    modal.show();
  });
}
