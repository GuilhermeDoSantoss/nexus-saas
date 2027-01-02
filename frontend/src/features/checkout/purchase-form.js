/**
 * A contratação do PRO: o que se compra, por qual meio, quem paga, e o envio.
 *
 * Regras que importam ao mudar isto:
 *
 * - Só aparece o meio que o backend diz que se pode usar agora. Um meio que existe no produto e não
 *   neste ambiente não é mostrado nem desabilitado: seria oferecer o que não existe.
 * - Um envio por intenção. O formulário ignora um segundo clique (form.js), e a chave de
 *   idempotência é a mesma enquanto o plano e o meio forem os mesmos.
 * - Uma resposta que se perdeu não é enviada de novo sozinha. O histórico diz se a cobrança existe:
 *   existindo, a tela passa a acompanhá-la; não existindo, a dúvida fica escrita, e quem decide
 *   enviar de novo é a pessoa.
 * - O cartão de débito só é cobrado depois da confirmação do banco (card-authentication.js). Uma
 *   confirmação que não termina não compra nada.
 * - Documento e cartão ficam nos campos. Não entram em endereço, armazenamento, mensagem nem
 *   registro. O que o backend recusa também não é repetido na tela.
 * - Do que foi preenchido, só o meio de pagamento fica no endereço: quem vai ao painel e volta, ou
 *   recarrega, o encontra escolhido. Ele não diz nada sobre quem paga.
 * - O preço mostrado é o da oferta (plans.js). O cobrado é o que o backend calcula e devolve, e é
 *   ele que a tela de acompanhamento mostra.
 */
import { Sparkles } from 'lucide';
import { OUTCOME_UNKNOWN_TITLE } from '../../shared/api/error-messages.js';
import { createIdempotentIntent } from '../../shared/api/idempotency.js';
import {
  createPayment,
  isPayment,
  isPaymentPage,
  listPayments,
} from '../../shared/api/payments-api.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { isOutcomeUnknown, readRealState } from '../../shared/api/unknown-outcome.js';
import { runWhileBusy } from '../../shared/components/busy-button.js';
import { detailItem } from '../../shared/components/detail-list.js';
import { choiceField, textField } from '../../shared/components/fields.js';
import { bindForm } from '../../shared/components/form.js';
import { icon } from '../../shared/components/icon.js';
import { PAYMENT_METHOD_ICONS } from '../../shared/components/payment-method-icon.js';
import { showToast } from '../../shared/components/toast.js';
import { el } from '../../shared/utils/dom.js';
import { formatReais } from '../../shared/utils/money.js';
import { PAYMENT_METHODS } from '../../shared/utils/payments.js';
import { PLANS } from '../../shared/utils/plans.js';
import { createCardAuthentication } from './card-authentication.js';
import { createCardFields } from './card-fields.js';
import { loadCardLibrary } from './card-library.js';
import { CARDHOLDER_FIELDS, cardholderProblems, readCardholder } from './cardholder-data.js';
import { readPayerDocument } from './payer-document.js';

/** @typedef {import('../../shared/api/payments-api.js').PaymentFacts} PaymentFacts */
/** @typedef {import('../../shared/utils/payments.js').PaymentMethodCode} PaymentMethodCode */

const PRICE = formatReais(PLANS.PRO.priceInCents);

/**
 * O que cada meio faz e o que o botão promete ao enviar.
 *
 * @type {Record<PaymentMethodCode, { description: string, submit: string }>}
 */
const METHOD_TEXTS = {
  PIX: {
    description: 'Você recebe um QR Code e um código para copiar, válidos por 30 minutos.',
    submit: `Gerar Pix de ${PRICE}`,
  },
  CREDIT_CARD: {
    description: 'À vista. O resultado aparece aqui assim que o provedor responder.',
    submit: `Pagar ${PRICE} com cartão de crédito`,
  },
  DEBIT_CARD: {
    description: 'À vista, direto da conta.',
    submit: `Pagar ${PRICE} com cartão de débito`,
  },
};

