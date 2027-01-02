/**
 * O backend simulado da contratação do PRO: por quais meios se compra, as cobranças da organização
 * e a criação de uma, com a forma e as recusas do contrato (openapi/nexus-api.yaml).
 *
 * As cobranças ficam guardadas entre uma requisição e outra, como no backend de verdade: a que foi
 * criada aparece no histórico e na leitura dela, e um teste muda a situação com a página aberta. É
 * o que permite provar a retomada, a resposta perdida e duas abas sem inventar uma resposta para
 * cada requisição.
 *
 * Tudo aqui é sintético. Os códigos do Pix não são de cobrança nenhuma, e o cartão é o número de
 * teste que as bandeiras publicam.
 */
import { problem } from './backend.js';
import { FREE_WITH_ROOM, READ_AT } from './plan.js';

/** Quem paga nos testes: o exemplo que a Receita Federal publica, escrito e normalizado. */
export const PAYER = { written: '12.ABC.345/01DE-35', sent: '12ABC34501DE35' };

/** Trinta minutos depois da hora do servidor: o prazo de um Pix criado agora. */
export const PIX_EXPIRES_AT = '2027-01-20T12:30:00Z';

/** O mesmo tanto para uma confirmação do banco, também pela hora do servidor. */
const CARD_AUTHENTICATION_EXPIRES_AT = '2027-01-20T12:30:00Z';

/** Um código no formato do Pix, com um endereço que não existe: nenhum banco o paga. */
export const PIX_CODE =
  '00020101021226850014br.gov.bcb.pix2563example.invalid/pix/v2/00000000-0000-4000-8000-0000000000005204899953039865802BR5913Nexus Exemplo6009SAO PAULO62070503***63040000';

/** O identificador da enésima cobrança de um teste. */
const paymentId = (number) => `a1000000-0000-4000-8000-${String(number).padStart(12, '0')}`;

/**
 * Uma cobrança, como o backend a guarda.
 *
 * @param {object} [changes] o que nela é diferente de um Pix recém-criado
 */
export function payment(changes = {}) {
  const charge = {
    id: paymentId(1),
    plan: 'PRO',
    method: 'PIX',
    status: 'AWAITING_PAYMENT',
    amountCents: 4990,
    currency: 'BRL',
    periodDays: 30,
    createdAt: READ_AT,
    expiresAt: null,
    confirmedAt: null,
    pixCode: null,
    divergences: [],
    reversals: [],
    ...changes,
  };
  // Só um Pix que ainda pode ser pago tem prazo e código, e é assim que o contrato o responde.
  return charge.method === 'PIX' && charge.status === 'AWAITING_PAYMENT'
    ? { ...charge, expiresAt: PIX_EXPIRES_AT, pixCode: PIX_CODE, ...changes }
    : charge;
}

/** A cobrança na leitura dela: sem o que só o histórico conta. */
function asPayment(charge) {
  const answer = { ...charge };
  delete answer.divergences;
  delete answer.reversals;
  return answer;
}

/** A cobrança no histórico, que não tem campo para um código que paga. */
export function asEntry(charge) {
  const answer = { ...charge };
  delete answer.pixCode;
  return answer;
}

/**
 * O que uma compra encontrou.
 *
 * @typedef {object} Purchase
 * @property {any} body o corpo que a página enviou
 * @property {string | undefined} idempotencyKey
 * @property {string | undefined} csrfToken
 */

/**
 * Responde a tudo o que a página de contratação pede de uma organização.
 *
 * @param {import('@playwright/test').Page | import('@playwright/test').BrowserContext} target a
 *   página, ou o contexto, para duas abas da mesma pessoa verem o mesmo backend
 * @param {string} tenantId a organização
 * @param {object} [initial]
 * @param {object} [initial.subscription] o plano em vigor; FREE por padrão
 * @param {object} [initial.options] os meios, ou uma recusa (`problem`); por padrão só o Pix, no
 *   provedor simulado
 * @param {object[]} [initial.payments] as cobranças que já existem, da mais recente à mais antiga
 * @param {(purchase: Purchase, backend: any, route: import('@playwright/test').Route)
 *   => unknown} [initial.onPurchase] o que fazer com uma compra. O que devolve é a resposta de
 *   `route.fulfill`; nada, quando ele mesmo encerrou a requisição. Por padrão cria um Pix
 */
export async function simulateCheckout(target, tenantId, initial = {}) {
  const backend = {
    subscription: FREE_WITH_ROOM.subscription,
    options: { environment: 'SIMULATED', methods: [{ method: 'PIX', cardPublicKey: null }] },
    payments: /** @type {any[]} */ ([]),
    onPurchase: (purchase, self) => self.create({ method: purchase.body.method }),
    /** A confirmação do banco, que o débito abre antes da compra. */
    cardAuthentication: () => ({
      json: {
        session: 'SESSAO-DOS-TESTES',
        expiresAt: CARD_AUTHENTICATION_EXPIRES_AT,
      },
    }),
    ...initial,
    /** As compras que chegaram. */
    purchases: /** @type {Purchase[]} */ ([]),
    /** As requisições que chegaram, como método e caminho dentro da organização. */
    requests: /** @type {string[]} */ ([]),
    /** Guarda uma cobrança nova e a responde como o backend: `201` com a situação conhecida. */
    create(changes) {
      const created = payment({ id: paymentId(backend.payments.length + 1), ...changes });
      backend.payments = [created, ...backend.payments];
      return { status: 201, json: asPayment(created) };
    },
    /** Muda a cobrança mais recente, como a rotina de conferência faria. */
    settle(changes) {
      const [latest, ...others] = backend.payments;
      backend.payments = [payment({ ...asPayment(latest), pixCode: null, ...changes }), ...others];
    },
  };
  await target.route(`**/app/api/v1/organizations/${tenantId}/**`, async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.split(`/${tenantId}/`)[1];
    backend.requests.push(`${request.method()} ${path}`);
    const answer = await answerTo(path, request, route);
    // Sem resposta, a compra encerrou a requisição por conta própria (uma conexão que caiu).
    return answer && route.fulfill(answer);
  });

  function answerTo(path, request, route) {
    if (request.method() === 'POST' && path === 'payments') {
      const headers = request.headers();
      const purchase = {
        body: request.postDataJSON(),
        idempotencyKey: headers['idempotency-key'],
        csrfToken: headers['x-xsrf-token'],
      };
      backend.purchases.push(purchase);
      return backend.onPurchase(purchase, backend, route);
    }
    if (request.method() === 'POST' && path === 'card-authentications') {
      return backend.cardAuthentication();
    }
    const [resource, id] = path.split('/');
    if (resource === 'payments' && id) {
      const found = backend.payments.find((charge) => charge.id === id);
      return found ? { json: asPayment(found) } : problem(404, 'payment.not_found');
    }
    const answer = {
      subscription: backend.subscription,
      'payment-options': backend.options,
      payments: { items: backend.payments.map(asEntry), nextCursor: null },
    }[resource];
    if (!answer) {
      // A página não tem outra leitura: qualquer outra seria uma requisição que ela não deve fazer.
      throw new Error(`The checkout asked for ${path}`);
    }
    return typeof answer.status === 'number' ? answer : { json: answer };
  }
  return backend;
}
