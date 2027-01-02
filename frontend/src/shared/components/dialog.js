/**
 * Um diálogo com conteúdo da tela: um formulário, ou um resultado sobre o qual a pessoa precisa
 * agir antes de voltar à página (o link de um convite, exibido uma vez).
 *
 * `confirmAction` (confirm-dialog.js) faz uma pergunta de sim ou não e é a ferramenta certa para
 * isso. Este é para todo o resto que uma tela põe na frente da página, e reúne em um lugar as
 * regras que um diálogo precisa seguir:
 *
 * - Modal: o foco entra no diálogo, fica dentro dele enquanto está aberto (o controle de foco do
 *   Bootstrap) e volta ao controle que o abriu quando ele fecha. Quando esse controle não pode mais
 *   recebê-lo (a lista a que pertencia foi redesenhada, ou o que ele oferecia acabou enquanto o
 *   diálogo estava aberto e ele está escondido ou desabilitado), o foco vai para o conteúdo
 *   principal: quem usa o teclado nunca é mandado de volta ao topo do documento.
 * - Nomeado pelo próprio título (`aria-labelledby`). O papel e o `aria-modal` são escritos pelo
 *   Bootstrap em todo modal que ele mostra.
 * - O foco começa onde quem chama disser; por padrão, no primeiro campo ou botão do conteúdo. Um
 *   diálogo cujo primeiro controle é destrutivo deve indicar outro.
 * - O controle que o abriu perde o foco na hora, antes mesmo de o diálogo estar na tela. O fundo
 *   escurecido mantém um segundo clique longe da página, e nada faz o mesmo pelo teclado: um
 *   segundo Enter em um botão que ainda tivesse o foco abriria um segundo diálogo sobre o primeiro,
 *   e dois ao mesmo tempo quebram o controle de foco dos dois (medido no Chromium: três toques,
 *   três diálogos). Pelo mesmo motivo, a tecla Tab fica retida até o diálogo estar na tela
 *   (modal-opening.js): ela daria o foco a outro controle da página atrás.
 * - Enquanto pode ser dispensado, Escape, o botão de fechar e um clique fora o fecham. Um diálogo
 *   que mostra algo que a pessoa perderia ao fechá-lo sem querer não pode: ele não tem botão de
 *   fechar, ignora o Escape e o clique fora, e só é fechado por um controle do próprio conteúdo que
 *   chame `close()`. O mesmo pode ser decidido por um tempo (`setDismissible`): um formulário com a
 *   requisição em andamento segura o diálogo até a resposta, porque ela é mostrada nele e a mudança
 *   não pode ser chamada de volta.
 * - O que ele mostra pode ser trocado enquanto está aberto (`replace`), e assim um fluxo fica em um
 *   diálogo só: um formulário e depois o resultado, sem um segundo diálogo abrindo sobre a página.
 *   Se ele pode ser dispensado é decidido de novo a cada troca.
 * - Um diálogo que está fechando não aceita mais nada. Ele continua na tela pelo instante que a
 *   saída dura, com os controles como estavam: sem isso, um segundo clique no botão que acabou de
 *   criar algo o criaria de novo, e a criação de uma tarefa ou de um projeto não tem chave que diga
 *   à API que é a mesma.
 * - O diálogo se retira do documento depois de fechado, e nada do que mostrou (um formulário com um
 *   e-mail, um link com um token) fica na página.
 *
 * O diálogo não guarda nenhuma lógica da tela: quem chama monta o conteúdo, liga os controles e
 * decide quando fechar.
 */
import Modal from 'bootstrap/js/src/modal.js';
import { el, render } from '../utils/dom.js';
import { returnFocus } from './focus-return.js';
import { holdTabWhileOpening } from './modal-opening.js';

let sequence = 0;

/** O que pode receber o foco inicial quando quem chama não indica nada. */
const FIRST_CONTROL =
  'input:not([type="hidden"]):not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled])';

/**
 * @typedef {object} DialogView
 * @property {string} title o assunto do diálogo; inserido como texto
 * @property {Array<Node | string | null | undefined | false>} content o que o diálogo mostra,
 *   dentro do corpo
 * @property {boolean} [dismissible] false para um conteúdo que não pode ser fechado sem querer; por
 *   padrão, true
 * @property {HTMLElement | null} [initialFocus] o controle que recebe o foco quando o conteúdo está
 *   na tela; por padrão, o primeiro campo ou botão do conteúdo
 */

/**
 * @typedef {object} OpenDialog
 * @property {HTMLElement} element o próprio diálogo, para quem precisa olhar dentro dele
 * @property {(view: DialogView) => void} replace mostra outra coisa no mesmo diálogo e leva o foco
 *   até ela
 * @property {(mayDismiss: boolean) => void} setDismissible diz se Escape, o botão de fechar e um
 *   clique fora fecham o diálogo daqui em diante, sem mudar o que ele mostra
 * @property {() => void} close fecha o diálogo, possa ele ser dispensado ou não; pode ser chamado
 *   enquanto ele ainda abre, e mais de uma vez
 * @property {Promise<void>} closed termina quando o diálogo saiu e o foco está de volta na página
 */

