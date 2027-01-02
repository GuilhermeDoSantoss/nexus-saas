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
 * - Documento e cartão ficam nos campos. Não entram em endereço, armazenamento, mensagem nem
 *   registro. O que o backend recusa também não é repetido na tela.
 * - Do que foi preenchido, só o meio de pagamento fica no endereço: quem vai ao painel e volta, ou
 *   recarrega, o encontra escolhido. Ele não diz nada sobre quem paga.
 * - O preço mostrado é o da oferta (plans.js). O cobrado é o que o backend calcula e devolve, e é
 *   ele que a tela de acompanhamento mostra.
 */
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
import { el } from '../../shared/utils/dom.js';
import { formatReais } from '../../shared/utils/money.js';
import { PAYMENT_METHODS } from '../../shared/utils/payments.js';
import { PLANS } from '../../shared/utils/plans.js';
import { createCardFields } from './card-fields.js';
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
 * @typedef {{ payment: PaymentFacts } | { stale: string } | { left: true }} PurchaseResult
 *   `payment` é a cobrança a acompanhar; `stale`, o código da recusa que manda ler a página de
 *   novo; `left`, que a página não pode mais ser mostrada
 */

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
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('h2', { className: 'card-title mb-0', text: 'Resumo', attrs: { id: 'summary-title' } }),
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
  loadLibrary,
}) {
  const cardFields = createCardFields({ clock, ...(loadLibrary && { loadLibrary }) });
  const [firstMethod] = options.methods;
  const method = choiceField({
    idPrefix: 'checkout',
    name: 'method',
    legend: 'Meio de pagamento',
    choices: options.methods.map((option) => ({
      value: option.method,
      label: PAYMENT_METHODS[option.method].label,
      description: METHOD_TEXTS[option.method].description,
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
  const submit = el('button', { className: 'btn btn-primary', attrs: { type: 'submit' } }, [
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
      cardFields.open();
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
   *   card?: { encrypted: string, holderName: string } }} purchase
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

  /** O cartão cifrado na conferência que acabou de passar, para o envio que vem logo depois. */
  let sealedCard = /** @type {{ encrypted: string, holderName: string } | undefined} */ (undefined);

  const { showError } = bindForm(form, {
    fieldsByCode: FIELDS_BY_CODE,
    fieldMessages: { payerDocument: DOCUMENT_PROBLEM },
    messages: MESSAGES,
    standingDoubt: describeDoubt,
    // O cartão é cifrado aqui, e não no envio: a biblioteca também recusa campos, e a recusa dela
    // tem de aparecer no campo como as outras. Daqui em diante o cartão em claro não é mais lido.
    validate(values) {
      const { cardPublicKey } = chosen();
      const sealed = cardPublicKey === null ? null : cardFields.seal(values, cardPublicKey);
      const cardProblems = sealed !== null && 'problems' in sealed ? sealed.problems : {};
      sealedCard = sealed !== null && 'card' in sealed ? sealed.card : undefined;
      return {
        ...cardProblems,
        ...(readPayerDocument(values.get('payerDocument')) === null && {
          payerDocument: DOCUMENT_PROBLEM,
        }),
      };
    },
    async submit(values) {
      const card = sealedCard;
      sealedCard = undefined;
      try {
        return {
          payment: await purchaseOnce({
            method: chosen().method,
            payerDocument: /** @type {string} */ (readPayerDocument(values.get('payerDocument'))),
            ...(card && { card }),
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
        cardFields.clearSecurityCode();
      }
    },
    onSuccess(result) {
      const outcome = /** @type {PurchaseResult} */ (result);
      if ('payment' in outcome) {
        // A intenção termina com este formulário: uma nova contratação começa em outro.
        onPayment(outcome.payment);
      } else if ('stale' in outcome) {
        onStale(outcome.stale);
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
        form,
      ]),
    ]),
  ]);
}
