/**
 * A biblioteca do PagBank: cifra o cartão no navegador e conduz a confirmação do banco no débito.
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
 * Uma compra por débito, como o banco a confirma.
 *
 * @typedef {object} AuthenticatedPurchase
 * @property {'SANDBOX'} environment o ambiente do provedor, o mesmo que o backend informou
 * @property {string} encryptedCard o cartão cifrado
 * @property {import('./cardholder-data.js').Cardholder} cardholder quem paga
 * @property {number} amountCents quanto será cobrado, em centavos
 */

/**
 * O que o banco respondeu: o identificador que a compra leva, ou por que não há um. O cartão não
 * tem essa confirmação (`NOT_SUPPORTED`), o provedor pede outro meio (`ANOTHER_METHOD`), ou o
 * caminho não chegou ao fim (`FAILED`).
 *
 * @typedef {{ id: string }
 *   | { reason: 'NOT_SUPPORTED' | 'ANOTHER_METHOD' | 'FAILED' }} AuthenticationOutcome
 */

/**
 * @typedef {object} CardLibrary
 * @property {(card: import('./card-data.js').Card, publicKey: string) => Encryption} encrypt
 * @property {(request: AuthenticatedPurchase & {
 *   session: string,
 *   onChallenge: (challenge: { issuer: string | null, open: () => void }) => void,
 * }) => Promise<AuthenticationOutcome>} authenticate pede a confirmação do banco. `onChallenge` é
 *   chamada quando ele quer falar com a pessoa, e é ela que abre a janela dele, com `open`
 */

/** A biblioteca já carregada, ou a carga em andamento: escolher o cartão duas vezes pede uma só. */
let loading = /** @type {Promise<CardLibrary> | null} */ (null);

/** O objeto que o script cria, ou null enquanto ele não existe. */
function providerLibrary() {
  const library = /** @type {any} */ (window).PagSeguro;
  return typeof library?.encryptCard === 'function' ? library : null;
}

/** O maior nome de banco que cabe em uma frase. O que passar disso não é um. */
const LONGEST_ISSUER = 60;

/** O banco que pede a confirmação, quando a biblioteca sabe dizer qual é. */
const issuerOf = (named) =>
  typeof named === 'string' && named.trim() !== '' && named.length <= LONGEST_ISSUER
    ? named.trim()
    : null;

/**
 * O que cada fim do caminho significa. O `AUTH_FLOW_COMPLETED` não está aqui porque depende de ter
 * vindo o identificador; qualquer outro que apareça é tratado como falha.
 *
 * @type {Map<unknown, 'NOT_SUPPORTED' | 'ANOTHER_METHOD'>}
 */
const REASON_OF_STATUS = new Map([
  ['AUTH_NOT_SUPPORTED', 'NOT_SUPPORTED'],
  ['CHANGE_PAYMENT_METHOD', 'ANOTHER_METHOD'],
]);

/**
 * A compra na forma documentada pelo provedor. Nome, e-mail, celular e endereço vão daqui para ele,
 * e é o único lugar da interface de onde saem.
 */
const authenticationRequest = ({ encryptedCard, cardholder, amountCents }) => ({
  customer: {
    name: cardholder.name,
    email: cardholder.email,
    phones: [{ country: '55', ...cardholder.phone, type: 'MOBILE' }],
  },
  paymentMethod: { type: 'DEBIT_CARD', installments: 1, card: { encrypted: encryptedCard } },
  amount: { value: amountCents, currency: 'BRL' },
  billingAddress: {
    street: cardholder.address.street,
    number: cardholder.address.number,
    city: cardholder.address.city,
    regionCode: cardholder.address.state,
    country: 'BRA',
    postalCode: cardholder.address.postalCode,
  },
  dataOnly: false,
});

/** A biblioteca do provedor com as respostas traduzidas para o que a tela sabe dizer. */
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
    async authenticate({ session, environment, onChallenge, ...purchase }) {
      let answer;
      try {
        library.setUp({ session, env: environment });
        answer = await library.authenticate3DS({
          data: authenticationRequest(purchase),
          beforeChallenge: ({ issuer, open }) => onChallenge({ issuer: issuerOf(issuer), open }),
        });
      } catch {
        // O erro pode repetir o que foi enviado, e o que foi enviado são os dados de quem paga.
        return { reason: 'FAILED' };
      }
      // Chegar ao fim não é ser confirmado: o provedor manda seguir nos dois casos, e é ele que
      // decide, ao receber a cobrança com este identificador.
      if (answer?.status === 'AUTH_FLOW_COMPLETED' && typeof answer.id === 'string') {
        return { id: answer.id };
      }
      return { reason: REASON_OF_STATUS.get(answer?.status) ?? 'FAILED' };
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
