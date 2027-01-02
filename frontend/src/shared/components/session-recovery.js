/**
 * O que uma página faz quando a sessão termina com a pessoa trabalhando.
 *
 * Uma sessão termina sozinha depois de 30 minutos sem requisição, ou 8 horas depois do login
 * (docs/security/BROWSER_SESSION.md). A pessoa descobre quando age: a requisição responde `401`.
 * Mandá-la para a página de entrada nesse momento jogaria fora o que ela tivesse digitado. Por isso
 * a página fica como está e oferece um caminho de volta que preserva tudo:
 *
 * 1. Um aviso diz que a sessão terminou e oferece o login em outra aba. O cookie de sessão é
 * compartilhado pelas abas do navegador: entrar lá restaura a sessão aqui. 2. Toda vez que a pessoa
 * volta a esta aba, a sessão é lida de novo. Se for da mesma identidade, o aviso sai e ela repete o
 * que estava fazendo; nada se perdeu. 3. Se for de outra pessoa (um computador compartilhado), esta
 * aba mostra dados de quem saiu: ela vai na hora para a página inicial, que carrega para quem está
 * conectado agora.
 *
 * Regras que importam ao mudar isto:
 *
 * - A identidade é comparada a cada volta à aba, com ou sem aviso na tela. A pessoa pode fechar o
 *   aviso e ir embora, e outra pode entrar em outra aba sem que esta página veja um `401`; dali em
 *   diante, toda requisição desta página sairia como aquela outra pessoa. A leitura conta como
 *   atividade para o limite de inatividade, como qualquer requisição, e só acontece quando alguém
 *   volta à aba.
 * - Nada é repetido sozinho depois do login. A requisição que falhou pode ter sido uma alteração, e
 *   só a pessoa sabe se ainda a quer.
 * - Nenhuma credencial passa por aqui. O login é uma navegação até o backend, que fala com o
 *   provedor de identidade; este código só fica sabendo, por `GET /app/api/v1/session`, quem está
 *   conectado.
 * - O aviso é um diálogo quando a página está livre. Quando um diálogo ou uma gaveta da página está
 *   aberto ou abrindo (o formulário que acabou de falhar pode estar dentro dele), o aviso é
 *   desenhado dentro dessa camada. O Bootstrap não suporta um modal sobre outro: o segundo toma do
 *   primeiro o controle do foco e não o devolve, e a camada que ficou para trás deixa de segurar o
 *   teclado dentro dela. Dentro da camada, o que a pessoa digitou também continua à vista.
 * - "Abrindo" importa tanto quanto "aberto". Uma gaveta que carrega o conteúdo ao abrir recebe o
 *   `401` muito antes do fim da transição, e o Bootstrap só marca uma camada como exibida nesse
 *   fim. Por isso as camadas são acompanhadas pelos eventos delas, de quando começam a abrir até
 *   quando começam a fechar; as classes só são lidas para uma que abriu antes de o acompanhamento
 *   começar.
 * - Dentro de uma camada, o aviso fica antes do corpo, nunca dentro dele: o corpo é o que a tela
 *   redesenha (com o próprio estado de erro, por exemplo), e um redesenho apagaria o aviso. Um
 *   aviso que saiu da página mesmo assim, junto do que o continha, conta como nenhum aviso: a
 *   próxima requisição que não encontrar sessão anuncia de novo.
 * - O aviso pode ser dispensado: o diálogo, fechando-o; o que está em uma camada, fechando a
 *   camada. Uma página que ficou aberta sem sessão mostra só o que já mostrava, e a próxima
 *   requisição dela traz o aviso de volta.
 * - Só existe um aviso, por mais requisições que falhem ao mesmo tempo.
 * - Quando o aviso sai, o foco volta ao controle que a pessoa estava usando. Esse controle é
 *   guardado enquanto o foco se move, e não lido quando o `401` chega: nessa hora ele costuma ser
 *   um botão desabilitado enquanto a requisição dele corre, e o navegador tira o foco de um
 *   controle que fica desabilitado.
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
 * Um diálogo ou uma gaveta do Bootstrap que está na tela e não está saindo, reconhecido pelas
 * classes. Uma gaveta mantém `show` enquanto desliza para fora e acrescenta `hiding`; um diálogo
 * perde `show` na hora.
 */
const SHOWN_OVERLAY = '.modal.show, .offcanvas.show:not(.hiding)';

/** A parte de uma camada em que a tela desenha o conteúdo. */
const OVERLAY_BODY = '.modal-body, .offcanvas-body';

/** Marca o aviso, nas duas formas, para os controles dele não se confundirem com os da página. */
const NOTICE_MARK = 'data-nx-session-notice';

