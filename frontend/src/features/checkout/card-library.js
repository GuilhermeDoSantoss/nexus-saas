/**
 * A biblioteca do PagBank que cifra o cartão no navegador.
 *
 * O Nexus nunca recebe um cartão em claro: a página o cifra com a chave pública que o backend
 * obteve do provedor, e só o texto cifrado sai daqui. Quem sabe cifrar no formato que o provedor
 * abre é a biblioteca oficial dele, servida do endereço dele. É o único script de outra origem de
 * toda a interface, e a política de segurança (CSP) só o permite nesta página.
 *
 * Regras que importam ao mudar isto:
 *
 * - O script só é pedido quando a pessoa escolhe um meio que exige cartão. Quem paga com Pix não
 *   carrega nada de fora.
 * - Sem a biblioteca não há compra com cartão. Não existe caminho alternativo que envie o cartão
 *   sem cifrar.
 * - A falha em carregar pode ser passageira: o script que falhou sai do documento, e uma nova
 *   tentativa pede outro.
 * - Nenhum erro daqui repete o que foi digitado, nem o que a biblioteca escreveu sobre ele.
 *
 * O endereço e os códigos de erro são os da documentação oficial (docs/adr/ADR-007, seção 9).
 */

/** O endereço publicado pelo PagBank. Mudá-lo exige mudar a política de segurança da página. */
export const CARD_LIBRARY_ADDRESS =
  'https://assets.pagseguro.com.br/checkout-sdk-js/rc/dist/browser/pagseguro.min.js';

/** Quanto se espera pelo script antes de oferecer uma nova tentativa. */
export const LOADING_LIMIT_MS = 15_000;

/**
 * De qual campo cada código de erro da biblioteca fala. O da chave pública fica de fora: ele não é
 * de um campo, e quem digitou o cartão não tem o que corrigir.
 *
 * @type {Record<string, keyof import('./card-data.js').CardFields>}
 */
const FIELD_OF_ERROR = {
  INVALID_NUMBER: 'cardNumber',
  INVALID_EXPIRATION_MONTH: 'cardExpiry',
  INVALID_EXPIRATION_YEAR: 'cardExpiry',
  INVALID_SECURITY_CODE: 'cardSecurityCode',
  INVALID_HOLDER: 'cardHolder',
};

/**
 * O que a cifra devolve: o cartão cifrado, ou o que a impediu.
 *
 * @typedef {{ encrypted: string }
 *   | { fields: Array<keyof import('./card-data.js').CardFields> }} Encryption `fields` são os
 *   campos que a biblioteca recusou; vazio quando o motivo não está em nenhum deles
 */

/**
 * @typedef {object} CardLibrary
 * @property {(card: import('./card-data.js').Card, publicKey: string) => Encryption} encrypt
 */

/** A biblioteca já carregada, ou a carga em andamento: escolher o cartão duas vezes pede uma só. */
let loading = /** @type {Promise<CardLibrary> | null} */ (null);

/** O objeto que o script cria, ou null enquanto ele não existe. */
function providerLibrary() {
  const library = /** @type {any} */ (window).PagSeguro;
  return typeof library?.encryptCard === 'function' ? library : null;
}

/** A biblioteca do provedor com a resposta traduzida para os campos da tela. */
function adapt(library) {
  return {
    encrypt({ number, expMonth, expYear, securityCode, holder }, publicKey) {
      let answer;
      try {
        answer = library.encryptCard({
          publicKey,
          holder,
          number,
          expMonth,
          expYear,
          securityCode,
        });
      } catch {
        // O que a biblioteca lança pode citar o cartão: nada do erro dela segue adiante.
        return { fields: [] };
      }
      if (answer?.hasErrors === false && typeof answer.encryptedCard === 'string') {
        return { encrypted: answer.encryptedCard };
      }
      const errors = Array.isArray(answer?.errors) ? answer.errors : [];
      const fields = errors.map(({ code }) => FIELD_OF_ERROR[code]).filter(Boolean);
      return { fields: [...new Set(fields)] };
    },
  };
}

/** Pede o script e espera o objeto que ele cria. */
function load() {
  return new Promise((resolve, reject) => {
    const script = document.createElement('script');
    script.src = CARD_LIBRARY_ADDRESS;
    script.async = true;

    const fail = (reason) => {
      clearTimeout(limit);
      script.remove();
      reject(new Error(reason));
    };
    const limit = setTimeout(
      () => fail('The card library took too long to load'),
      LOADING_LIMIT_MS,
    );
    script.addEventListener('error', () => fail('The card library could not be loaded'));
    script.addEventListener('load', () => {
      const library = providerLibrary();
      if (library === null) {
        // O endereço respondeu com outra coisa: sem a função de cifrar, nada do que veio serve.
        fail('The card library did not provide its encryption function');
        return;
      }
      clearTimeout(limit);
      resolve(adapt(library));
    });
    document.head.append(script);
  });
}

/**
 * Carrega a biblioteca, uma vez por página.
 *
 * @returns {Promise<CardLibrary>}
 * @throws {Error} quando o script não pôde ser carregado; chamar de novo tenta outra vez
 */
export function loadCardLibrary() {
  loading ??= load().catch((error) => {
    loading = null;
    throw error;
  });
  return loading;
}