const DOCUMENT_PROBLEM = 'Informe um CPF ou um CNPJ válido, com ou sem pontuação.';

/**
 * O único documento que a tela sugere, e só com o provedor simulado: o exemplo que a Receita
 * Federal publica para o CNPJ com letras. Não é de ninguém.
 */
const SAMPLE_DOCUMENT = '12.ABC.345/01DE-35';

/** As recusas que falam de um campo, por código. */
const FIELDS_BY_CODE = {
  'payment.invalid_payer_document': { field: 'payerDocument', message: DOCUMENT_PROBLEM },
};

/** As recusas sobre o formulário inteiro, por código. Nenhuma delas cobrou nada. */
const MESSAGES = {
  'payment.invalid_card': {
    title: 'Não foi possível usar este cartão',
    message:
      'Nada foi cobrado. Confira os dados do cartão e informe de novo o código de segurança.',
  },
  // Só acontece se a biblioteca do provedor devolver um identificador com outra forma.
  'payment.card_authentication_required': {
    title: 'A confirmação do banco não foi aceita',
    message: 'Nada foi cobrado. Tente de novo, ou escolha outro meio de pagamento.',
  },
  'payment.purchases_unavailable': {
    title: 'A contratação está indisponível agora',
    message: 'Nada foi cobrado. Tente novamente mais tarde.',
  },
  // Não acontece enquanto a chave acompanha o plano e o meio; dito com clareza se um defeito a
  // enviar.
  'payment.idempotency_key_reused': {
    title: 'Não foi possível contratar',
    message: 'Nada foi cobrado. Atualize a página e tente de novo.',
  },
};

/**
 * As recusas que dizem que a tela ficou para trás: outra aba, outra pessoa ou o próprio provedor
 * mudou o que se pode contratar. Não há o que corrigir no formulário, e a página é lida de novo.
 */
const STALE_CODES = new Set([
  'payment.in_progress',
  'payment.plan_already_in_force',
  'payment.method_unavailable',
  'payment.card_required',
]);

/**
 * O que a contratação entrega.
 *
 * @typedef {{ payment: PaymentFacts } | { stale: string } | { left: true }
 *   | Exclude<import('./card-authentication.js').AuthenticationResult, { id: string }>}
 *   PurchaseResult `payment` é a cobrança a acompanhar; `stale`, o código da recusa que manda ler a
 *   página de novo; `left`, que a página não pode mais ser mostrada; `refused` e `abandoned`, que a
 *   confirmação do banco não terminou, e nada foi enviado
 */

/**
 * Uma opção de compra, como o backend a informa.
 *
 * @typedef {import('../../shared/api/payments-api.js').PaymentOptions['methods'][number]}
 *   PurchaseOption
 */

/**
 * Se o meio exige a confirmação do banco. É uma regra do produto para o débito, e só faz sentido
 * com um cartão de verdade: o provedor simulado vende o débito sem pedir nenhum.
 *
 * @param {PurchaseOption} option
 */
const needsAuthentication = ({ method, cardPublicKey }) =>
  method === 'DEBIT_CARD' && cardPublicKey !== null;

/**
 * O que dizer de um meio antes de a pessoa o escolher.
 *
 * @param {PurchaseOption} option
 */
const describeMethod = (option) =>
  needsAuthentication(option)
    ? `${METHOD_TEXTS.DEBIT_CARD.description} O banco pode pedir uma confirmação.`
    : METHOD_TEXTS[option.method].description;

/** O nome, no endereço, do meio de pagamento escolhido. */
const METHOD_IN_ADDRESS = 'method';

/**
 * O meio com que a contratação abre: o que está no endereço, se ainda é oferecido, ou o primeiro.
 *
 * @param {import('../../shared/api/payments-api.js').PaymentOptions['methods']} methods
 * @returns {PaymentMethodCode}
 */