/**
 * Os eventos do Bootstrap que dizem que uma camada começou a abrir, a fechar, ou terminou de
 * fechar.
 */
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
 * @property {() => void} announce mostra o aviso como faz uma requisição que não encontrou a
 *   sessão; para uma página que descobre isso de outra forma, e para a do design system, que mostra
 *   o aviso sem um backend
 * @property {() => void} stop para de acompanhar e retira o aviso, se houver um
 */

/**
 * O aviso na tela.
 *
 * @typedef {object} SessionNotice
 * @property {boolean} closing true depois que este módulo pediu que ele saísse
 * @property {() => void} close retira o aviso e devolve o foco aonde ele estava
 * @property {() => boolean} gone true quando o aviso não está mais na página embora este módulo não
 *   o tenha retirado (a tela removeu o que o continha); nesse caso ele para de acompanhar o que
 *   acompanhava
 */

/**
 * Começa a acompanhar a sessão de uma página.
 *
 * Chame uma vez, depois que a página leu a sessão para a qual é desenhada.
 *
 * @param {object} options
 * @param {string} options.identityId a identidade para a qual a página foi desenhada; a sessão de
 *   outra nunca é aceita como "a sessão voltou"
 * @param {(path: string) => void} [options.navigate] troca de página; existe para a navegação poder
 *   ser observada em um teste
 * @returns {SessionWatcher}
 */
