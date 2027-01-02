/**
 * A confirmação do banco, que todo cartão de débito exige antes da cobrança (3DS).
 *
 * Enquanto ela acontece, este quadro fica no lugar do formulário: mudar o meio ou o cartão no meio
 * do caminho confirmaria uma compra e enviaria outra. Os campos continuam onde estavam, e voltam
 * como foram deixados.
 *
 * Regras que importam ao mudar isto:
 *
 * - Nada é cobrado aqui. O resultado é um identificador, que a compra leva em seguida; sem ele não
 *   há compra, e quem desiste no meio não deixa pagamento nenhum em aberto.
 * - Confirmado ou não, quem decide é o provedor, ao receber a cobrança. A página só sabe se o
 *   caminho chegou ao fim.
 * - A desistência está sempre à mão. Antes de o banco abrir a janela dele, ela devolve o
 *   formulário; depois, recarrega a página, porque a biblioteca não tem como ser interrompida, e o
 *   que ela tivesse aberto ficaria por cima da tela.
 * - Uma resposta que chega depois da desistência ou do prazo não é usada.
 * - A sessão e o identificador são credenciais: ficam na memória e não entram em mensagem nenhuma.
 */
import { Hourglass, ShieldCheck } from 'lucide';
import { openCardAuthentication } from '../../shared/api/payments-api.js';
import { ApiError } from '../../shared/api/problem.js';
import { icon } from '../../shared/components/icon.js';
import { el, render } from '../../shared/utils/dom.js';

/** @typedef {import('../../shared/components/form.js').FormMessage} FormMessage */

/**
 * O que a confirmação entrega: o identificador que a compra leva, o motivo de não haver um, ou a
 * desistência de quem comprava.
 *
 * @typedef {{ id: string } | { refused: FormMessage } | { abandoned: true }} AuthenticationResult
 */

/** Quanto uma sessão vale, segundo a documentação do provedor. */
const LONGEST_SESSION_MS = 30 * 60 * 1000;

/**
 * Quanto falta para uma sessão recém-aberta vencer.
 *
 * O prazo vem pelo relógio do provedor. Uma sessão que acabou de ser aberta não pode já ter vencido,
 * nem durar mais do que ele documenta: se parece, são os relógios que discordam, e vale o que está
 * documentado. Acreditar na conta encerraria toda confirmação no instante em que ela começa.
 *
 * @param {string} expiresAt
 * @param {{ now: () => Date }} clock a hora do servidor
 * @returns {number} em milissegundos
 */
function timeLeft(expiresAt, clock) {
  const left = Date.parse(expiresAt) - clock.now().getTime();
  return left > 0 ? Math.min(left, LONGEST_SESSION_MS) : LONGEST_SESSION_MS;
}

/** O que dizer quando não há identificador. Em nenhum destes casos algo foi cobrado. */
const REFUSALS = {
  UNAVAILABLE: {
    title: 'A confirmação do banco está indisponível agora',
    message: 'Nada foi cobrado. Tente novamente mais tarde, ou escolha outro meio de pagamento.',
  },
  NOT_SUPPORTED: {
    title: 'Este cartão não faz débito pela internet',
    message:
      'O banco dele não oferece a confirmação que o débito exige. Nada foi cobrado. Use outro cartão, ou escolha outro meio de pagamento.',
  },
  ANOTHER_METHOD: {
    title: 'O débito com este cartão não foi aceito',
    message: 'Nada foi cobrado. Escolha outro meio de pagamento.',
  },
  FAILED: {
    title: 'Não foi possível confirmar a compra com o banco',
    message:
      'Nada foi cobrado. Confira os dados e tente de novo, ou escolha outro meio de pagamento.',
  },
  EXPIRED: {
    title: 'O tempo para confirmar com o banco acabou',
    message: 'Nada foi cobrado. Tente de novo, ou escolha outro meio de pagamento.',
  },
};

/**
 * Cria o quadro da confirmação, escondido até ser usado.
 *
 * @param {object} options
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} options.scope por
 *   onde a sessão é pedida
 * @param {{ now: () => Date }} options.clock a hora do servidor, para o prazo da sessão
 * @param {() => Promise<import('./card-library.js').CardLibrary>} options.loadLibrary
 * @param {() => void} [options.reload] recarrega a página
 * @returns {{
 *   element: HTMLElement,
 *   run: (purchase: import('./card-library.js').AuthenticatedPurchase) =>
 *     Promise<AuthenticationResult>,
 *   showCharging: () => void,
 *   close: () => void,
 * }} `run` conduz a confirmação de uma compra, `showCharging` diz que ela passou e a cobrança está
 *   a caminho, e `close` esconde o quadro
 */