function methodToOpenWith(methods) {
  const kept = new URLSearchParams(window.location.search).get(METHOD_IN_ADDRESS);
  return (methods.find(({ method }) => method === kept) ?? methods[0]).method;
}

/**
 * Guarda a escolha no endereço, no lugar: voltar sai da página, e não desfaz uma escolha.
 *
 * @param {PaymentMethodCode} method
 */
function keepMethod(method) {
  const query = new URLSearchParams(window.location.search);
  query.set(METHOD_IN_ADDRESS, method);
  window.history.replaceState(window.history.state, '', `${window.location.pathname}?${query}`);
}

/**
 * O resumo do que é comprado.
 *
 * @param {{ name: string }} organization
 * @returns {HTMLElement}
 */
function purchaseSummary(organization) {
  return el(
    'section',
    { className: 'card nx-split__aside', attrs: { 'aria-labelledby': 'summary-title' } },
    [
      el('div', { className: 'nx-checkout-plan nx-pro-surface' }, [
        el('h2', { className: 'card-title mb-0', text: 'Resumo', attrs: { id: 'summary-title' } }),
        icon(Sparkles, { className: 'nx-icon--lg' }),
      ]),
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('dl', { className: 'nx-detail-list' }, [
          detailItem('Organização', organization.name),
          detailItem('Plano', `PRO, com até ${PLANS.PRO.activeProjectLimit} projetos ativos`),
          detailItem(
            'Período',
            `${PLANS.PRO.periodInDays} dias a partir da confirmação do pagamento`,
          ),
          detailItem('Cobrança', 'Única, sem renovação automática'),
        ]),
        el('p', { className: 'nx-checkout-total' }, [
          el('span', { text: 'Total' }),
          el('strong', { text: PRICE }),
        ]),
        el('p', {
          className: 'form-text mb-0',
          text: 'No fim do período, a organização volta ao FREE com projetos, dados e histórico preservados.',
        }),
      ]),
    ],
  );
}

/**
 * Cria a contratação.
 *
 * @param {object} options
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} options.organization a
 *   organização na tela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} options.scope por
 *   onde vão as requisições
 * @param {import('../../shared/api/payments-api.js').PaymentOptions} options.options por quais
 *   meios se pode comprar; pelo menos um
 * @param {string | null} options.latestPaymentId o pagamento mais recente que a página já conhecia:
 *   qualquer outro que apareça no topo do histórico é de um envio que ficou sem resposta
 * @param {{ now: () => Date }} options.clock a hora do servidor
 * @param {(error: unknown) => boolean} options.leavesPage se um erro tira a página da tela
 *   (organization-page-host.js)
 * @param {(payment: PaymentFacts) => void} options.onPayment há uma cobrança a acompanhar
 * @param {(code: string) => void} options.onStale a página precisa ser lida de novo
 * @param {() => Promise<import('./card-library.js').CardLibrary>} [options.loadLibrary] carrega a
 *   biblioteca do cartão
 * @param {() => void} [options.reload] recarrega a página, para quem desiste com a janela do banco
 *   aberta
 * @returns {HTMLElement}
 */