export function watchSession({ identityId, navigate = (path) => window.location.replace(path) }) {
  /** @type {SessionNotice | null} */
  let notice = null;
  /** True enquanto a sessão é relida, para duas voltas à aba fazerem uma requisição só. */
  let checking = false;
  /** True quando a pessoa saiu desta aba depois que a leitura em andamento começou. */
  let leftMeanwhile = false;
  /**
   * True quando a pessoa saiu e voltou enquanto a sessão era lida. Essa leitura pode ter sido
   * respondida antes do que aconteceu na outra aba, então não pode ser a última palavra: quando ela
   * termina, a sessão é lida mais uma vez.
   */
  let returnedMeanwhile = false;
  let stopped = false;
  /**
   * Diálogos e gavetas da página que estão abrindo ou abertos, na ordem em que abriram.
   *
   * @type {Set<HTMLElement>}
   */
  const overlays = new Set();
  /**
   * O controle da página que recebeu o foco por último.
   *
   * @type {HTMLElement | null}
   */
  let lastFocused = null;

  /** Diz se um elemento é o aviso ou está dentro dele. */
  const insideNotice = (element) => element.closest(`[${NOTICE_MARK}]`) !== null;

  /**
   * Uma camada começou a abrir: a partir de agora, o lugar do aviso é dentro dela.
   *
   * O diálogo deste módulo também passa por aqui. Isso não muda nada: enquanto está na página, ele
   * é o aviso, e `announce` não desenha um segundo.
   */
  function onOverlayOpening(event) {
    const overlay = event.target;
    // O listener fica no documento, a última parada do evento: quem fosse cancelar a abertura já o
    // fez.
    if (!event.defaultPrevented && overlay instanceof HTMLElement) {
      overlays.add(overlay);
    }
  }

  /** Uma camada começou a fechar, ou terminou: um aviso desenhado dentro dela sairia junto. */
  function onOverlayLeaving(event) {
    if (!event.defaultPrevented) {
      overlays.delete(event.target);
    }
  }

  /** Guarda onde o foco está, enquanto ele passa pelos controles da página. */
  function onFocusIn(event) {
    if (event.target instanceof HTMLElement && !insideNotice(event.target)) {
      lastFocused = event.target;
    }
  }

  /**
   * A camada da página em que o aviso deve ficar: a última que abriu e ainda está lá, ou uma que já
   * estava na tela quando o acompanhamento começou.
   *
   * @returns {HTMLElement | null}
   */
  function pageOverlay() {
    for (const overlay of overlays) {
      // Retirada da página sem fechar: nenhum evento do Bootstrap avisou.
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
   * O controle que a pessoa estava usando quando se descobriu que a sessão terminou.
   *
   * @returns {HTMLElement | null}
   */
  function whereFocusWas() {
    const active = document.activeElement;
    // No próprio documento quer dizer em lugar nenhum: é onde o navegador deixa o foco depois que o
    // botão que iniciou a requisição foi desabilitado.
    return active instanceof HTMLElement && active !== document.body ? active : lastFocused;
  }

  /** As duas saídas, iguais onde quer que o aviso seja desenhado. */
  function waysOut() {
    const signIn = el('a', {
      className: 'btn btn-primary',
      text: 'Entrar em nova aba',
      // `noopener`: a aba do login não recebe nenhum acesso a esta página.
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

  /** Devolve o foco aonde ele estava antes do aviso, quando esse lugar ainda está na página. */
  function restoreFocus(opener) {
    if (opener?.isConnected) {
      opener.focus();
    }
  }

  /**
   * Mostra o aviso como um diálogo próprio.
   *
   * @param {HTMLElement | null} opener o controle que a pessoa estava usando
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
    /** True quando o diálogo terminou de abrir. */
    let shown = false;
    /** @type {SessionNotice} */
    const dialog = {
      closing: false,
      // Só este módulo tira o diálogo da página, e o esquece quando tira.
      gone: () => false,
      // O Bootstrap ignora `hide()` enquanto um diálogo ainda está abrindo, e a pessoa pode voltar
      // já conectada antes do fim da abertura. Por isso o pedido de fechar é guardado e atendido
      // assim que o diálogo é exibido; sem isso, ele ficaria sobre uma página cuja sessão está boa.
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
    // A tecla Tab fica retida até o aviso estar na tela (modal-opening.js), para o teclado não
    // percorrer a página atrás de um aviso que ainda está abrindo.
    holdTabWhileOpening(element);
    modal.show();
    return dialog;
  }

  /**
   * Mostra o aviso dentro de um diálogo ou de uma gaveta da página que está aberto ou abrindo.
   *
   * A camada mantém o próprio controle de foco e a trava de rolagem, e o aviso fica dentro dos
   * dois. Ele sai com a camada: uma camada fechada leva o conteúdo junto, e a próxima requisição
   * que não encontrar sessão anuncia de novo.
   *
   * @param {HTMLElement} overlay o diálogo ou a gaveta da página
   * @param {HTMLElement | null} opener o controle que a pessoa estava usando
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
          // Tem a aparência do título do alerta sem ser um título: a camada já tem o dela.
          el('p', { className: 'alert-heading', text: TITLE }),
          el('p', { text: EXPLANATION }),
          el('div', { className: 'nx-alert__actions' }, [signIn, leave]),
        ]),
      ],
    );

    /** Tira o aviso da camada e para de acompanhá-la. */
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
    /** Os eventos do Bootstrap sobem pela árvore: só conta o fechamento desta camada. */
    function onOverlayHidden(event) {
      if (event.target === overlay) {
        remove();
      }
    }
    /**
     * Uma camada que ainda abria toma o foco para si quando a transição termina; o caminho de volta
     * o recebe de novo, como acontece em uma que já estava aberta.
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
        // O foco fica dentro da camada. O controle que a pessoa usou pode estar atrás dela (a linha
        // que abriu uma gaveta), e o controle de foco da camada só o tomaria de volta.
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
    // Antes do corpo, e não dentro dele: quem redesenha o corpo é a tela.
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
   * Lê a sessão uma vez e reage a quem está conectado.
   *
   * @returns {Promise<boolean>} false quando não há mais o que comparar: a página está saindo ou
   *   parou de acompanhar
   */
  async function compareIdentity() {
    let state;
    try {
      state = await readSession();
    } catch {
      // Não deu para perguntar: nada muda, e a próxima volta à aba pergunta de novo.
      return !stopped;
    }
    if (stopped) {
      return false;
    }
    if (!state.signedIn) {
      // Ainda sem sessão: o aviso fica, ou a próxima requisição da página o traz.
      return true;
    }
    if (state.session.identityId !== identityId) {
      navigate(HOME_PATH);
      return false;
    }
    // Um aviso que a tela já tirou da página não tem o que fechar nem o que confirmar.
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

  /** A pessoa saiu desta aba: para outra aba ou para outra janela. */
  function onLeave() {
    leftMeanwhile = true;
  }

  /**
   * Lê a sessão quando a pessoa volta a esta aba.
   *
   * Uma leitura de cada vez. O navegador avisa duas vezes de uma volta só (a aba ficou visível, a
   * janela recebeu o foco), e isso faz uma requisição. Uma volta depois de a pessoa sair de novo é
   * outro caso: a leitura em andamento pode ter sido respondida antes de outra pessoa entrar na
   * outra aba. Por isso a volta não é descartada, e a sessão é lida mais uma vez quando a leitura
   * em andamento termina.
   *
   * Só é chamada pelos listeners abaixo, que `stop()` remove; o que ainda pode acontecer depois
   * disso é a resposta de uma leitura que já estava em andamento, e essa é descartada.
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

  /** Mostra o aviso, a menos que já haja um na tela. */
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
      // Fechado como qualquer diálogo, para a página recuperar a rolagem e o foco.
      notice?.close();
    },
  };
}