export function createCardAuthentication({
  scope,
  clock,
  loadLibrary,
  reload = () => window.location.reload(),
}) {
  const element = el('section', {
    className: 'nx-stack',
    attrs: { hidden: true, 'aria-labelledby': 'authentication-title' },
  });

  /**
   * Desenha uma etapa e leva o foco ao título dela, que é como quem usa leitor de tela fica
   * sabendo que a etapa mudou.
   *
   * @param {object} step
   * @param {string} step.title
   * @param {string} step.text
   * @param {boolean} [step.waiting] se é a página que trabalha, e não a pessoa
   * @param {Array<{ label: string, run: () => void, main?: boolean }>} [step.actions]
   */
  function show({ title, text, waiting = false, actions = [] }) {
    const heading = el('h3', {
      className: 'nx-tracking__title',
      text: title,
      attrs: { id: 'authentication-title', tabindex: '-1' },
    });
    render(
      element,
      el('div', { className: 'nx-tracking__lead' }, [
        el('span', { className: 'nx-tracking__icon nx-tracking__icon--primary' }, [
          icon(waiting ? Hourglass : ShieldCheck),
        ]),
        el('div', {}, [heading, el('p', { className: 'nx-tracking__text', text })]),
      ]),
      actions.length > 0 &&
        el(
          'div',
          { className: 'nx-form-actions' },
          actions.map(({ label, run, main = false }) => {
            const button = el('button', {
              className: `btn ${main ? 'btn-primary' : 'btn-secondary'}`,
              text: label,
              attrs: { type: 'button' },
            });
            button.addEventListener('click', run);
            return button;
          }),
        ),
    );
    element.hidden = false;
    heading.focus();
  }

  /**
   * Abre a sessão no backend.
   *
   * @param {AbortSignal} signal interrompe o pedido de quem desistiu
   * @returns {Promise<import('../../shared/api/payments-api.js').CardAuthentication | null>} null
   *   quando ela não pôde ser aberta agora
   * @throws {ApiError} uma recusa, que a página inteira trata
   */
  async function openSession(signal) {
    try {
      return await openCardAuthentication(scope, { signal });
    } catch (error) {
      // Abrir uma sessão não grava nem cobra nada. Sem uma resposta que se entenda, portanto, não há
      // dúvida a esclarecer: é como se ela não tivesse sido pedida. Só uma recusa (4xx) diz mais.
      const refused = error instanceof ApiError && error.status >= 400 && error.status < 500;
      if (!refused && (error instanceof ApiError || error instanceof TypeError)) {
        return null;
      }
      throw error;
    }
  }

  return {
    element,
    async run(purchase) {
      const abandonment = new AbortController();
      const { signal } = abandonment;
      /** @type {ReturnType<typeof setTimeout> | undefined} */
      let limit;
      /** @type {(result: AuthenticationResult) => void} */
      let interrupt = () => {};
      const interrupted = new Promise((resolve) => {
        interrupt = (result) => {
          resolve(result);
          abandonment.abort();
        };
      });
      const giveUp = { label: 'Desistir', run: () => interrupt({ abandoned: true }) };

      async function conduct() {
        const [library, session] = await Promise.all([loadLibrary(), openSession(signal)]);
        if (session === null) {
          return { refused: REFUSALS.UNAVAILABLE };
        }
        if (signal.aborted) {
          return { abandoned: true };
        }
        limit = setTimeout(
          () => interrupt({ refused: REFUSALS.EXPIRED }),
          timeLeft(session.expiresAt, clock),
        );
        const outcome = await library.authenticate({
          ...purchase,
          session: session.session,
          onChallenge({ issuer, open }) {
            if (signal.aborted) {
              return;
            }
            show({
              title: 'Seu banco quer confirmar que é você',
              text: `${issuer ?? 'O banco do cartão'} vai pedir uma senha, um código ou um aviso no aplicativo. Nada é cobrado antes disso.`,
              actions: [
                {
                  label: 'Continuar no banco',
                  main: true,
                  run() {
                    show({
                      title: 'Conclua a confirmação do banco',
                      text: 'Quando terminar, o pagamento segue sozinho. Desistir agora recarrega esta página, e nada é cobrado.',
                      waiting: true,
                      actions: [{ label: 'Desistir', run: reload }],
                    });
                    open();
                  },
                },
                giveUp,
              ],
            });
          },
        });
        return 'id' in outcome ? outcome : { refused: REFUSALS[outcome.reason] };
      }

      show({
        title: 'Falando com o seu banco',
        text: 'Pode levar alguns segundos. Nada é cobrado nesta etapa.',
        waiting: true,
        actions: [giveUp],
      });
      try {
        return await Promise.race([conduct(), interrupted]);
      } finally {
        clearTimeout(limit);
      }
    },
    showCharging() {
      show({
        title: 'Enviando o pagamento',
        text: 'O banco respondeu. Aguarde o resultado sem fechar esta página.',
        waiting: true,
      });
    },
    close() {
      element.hidden = true;
      render(element);
    },
  };
}