export function createPurchaseForm({
  organization,
  scope,
  options,
  latestPaymentId,
  clock,
  leavesPage,
  onPayment,
  onStale,
  loadLibrary = loadCardLibrary,
  reload,
}) {
  const cardFields = createCardFields({ clock, loadLibrary });
  const authentication = createCardAuthentication({
    scope,
    clock,
    loadLibrary,
    ...(reload && { reload }),
  });
  const [firstMethod] = options.methods;
  const method = choiceField({
    idPrefix: 'checkout',
    name: 'method',
    legend: 'Meio de pagamento',
    choices: options.methods.map((option) => ({
      value: option.method,
      label: PAYMENT_METHODS[option.method].label,
      description: describeMethod(option),
      iconNode: PAYMENT_METHOD_ICONS[option.method],
    })),
    selected: methodToOpenWith(options.methods),
  });
  const payerDocument = textField({
    idPrefix: 'checkout',
    name: 'payerDocument',
    label: 'CPF ou CNPJ de quem paga',
    help:
      options.environment === 'SIMULATED'
        ? `O provedor de pagamento exige este dado, e o Nexus não o guarda. Nesta demonstração, use ${SAMPLE_DOCUMENT}.`
        : 'O provedor de pagamento exige este dado, e o Nexus não o guarda.',
    attrs: {
      autocomplete: 'off',
      autocapitalize: 'characters',
      spellcheck: 'false',
      maxlength: 32,
    },
  });
  const submitText = el('span');
  const submit = el('button', { className: 'btn btn-primary btn-lg', attrs: { type: 'submit' } }, [
    submitText,
  ]);
  const form = /** @type {HTMLFormElement} */ (
    el(
      'form',
      {
        className: 'nx-stack',
        attrs: { novalidate: true, 'aria-labelledby': 'purchase-title' },
      },
      [
        method.group,
        cardFields.element,
        payerDocument.group,
        el('div', { className: 'nx-form-actions' }, [submit]),
        el('p', {
          className: 'form-text mb-0',
          text: 'Sair desta página depois de contratar não cancela a cobrança: volte aqui para continuar de onde parou.',
        }),
      ],
    )
  );

  /** O meio escolhido, com a chave que cifra o cartão quando ele pede um. */
  function chosen() {
    const value = method.inputs.find((input) => input.checked)?.value;
    return options.methods.find((option) => option.method === value) ?? firstMethod;
  }

  /** Mostra ou retira o cartão, e diz no botão o que o envio faz. */
  function showChosen() {
    const option = chosen();
    submitText.textContent = METHOD_TEXTS[option.method].submit;
    if (option.cardPublicKey === null) {
      cardFields.close();
    } else {
      cardFields.open(option.method, { withCardholder: needsAuthentication(option) });
    }
  }
  method.group.addEventListener('change', () => {
    keepMethod(chosen().method);
    showChosen();
  });
  showChosen();

  const intent = createIdempotentIntent();

  /**
   * O envio que ficou sem resposta. `read` diz se o histórico pôde ser lido depois dele: só então a
   * tela afirma que nenhuma cobrança nova apareceu.
   *
   * @type {{ error: unknown, read: boolean } | null}
   */
  let inDoubt = null;

  /**
   * Procura no histórico a cobrança de um envio sem resposta: a mais recente, se ela não existia
   * quando a página foi lida. Uma cobrança em aberto é sempre a mais recente, porque o backend não
   * cria outra enquanto ela não termina.
   *
   * @returns {Promise<PaymentFacts | null>}
   */
  async function findPurchase() {
    const page = await readRealState((signal) => listPayments(scope, { signal }));
    if (!isPaymentPage(page)) {
      throw new TypeError('Unexpected payment history');
    }
    const [latest] = page.items;
    return latest && latest.id !== latestPaymentId ? latest : null;
  }

  /** Procura de novo, a pedido da pessoa, e mostra o que encontrou. */
  function checkAgain(button) {
    void runWhileBusy(button, async () => {
      try {
        const found = await findPurchase();
        if (found !== null) {
          onPayment(found);
          return;
        }
        inDoubt = { .../** @type {NonNullable<typeof inDoubt>} */ (inDoubt), read: true };
      } catch (error) {
        if (leavesPage(error) || isAnnouncedSessionLoss(error)) {
          return;
        }
      }
      showError(/** @type {NonNullable<ReturnType<typeof describeDoubt>>} */ (describeDoubt()));
    });
  }

  /** O que dizer do envio sem resposta; null quando não há nenhum. */
  function describeDoubt() {
    if (inDoubt === null) {
      return null;
    }
    return {
      title: OUTCOME_UNKNOWN_TITLE,
      message: inDoubt.read
        ? 'Não recebemos a resposta da contratação, e até agora nenhuma cobrança nova aparece nesta organização. Verifique de novo em instantes. Se preferir enviar outra vez, a cobrança que já existir é mostrada, e não se cria uma segunda.'
        : 'Não recebemos a resposta da contratação, e não foi possível conferir se a cobrança foi criada. Verifique de novo antes de pagar.',
      supportCode: inDoubt.error instanceof ApiError ? inDoubt.error.correlationId : null,
      action: { label: 'Verificar de novo', run: checkAgain },
    };
  }

  /**
   * Envia a contratação uma vez. Sem uma resposta que se possa ler, quem responde é o histórico.
   *
   * @param {{ method: PaymentMethodCode, payerDocument: string,
   *   card?: import('../../shared/api/payments-api.js').SealedCard }} purchase
   * @returns {Promise<PaymentFacts>}
   */
  async function purchaseOnce(purchase) {
    /** @type {unknown} */
    let failure = new TypeError('Unexpected payment');
    try {
      const answer = await createPayment(scope, purchase, {
        idempotencyKey: intent.keyFor({ plan: 'PRO', method: purchase.method }),
      });
      if (isPayment(answer)) {
        return answer;
      }
    } catch (error) {
      if (!isOutcomeUnknown(error)) {
        throw error;
      }
      failure = error;
    }
    inDoubt = { error: failure, read: false };
    try {
      const found = await findPurchase();
      if (found !== null) {
        return found;
      }
      inDoubt.read = true;
    } catch {
      // A leitura também falhou: a dúvida fica como está, e a tela oferece verificar de novo.
    }
    throw failure;
  }

  /**
   * O que a conferência que acabou de passar deixou pronto para o envio que vem logo depois: o
   * cartão cifrado e, no débito, o que o banco precisa para confirmá-lo.
   *
   * O cartão vai cifrado duas vezes, uma para o banco e outra para a cobrança. A documentação não
   * diz se um mesmo texto cifrado serve aos dois, e com dois textos isso não importa.
   *
   * @type {{ card?: import('../../shared/api/payments-api.js').SealedCard,
   *   toConfirm?: Pick<import('./card-library.js').AuthenticatedPurchase,
   *     'encryptedCard' | 'cardholder'> }}
   */
  let sealed = {};

  /**
   * Confere os campos do cartão e o cifra. Daqui em diante o cartão em claro não é mais lido.
   *
   * @param {FormData} values
   * @returns {Record<string, string>} o que precisa ser corrigido
   */
  function sealCard(values) {
    sealed = {};
    const option = chosen();
    const key = option.cardPublicKey;
    if (key === null) {
      return {};
    }
    const forCharge = cardFields.seal(values, key);
    const cardProblems = 'problems' in forCharge ? forCharge.problems : {};
    // Um problema que não é de campo nenhum, como a biblioteca que não carregou, fala sozinho: pode
    // nem haver outros campos na tela para corrigir.
    if (!needsAuthentication(option) || 'card' in cardProblems) {
      if ('card' in forCharge) {
        sealed = { card: forCharge.card };
      }
      return cardProblems;
    }
    const payer = /** @type {import('./cardholder-data.js').CardholderFields} */ (
      Object.fromEntries(
        ['cardHolder', ...CARDHOLDER_FIELDS].map((name) => [name, String(values.get(name) ?? '')]),
      )
    );
    // Os do cartão vêm primeiro na tela, e é ao primeiro que o foco vai. O nome é conferido pelos
    // dois lados; quando ambos reclamam, vale o que o cartão diz.
    const problems = { ...cardProblems, ...cardholderProblems(payer), ...cardProblems };
    if (Object.keys(problems).length > 0 || !('card' in forCharge)) {
      return problems;
    }
    const forBank = cardFields.seal(values, key);
    if (!('card' in forBank)) {
      return forBank.problems;
    }
    sealed = {
      card: forCharge.card,
      toConfirm: { encryptedCard: forBank.card.encrypted, cardholder: readCardholder(payer) },
    };
    return {};
  }

  /**
   * Mostra por que o banco não confirmou. Com um envio anterior em dúvida, quem fala é a dúvida: o
   * "nada foi cobrado" daqui seria lido como resposta sobre ele.
   *
   * @param {import('../../shared/components/form.js').FormMessage} refusal
   */
  function showRefusal(refusal) {
    const doubt = describeDoubt();
    showError(
      doubt === null
        ? refusal
        : { ...doubt, note: `O novo pedido não foi enviado. Motivo: ${refusal.title}.` },
    );
  }

  /** O aviso da última desistência, que pode ainda estar na tela. @type {HTMLElement | null} */
  let abandonmentNotice = null;

  /** Devolve o formulário a quem desistiu, com a dúvida de um envio anterior, se houver uma. */
  function showAbandoned() {
    const doubt = describeDoubt();
    if (doubt !== null) {
      showError({ ...doubt, note: 'O novo pedido não foi enviado.' });
      return;
    }
    submit.focus();
    abandonmentNotice = showToast({
      title: 'Confirmação interrompida',
      message: 'Nada foi cobrado.',
    });
  }

  const { showError } = bindForm(form, {
    fieldsByCode: FIELDS_BY_CODE,
    fieldMessages: { payerDocument: DOCUMENT_PROBLEM },
    messages: MESSAGES,
    standingDoubt: describeDoubt,
    // O cartão é cifrado aqui, e não no envio: a biblioteca também recusa campos, e a recusa dela
    // tem de aparecer no campo como as outras.
    validate(values) {
      return {
        ...sealCard(values),
        ...(readPayerDocument(values.get('payerDocument')) === null && {
          payerDocument: DOCUMENT_PROBLEM,
        }),
      };
    },
    async submit(values) {
      const { card, toConfirm } = sealed;
      const { method: purchaseMethod } = chosen();
      sealed = {};
      // Ele fala do pedido anterior. Ao lado do resultado deste, diria que nada foi cobrado.
      abandonmentNotice?.remove();
      // O código de segurança já está cifrado, e a confirmação do banco pode levar minutos: ele não
      // espera por ela na tela.
      cardFields.clearSecurityCode();
      try {
        let authenticationId;
        if (toConfirm) {
          form.hidden = true;
          const confirmation = await authentication.run({
            ...toConfirm,
            environment: options.environment,
            amountCents: PLANS.PRO.priceInCents,
          });
          if (!('id' in confirmation)) {
            return confirmation;
          }
          authenticationId = confirmation.id;
          authentication.showCharging();
        }
        return {
          payment: await purchaseOnce({
            method: purchaseMethod,
            payerDocument: /** @type {string} */ (readPayerDocument(values.get('payerDocument'))),
            ...(card && { card: { ...card, ...(authenticationId && { authenticationId }) } }),
          }),
        };
      } catch (error) {
        if (leavesPage(error)) {
          return { left: true };
        }
        if (error instanceof ApiError && STALE_CODES.has(error.code)) {
          return { stale: error.code };
        }
        throw error;
      } finally {
        authentication.close();
        form.hidden = false;
      }
    },
    onSuccess(result) {
      const outcome = /** @type {PurchaseResult} */ (result);
      if ('payment' in outcome) {
        // A intenção termina com este formulário: uma nova contratação começa em outro.
        onPayment(outcome.payment);
      } else if ('stale' in outcome) {
        onStale(outcome.stale);
      } else if ('refused' in outcome) {
        showRefusal(outcome.refused);
      } else if ('abandoned' in outcome) {
        showAbandoned();
      }
    },
  });

  return el('div', { className: 'nx-split' }, [
    purchaseSummary(organization),
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'purchase-title' } }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('h2', {
          className: 'card-title mb-0',
          text: 'Pagamento',
          attrs: { id: 'purchase-title' },
        }),
        authentication.element,
        form,
      ]),
    ]),
  ]);
}