/**
 * Abre um diálogo.
 *
 * @param {DialogView} view o que o diálogo mostra primeiro
 * @returns {OpenDialog}
 */
export function openDialog(view) {
  sequence += 1;
  const titleId = `nx-dialog-title-${sequence}`;
  const opener = document.activeElement;
  // Até o diálogo receber o foco, nenhum controle da página pode tê-lo: a tecla apertada de novo
  // acionaria outra vez quem o abriu.
  if (opener instanceof HTMLElement) {
    opener.blur();
  }

  const title = el('h2', { className: 'modal-title', attrs: { id: titleId } });
  const dismiss = /** @type {HTMLButtonElement} */ (
    el('button', {
      className: 'btn-close',
      attrs: { type: 'button', 'data-bs-dismiss': 'modal', 'aria-label': 'Fechar' },
    })
  );
  const body = el('div', { className: 'modal-body' });
  const element = el(
    'div',
    { className: 'modal fade', attrs: { tabindex: '-1', 'aria-labelledby': titleId } },
    [
      el('div', { className: 'modal-dialog modal-dialog-centered modal-dialog-scrollable' }, [
        el('div', { className: 'modal-content' }, [
          el('div', { className: 'modal-header' }, [title, dismiss]),
          body,
        ]),
      ]),
    ],
  );

  let dismissible = true;
  let shown = false;
  let closing = false;
  /** @type {HTMLElement | null} */
  let wantedFocus = null;

  /** Põe o foco no que quem chama indicou, ou no primeiro controle do conteúdo. */
  function focusContent() {
    const target = wantedFocus ?? body.querySelector(FIRST_CONTROL);
    if (target instanceof HTMLElement) {
      target.focus();
    }
  }

  /** Decide se Escape, o botão de fechar e um clique fora fecham o diálogo. */
  function setDismissible(mayDismiss) {
    dismissible = mayDismiss;
    // Um controle escondido não pode manter o foco: ele vai para o próprio diálogo, nunca para a
    // página.
    if (!mayDismiss && document.activeElement === dismiss) {
      element.focus();
    }
    dismiss.hidden = !mayDismiss;
  }

  /** Desenha um conteúdo; o foco só o acompanha quando o diálogo já está na tela. */
  function show({ title: text, content, dismissible: mayDismiss = true, initialFocus = null }) {
    title.textContent = text;
    render(body, ...content);
    setDismissible(mayDismiss);
    wantedFocus = initialFocus;
    if (shown) {
      focusContent();
    }
  }

  show(view);
  document.body.append(element);

  // O Bootstrap fixa "estático ou não" quando o modal é criado. Ele é criado estático, e a dispensa
  // é concedida aqui, na hora em que é pedida: Escape e um clique fora chegam a
  // `hidePrevented.bs.modal`, e cancelar esse evento também cancela a animação de recusa.
  const modal = new Modal(element, { backdrop: 'static', keyboard: false });
  element.addEventListener('hidePrevented.bs.modal', (event) => {
    if (dismissible) {
      event.preventDefault();
      modal.hide();
    }
  });

  element.addEventListener(
    'shown.bs.modal',
    () => {
      shown = true;
      // Um fechamento pedido enquanto o diálogo abria é feito agora: o Bootstrap ignora `hide()`
      // durante a transição de abertura.
      if (closing) {
        modal.hide();
        return;
      }
      focusContent();
    },
    { once: true },
  );

  /** Tira o diálogo de uso: daqui em diante ele é só algo que está saindo. */
  function retire() {
    element.inert = true;
    // O navegador só tira o foco de um elemento inerte na próxima vez que pinta a tela (medido no
    // Chromium), e um Enter apertado antes disso ainda enviaria o formulário.
    const focused = document.activeElement;
    if (focused instanceof HTMLElement && element.contains(focused)) {
      focused.blur();
    }
  }
  // Quem quer que o feche: um controle do conteúdo, o botão de fechar, Escape ou um clique fora.
  element.addEventListener('hide.bs.modal', retire);

  const closed = new Promise((resolve) => {
    element.addEventListener(
      'hidden.bs.modal',
      () => {
        modal.dispose();
        element.remove();
        returnFocus(opener);
        resolve();
      },
      { once: true },
    );
  });

  holdTabWhileOpening(element);
  modal.show();

  return {
    element,
    replace: show,
    setDismissible,
    close() {
      closing = true;
      // Aqui também, porque um diálogo que ainda abre só começa a fechar depois de estar na tela.
      retire();
      if (shown) {
        modal.hide();
      }
    },
    closed: /** @type {Promise<void>} */ (closed),
  };
}
