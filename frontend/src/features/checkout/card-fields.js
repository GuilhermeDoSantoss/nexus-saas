/**
 * Os campos do cartão, e a passagem deles para um cartão cifrado.
 *
 * Aparecem só depois que a biblioteca do provedor carregou (card-library.js): campos que não podem
 * ser cifrados não têm por que ser preenchidos. Enquanto ela carrega, a área diz isso; se não
 * carregar, oferece outra tentativa. O resto do formulário continua em uso, com os outros meios.
 *
 * No débito vêm também os dados de quem paga (cardholder-fields.js), que o banco exige.
 *
 * O que foi digitado fica nos campos e em nenhum outro lugar. Trocar de meio os retira do
 * documento, e o que havia neles vai junto. O código de segurança sai também depois de cada envio:
 * ele serve a uma tentativa só, e quem volta a uma tela esquecida não o encontra preenchido.
 */
import { CircleAlert } from 'lucide';
import { retryButton } from '../../shared/components/error-state.js';
import { textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { el, render } from '../../shared/utils/dom.js';
import {
  cardProblems,
  formatCardNumber,
  formatExpiry,
  LONGEST_HOLDER,
  readCard,
} from './card-data.js';
import { loadCardLibrary } from './card-library.js';
import { createCardholderFields } from './cardholder-fields.js';
import { formatWhileTyping } from './formatted-input.js';

/** @typedef {import('./card-data.js').CardFields} CardFields */

/** O maior número de cartão (19 algarismos) com os espaços entre os grupos. */
const LONGEST_NUMBER = 23;

/** O que dizer quando a biblioteca recusou um campo que a conferência da página aceitou. */
const REFUSED_BY_LIBRARY = 'Confira este campo: ele não foi aceito.';

/**
 * Cifra o que está nos campos, ou diz o que o impede.
 *
 * @typedef {{ card: { encrypted: string, holderName: string } }
 *   | { problems: Record<string, string> }} SealedCard `problems` leva do nome do campo à mensagem,
 *   na ordem da tela; o que não é de campo nenhum vem com o nome `card`, e aparece acima deles
 */

/** Os quatro campos, vazios, na ordem em que aparecem e em que um erro é procurado. */
function createInputs() {
  const number = textField({
    idPrefix: 'checkout',
    name: 'cardNumber',
    label: 'Número do cartão',
    attrs: {
      autocomplete: 'cc-number',
      inputmode: 'numeric',
      maxlength: LONGEST_NUMBER,
      spellcheck: 'false',
    },
  });
  const expiry = textField({
    idPrefix: 'checkout',
    name: 'cardExpiry',
    label: 'Validade',
    help: 'Mês e ano, como 12/30.',
    attrs: { autocomplete: 'cc-exp', inputmode: 'numeric', maxlength: 9 },
  });
  const securityCode = textField({
    idPrefix: 'checkout',
    name: 'cardSecurityCode',
    label: 'Código de segurança',
    help: 'Os 3 ou 4 números do verso ou da frente.',
    attrs: { autocomplete: 'cc-csc', inputmode: 'numeric', maxlength: 4 },
  });
  const holder = textField({
    idPrefix: 'checkout',
    name: 'cardHolder',
    label: 'Nome impresso no cartão',
    attrs: { autocomplete: 'cc-name', maxlength: LONGEST_HOLDER, spellcheck: 'false' },
  });
  formatWhileTyping(number.input, formatCardNumber);
  formatWhileTyping(expiry.input, formatExpiry);
  return { number, expiry, securityCode, holder };
}

/**
 * Cria a área do cartão, vazia até {@link open} ser chamado.
 *
 * @param {object} options
 * @param {{ now: () => Date }} options.clock a hora do servidor, para a validade
 * @param {() => Promise<import('./card-library.js').CardLibrary>} [options.loadLibrary] carrega a
 *   biblioteca do provedor
 * @returns {{
 *   element: HTMLElement,
 *   open: (method: string, options?: { withCardholder?: boolean }) => void,
 *   close: () => void,
 *   seal: (values: FormData, publicKey: string) => SealedCard,
 *   clearSecurityCode: () => void,
 * }} `open` mostra a área para um meio de pagamento, com os dados de quem paga quando o banco os
 *   exige; `close` a esvazia, `seal` confere e cifra o que está nos campos, e `clearSecurityCode`
 *   apaga o código de segurança depois de um envio
 */
export function createCardFields({ clock, loadLibrary = loadCardLibrary }) {
  // Escondida enquanto vazia: um espaço reservado para nada separaria os campos em volta.
  const element = el('div', { attrs: { hidden: true } });
  /** @type {import('./card-library.js').CardLibrary | null} */
  let library = null;
  /** @type {HTMLInputElement | null} */
  let securityCode = null;
  /** O meio para que a área está aberta; null enquanto fechada. @type {string | null} */
  let openedFor = null;
  let asksCardholder = false;

  function showFields() {
    const fields = createInputs();
    securityCode = fields.securityCode.input;
    render(
      element,
      el('fieldset', { className: 'nx-card-fields' }, [
        el('legend', { className: 'form-label', text: 'Dados do cartão' }),
        fields.number.group,
        el('div', { className: 'nx-card-fields__pair' }, [
          fields.expiry.group,
          fields.securityCode.group,
        ]),
        fields.holder.group,
        el('p', {
          className: 'form-text mb-0',
          text: 'O cartão é cifrado neste navegador, com a biblioteca oficial do PagBank. O Nexus não recebe nem guarda o número.',
        }),
      ]),
      asksCardholder && createCardholderFields(),
    );
  }

  function showLoading() {
    render(
      element,
      el('p', {
        className: 'text-secondary mb-0',
        text: 'Carregando a proteção dos dados do cartão…',
        attrs: { role: 'status' },
      }),
    );
  }

  function showUnavailable() {
    render(
      element,
      el('div', { className: 'alert alert-warning nx-alert', attrs: { role: 'alert' } }, [
        icon(CircleAlert, { className: 'nx-alert__icon' }),
        el('div', { className: 'nx-alert__content' }, [
          el('p', { className: 'alert-heading', text: 'Não foi possível preparar o cartão' }),
          el('p', {
            text: 'A biblioteca que protege os dados do cartão não carregou. Sem ela o cartão não pode ser usado. Um bloqueador de conteúdo pode ser a causa.',
          }),
          el('div', { className: 'nx-alert__actions' }, [retryButton(() => void prepare())]),
        ]),
      ]),
    );
  }

  /** Carrega a biblioteca e mostra os campos, se a pessoa ainda estiver no cartão. */
  async function prepare() {
    showLoading();
    try {
      library = await loadLibrary();
    } catch {
      if (openedFor !== null) {
        showUnavailable();
      }
      return;
    }
    if (openedFor !== null && securityCode === null) {
      showFields();
    }
  }

  function close() {
    openedFor = null;
    securityCode = null;
    element.hidden = true;
    render(element);
  }

  return {
    element,
    open(method, { withCardholder = false } = {}) {
      if (openedFor === method) {
        return;
      }
      // De um cartão para outro também é trocar de meio: o que foi digitado para um não fica para
      // o outro.
      close();
      openedFor = method;
      asksCardholder = withCardholder;
      element.hidden = false;
      void prepare();
    },
    close,
    seal(values, publicKey) {
      if (library === null || securityCode === null) {
        return {
          problems: {
            card: 'Os campos do cartão ainda não carregaram. Aguarde, ou escolha outro meio de pagamento.',
          },
        };
      }
      const typed = /** @type {CardFields} */ (
        Object.fromEntries(
          ['cardNumber', 'cardExpiry', 'cardSecurityCode', 'cardHolder'].map((name) => [
            name,
            String(values.get(name) ?? ''),
          ]),
        )
      );
      const problems = cardProblems(typed, clock.now());
      if (Object.keys(problems).length > 0) {
        return { problems };
      }
      const card = readCard(typed);
      const sealed = library.encrypt(card, publicKey);
      if ('encrypted' in sealed) {
        return { card: { encrypted: sealed.encrypted, holderName: card.holder } };
      }
      return {
        problems:
          sealed.fields.length > 0
            ? Object.fromEntries(sealed.fields.map((name) => [name, REFUSED_BY_LIBRARY]))
            : {
                card: 'Não foi possível proteger os dados do cartão, e nada foi enviado. Atualize a página e tente de novo.',
              },
      };
    },
    clearSecurityCode() {
      if (securityCode !== null) {
        securityCode.value = '';
      }
    },
  };
}
