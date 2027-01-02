/**
 * A contratação do PRO (`/checkout?organization=<id>`) no navegador, sobre o build: a compra com
 * Pix e com cartão, o acompanhamento até o desfecho, e o que a tela faz quando algo no caminho
 * falha. O backend é simulado, com as cobranças guardadas entre as requisições
 * (../support/payments.js); a mesma jornada contra a aplicação de verdade está em
 * ../runtime/payments.spec.js.
 *
 * O que estes testes protegem acima de tudo:
 *
 * - "Pago" só aparece quando a API confirmou;
 * - uma intenção gera uma compra, com clique duplo, duas abas ou uma resposta perdida;
 * - o cartão sai do navegador cifrado com a chave que a API informou, e não fica em lugar nenhum;
 * - um cartão de débito só é cobrado depois que o banco respondeu.
 */
import jsQR from 'jsqr';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  CSRF_TOKEN,
  LUME,
  VERTICE,
  answerOrganizations,
  answerSession,
  problem,
  sessionExpired,
  signedIn,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import {
  CARD_AUTHENTICATION,
  CARD_PUBLIC_KEY,
  openCard,
  simulateCardLibrary,
} from '../support/card-library.js';
import { watchConsole } from '../support/console.js';
import { PAYER, PIX_CODE, payment, simulateCheckout } from '../support/payments.js';
import { FREE_WITH_ROOM, PERIOD, PRO_IN_FORCE } from '../support/plan.js';
import { expect, test } from '../support/test.js';

const checkoutOf = ({ id }) => `/checkout?organization=${id}`;

/** Todos os meios, com a chave do cartão, no ambiente de testes do PagBank. */
const EVERY_METHOD = {
  environment: 'SANDBOX',
  methods: [
    { method: 'PIX', cardPublicKey: null },
    { method: 'DEBIT_CARD', cardPublicKey: CARD_PUBLIC_KEY },
    { method: 'CREDIT_CARD', cardPublicKey: CARD_PUBLIC_KEY },
  ],
};

/** O número de teste que as bandeiras publicam, com o resto inventado. */
const CARD = { number: '4242424242424242', expiry: '12/30', code: '123', holder: 'Ana Prado' };

/** O que o banco exige de quem paga com débito, como a pessoa escreve. Nada é de alguém. */
const CARDHOLDER = {
  'E-mail': 'ana.prado@exemplo.com',
  Celular: '11987654321',
  CEP: '01311300',
  Cidade: 'São Paulo',
  'Rua ou avenida': 'Avenida de Exemplo',
  Número: '100',
};

/** O que aparece em cada ponto da compra, pelo nome que o leitor de tela dá. */
const purchase = (page) => page.getByRole('region', { name: 'Pagamento', exact: true });
const summary = (page) => page.getByRole('region', { name: 'Resumo' });
const tracking = (page, title) => page.getByRole('region', { name: title, exact: true });
const documentField = (page) => page.getByLabel('CPF ou CNPJ de quem paga');
const method = (page, name) => page.getByRole('radio', { name: new RegExp(`^${name}`) });
const pixButton = (page) => page.getByRole('button', { name: /^Gerar Pix de R\$\s49,90$/ });
const creditButton = (page) =>
  page.getByRole('button', { name: /^Pagar R\$\s49,90 com cartão de crédito$/ });

const debitButton = (page) =>
  page.getByRole('button', { name: /^Pagar R\$\s49,90 com cartão de débito$/ });
const heading = (page, name) => page.getByRole('heading', { name, exact: true });

/**
 * Abre a página com o backend simulado.
 *
 * @param {import('@playwright/test').Page} page
 * @param {Parameters<typeof simulateCheckout>[2] & { role?: string }} [options]
 */
async function openCheckout(page, { role = 'OWNER', ...initial } = {}) {
  await signedInWith(page, { organizations: [{ ...AURORA, role }, LUME, VERTICE] });
  const backend = await simulateCheckout(page, AURORA.id, initial);
  await page.goto(checkoutOf(AURORA));
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
  return backend;
}

/** Escolhe o cartão, espera os campos e os preenche. */
async function fillCard(page, { number = CARD.number, name = 'Cartão de crédito' } = {}) {
  await method(page, name).check();
  await page.getByLabel('Número do cartão').fill(number);
  await page.getByLabel('Validade').fill(CARD.expiry);
  await page.getByLabel('Código de segurança').fill(CARD.code);
  await page.getByLabel('Nome impresso no cartão').fill(CARD.holder);
  await documentField(page).fill(PAYER.written);
}

/** Escolhe o débito e preenche o cartão e os dados que o banco exige. */
async function fillDebit(page) {
  await fillCard(page, { name: 'Cartão de débito' });
  for (const [label, value] of Object.entries(CARDHOLDER)) {
    await page.getByLabel(label, { exact: true }).fill(value);
  }
  await page.getByLabel('Estado', { exact: true }).selectOption('SP');
}

/** O que um QR Code na tela diz, lido de uma imagem dele, como a câmera de um aparelho faria. */
async function readQrCode(page, figure) {
  // Sem as animações: a imagem é a do código parado, e não a dele ainda surgindo na tela.
  const picture = (await figure.screenshot({ animations: 'disabled' })).toString('base64');
  const { pixels, width, height } = await page.evaluate(async (base64) => {
    const bytes = Uint8Array.from(atob(base64), (char) => char.charCodeAt(0));
    // Um bitmap, e não um `<img>`: a política da página não aceita imagens em `data:`.
    const bitmap = await createImageBitmap(new Blob([bytes], { type: 'image/png' }));
    const context = new OffscreenCanvas(bitmap.width, bitmap.height).getContext('2d');
    context.drawImage(bitmap, 0, 0);
    const image = context.getImageData(0, 0, bitmap.width, bitmap.height);
    return { pixels: [...image.data], width: image.width, height: image.height };
  }, picture);
  return jsQR(new Uint8ClampedArray(pixels), width, height)?.data;
}

/** Tudo em que um dado digitado poderia ter ficado: o endereço, o armazenamento e a tela. */
const keptByThePage = (page) =>
  page.evaluate(() =>
    JSON.stringify([
      location.href,
      history.state,
      { ...localStorage },
      { ...sessionStorage },
      document.cookie,
      document.body.innerHTML,
      [...document.querySelectorAll('input')].map(({ value }) => value),
    ]),
  );

test.beforeEach(async ({ context, baseURL }) => {
  await withCsrfCookie(context, baseURL);
});

test.describe('buying with Pix', () => {
  test('says what is bought, creates one charge and follows it until the PRO is in force', async ({
    page,
    baseURL,
  }) => {
    const console = watchConsole(page);
    const outside = [];
    page.on('request', (request) => {
      if (new URL(request.url()).origin !== baseURL) {
        outside.push(request.url());
      }
    });
    const backend = await openCheckout(page);

    await expect(page).toHaveTitle(`Contratar o PRO · ${AURORA.name} · Nexus`);
    await expect(page.locator('#checkout-content')).toContainText('Ambiente de demonstração');
    await expect(summary(page)).toContainText(AURORA.name);
    await expect(summary(page)).toContainText('PRO, com até 50 projetos ativos');
    await expect(summary(page)).toContainText('30 dias a partir da confirmação do pagamento');
    await expect(summary(page)).toContainText('Única, sem renovação automática');
    await expect(summary(page)).toContainText(/Total\s*R\$\s49,90/);
    // Só o meio que a API ofereceu: os outros não aparecem nem desabilitados.
    await expect(purchase(page).getByRole('radio')).toHaveCount(1);
    await expect(method(page, 'Pix')).toBeChecked();
    expect([...backend.requests].sort()).toEqual([
      'GET payment-options',
      'GET payments',
      'GET subscription',
    ]);

    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();

    const waiting = tracking(page, 'Aguardando o pagamento');
    await expect(waiting).toBeVisible();
    await expect(waiting.getByRole('heading', { level: 2 })).toBeFocused();
    expect(backend.purchases).toEqual([
      {
        // O preço não vai: quem o calcula é o backend.
        body: { plan: 'PRO', method: 'PIX', payerDocument: PAYER.sent },
        idempotencyKey: expect.stringMatching(/^[\w-]{16,128}$/),
        csrfToken: CSRF_TOKEN,
      },
    ]);
    await expect(waiting.getByLabel('Pix Copia e Cola')).toHaveValue(PIX_CODE);
    await expect(waiting).toContainText('32 minutos no total');
    await expect(waiting).toContainText('(faltam 29:');

    // Mudar a situação no backend é a única coisa que muda a tela.
    backend.settle({ status: 'CONFIRMED', confirmedAt: PERIOD.startsAt });
    backend.subscription = PRO_IN_FORCE.subscription;
    await waiting.getByRole('button', { name: 'Verificar agora' }).click();

    const paid = tracking(page, 'Pagamento confirmado');
    await expect(paid).toContainText('O PRO está em vigor até');
    await expect(page.getByLabel('Pix Copia e Cola')).toHaveCount(0);
    await expect(paid.getByRole('link', { name: 'Ver plano e consumo' })).toHaveAttribute(
      'href',
      `/plan?organization=${AURORA.id}`,
    );
    expect(backend.purchases).toHaveLength(1);
    // Quem paga com Pix não carrega nada de fora.
    expect(outside).toEqual([]);
    console.expectClean();
  });

  test('draws a QR Code that reads back as the code, and says it has no value here', async ({
    page,
  }) => {
    await openCheckout(page, { payments: [payment()] });
    const figure = page.getByRole('img', { name: 'QR Code de demonstração, sem valor' });
    await expect(figure).toBeVisible();

    expect(await readQrCode(page, figure)).toBe(PIX_CODE);
    await expect(page.getByText('Demonstração: não pode ser pago.')).toBeVisible();
  });

  test('copies the code and says so', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    await openCheckout(page, { payments: [payment()] });

    await page.getByRole('button', { name: 'Copiar código' }).click();

    await expect(page.getByRole('button', { name: 'Código copiado' })).toBeVisible();
    await expect(page.getByText('Ele é de demonstração e não pode ser pago.')).toBeVisible();
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(PIX_CODE);
  });

  test('keeps the line of the last answer on the page without leaving a hole for it', async ({
    page,
  }) => {
    await openCheckout(page, { payments: [payment()] });
    const waiting = tracking(page, 'Aguardando o pagamento');
    await expect(waiting.getByText('Quer pagar de outra forma?')).toBeVisible();
    /** O espaço entre o fim do conteúdo visível e a borda de baixo do cartão. */
    const spaceBelow = (/** @type {string} */ last) =>
      waiting.evaluate((card, selector) => {
        const visible = [...card.querySelectorAll(selector)].at(-1);
        return card.getBoundingClientRect().bottom - visible.getBoundingClientRect().bottom;
      }, last);

    // O mesmo espaço com a linha vazia e com a linha escrita: o do próprio cartão.
    const empty = await spaceBelow('.nx-note');
    await waiting.getByRole('button', { name: 'Verificar agora' }).click();
    await expect(waiting.getByText('nada mudou até agora')).toBeVisible();

    expect(Math.abs((await spaceBelow('.nx-tracking__answer')) - empty)).toBeLessThan(1);
  });

  test('asks by itself, and only then finds out that it was paid', async ({ page }) => {
    await page.clock.install();
    const backend = await openCheckout(page, { payments: [payment()] });
    await expect(tracking(page, 'Aguardando o pagamento')).toBeVisible();
    backend.settle({ status: 'CONFIRMED', confirmedAt: PERIOD.startsAt });
    backend.subscription = PRO_IN_FORCE.subscription;
    await expect(tracking(page, 'Aguardando o pagamento')).toBeVisible();

    await page.clock.runFor(5_000);

    // O fim do período vem de uma última leitura, que a página faz depois do desfecho. Contar antes
    // dela tomaria essa leitura por uma pergunta a mais.
    await expect(tracking(page, 'Pagamento confirmado')).toContainText('O PRO está em vigor até');
    // Um desfecho não muda mais: a página para de perguntar.
    const asked = backend.requests.length;
    await page.clock.runFor(120_000);
    expect(backend.requests.slice(asked)).toEqual([]);
  });

  test('withdraws the code when its time is over, without calling the charge ended', async ({
    page,
  }) => {
    await page.clock.install();
    const backend = await openCheckout(page, { payments: [payment()] });
    await expect(page.getByLabel('Pix Copia e Cola')).toBeVisible();

    await page.clock.fastForward(30 * 60_000);

    const checking = tracking(page, 'Conferindo o pagamento');
    await expect(checking).toContainText('Se você já pagou, aguarde');
    await expect(page.getByLabel('Pix Copia e Cola')).toHaveCount(0);
    await expect(page.getByRole('img', { name: /QR Code/ })).toHaveCount(0);

    backend.settle({ status: 'EXPIRED', expiresAt: null });
    await page.getByRole('button', { name: 'Verificar agora' }).click();
    const expired = tracking(page, 'O prazo do Pix terminou');
    await expect(expired).toContainText('não pague de novo');

    // Encerrada sem pagamento, a organização pode contratar outra vez.
    await expired.getByRole('button', { name: 'Fazer nova contratação' }).click();
    await expect(pixButton(page)).toBeVisible();
    await expect(page.locator('#checkout-content')).toContainText('Situação: expirado.');
  });

  test('takes an open charge up again after a reload, without buying another', async ({ page }) => {
    const backend = await openCheckout(page);
    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();
    await expect(tracking(page, 'Aguardando o pagamento')).toBeVisible();

    await page.reload();

    await expect(page.getByLabel('Pix Copia e Cola')).toHaveValue(PIX_CODE);
    await expect(purchase(page)).toHaveCount(0);
    expect(backend.purchases).toHaveLength(1);
  });

  test('refuses a document that cannot exist, next to its field, and sends nothing', async ({
    page,
  }) => {
    const backend = await openCheckout(page);
    await documentField(page).fill('12.ABC.345/01DE-34');
    await pixButton(page).click();

    await expect(documentField(page)).toBeFocused();
    await expect(documentField(page)).toHaveAccessibleDescription(
      /Informe um CPF ou um CNPJ válido/,
    );
    expect(backend.purchases).toEqual([]);
  });
});

test.describe('buying with a credit card', () => {
  test('sends the card sealed with the key of the API, and keeps none of it', async ({ page }) => {
    const console = watchConsole(page);
    const library = await simulateCardLibrary(page);
    const backend = await openCheckout(page, {
      options: EVERY_METHOD,
      onPurchase: ({ body }, self) => self.create({ method: body.method, status: 'PROCESSING' }),
    });
    await expect(page.locator('#checkout-content')).toContainText('Ambiente de testes do PagBank');
    await expect(method(page, 'Pix')).toBeChecked();
    expect(library.requests()).toBe(0);

    await fillCard(page);
    // Agrupado como no cartão, para ser conferido.
    await expect(page.getByLabel('Número do cartão')).toHaveValue('4242 4242 4242 4242');
    await creditButton(page).click();

    const processing = tracking(page, 'Pagamento em análise');
    await expect(processing).toContainText('Isso não é uma recusa: não pague de novo.');
    expect(library.requests()).toBe(1);
    const [{ body }] = backend.purchases;
    expect(body).toEqual({
      plan: 'PRO',
      method: 'CREDIT_CARD',
      payerDocument: PAYER.sent,
      card: { encrypted: expect.any(String), holderName: CARD.holder },
    });
    expect(openCard(body.card.encrypted)).toEqual({
      number: CARD.number,
      expMonth: '12',
      expYear: '2030',
      securityCode: CARD.code,
      holder: CARD.holder,
    });
    // Nem em claro no que foi enviado, nem em lugar nenhum da página.
    for (const text of [JSON.stringify(body), await keptByThePage(page)]) {
      expect(text).not.toContain(CARD.number);
      expect(text).not.toContain('4242 4242');
      expect(text).not.toContain(`"${CARD.code}"`);
    }
    expect(await keptByThePage(page)).not.toContain(PAYER.sent);

    backend.settle({ status: 'DECLINED' });
    await processing.getByRole('button', { name: 'Verificar agora' }).click();
    await expect(tracking(page, 'Pagamento recusado')).toContainText('o PRO não foi contratado');
    console.expectClean();
  });

  test('going to the plan and back keeps the method, and nothing of who pays', async ({ page }) => {
    await simulateCardLibrary(page);
    await openCheckout(page, { options: EVERY_METHOD });
    await fillCard(page);

    // A página do plano também lê o consumo, que o checkout nunca pede. O teste responde a ele e espera
    // a página ficar pronta: sair no meio das leituras dela deixaria o resultado por conta do acaso.
    await page.route('**/usage', (route) => route.fulfill({ json: FREE_WITH_ROOM.usage }));
    await page.getByRole('link', { name: 'Plano e consumo' }).click();
    await expect(page.getByRole('heading', { level: 2, name: 'Consumo' })).toBeVisible();
    await page.goBack();

    await expect(method(page, 'Cartão de crédito')).toBeChecked();
    for (const label of ['Número do cartão', 'Código de segurança', 'CPF ou CNPJ de quem paga']) {
      await expect(page.getByLabel(label)).toHaveValue('');
    }
    expect(new URL(page.url()).search).toMatch(/^\?organization=[0-9a-f-]{36}&method=CREDIT_CARD$/);
  });

  test('a refusal leads to another attempt, with the card typed again', async ({ page }) => {
    await simulateCardLibrary(page);
    const backend = await openCheckout(page, {
      options: EVERY_METHOD,
      onPurchase: ({ body }, self) => self.create({ method: body.method, status: 'DECLINED' }),
    });
    await fillCard(page);
    await creditButton(page).click();
    await tracking(page, 'Pagamento recusado')
      .getByRole('button', { name: 'Fazer nova contratação' })
      .click();

    await expect(page.locator('#checkout-content')).toContainText('Situação: recusado.');
    await expect(method(page, 'Cartão de crédito')).toBeChecked();
    await expect(page.getByLabel('Número do cartão')).toHaveValue('');
    await expect(page.getByLabel('Código de segurança')).toHaveValue('');
    await fillCard(page);
    await creditButton(page).click();
    await expect(tracking(page, 'Pagamento recusado')).toBeVisible();
    // Uma nova decisão da pessoa é uma nova intenção, e tem outra chave.
    expect(new Set(backend.purchases.map(({ idempotencyKey }) => idempotencyKey)).size).toBe(2);
  });

  test('a card the library refuses is refused at its field, and is not sent', async ({ page }) => {
    await simulateCardLibrary(page);
    const backend = await openCheckout(page, { options: EVERY_METHOD });
    await fillCard(page, { number: '4000000000000002' });
    await creditButton(page).click();

    await expect(page.getByLabel('Número do cartão')).toBeFocused();
    await expect(page.getByLabel('Número do cartão')).toHaveAccessibleDescription(
      /ele não foi aceito/,
    );
    expect(backend.purchases).toEqual([]);
  });

  test('without the library there is no card, and the other methods go on', async ({ page }) => {
    const library = await simulateCardLibrary(page);
    library.available = false;
    const backend = await openCheckout(page, { options: EVERY_METHOD });
    await method(page, 'Cartão de crédito').check();

    const notice = page
      .getByRole('alert')
      .filter({ hasText: 'Não foi possível preparar o cartão' });
    await expect(notice).toBeVisible();
    await expect(page.getByLabel('Número do cartão')).toHaveCount(0);
    await documentField(page).fill(PAYER.written);
    await creditButton(page).click();
    await expect(purchase(page)).toContainText('Os campos do cartão ainda não carregaram.');
    expect(backend.purchases).toEqual([]);

    library.available = true;
    await notice.getByRole('button', { name: 'Tentar novamente' }).click();
    await expect(page.getByLabel('Número do cartão')).toBeVisible();

    await method(page, 'Pix').check();
    await expect(page.getByLabel('Número do cartão')).toHaveCount(0);
    await pixButton(page).click();
    await expect(tracking(page, 'Aguardando o pagamento')).toBeVisible();
    expect(backend.purchases[0].body).not.toHaveProperty('card');
  });

  test('the policy of the page lets in that one script and no other from the same address', async ({
    page,
  }) => {
    await simulateCardLibrary(page);
    let served = 0;
    await page.route('https://assets.pagseguro.com.br/another.js', (route) => {
      served += 1;
      return route.fulfill({ contentType: 'text/javascript', body: 'window.intruder = true;' });
    });
    await openCheckout(page, { options: EVERY_METHOD });
    await method(page, 'Cartão de crédito').check();
    await expect(page.getByLabel('Número do cartão')).toBeVisible();

    const outcome = await page.evaluate(
      () =>
        new Promise((resolve) => {
          const script = document.createElement('script');
          script.src = 'https://assets.pagseguro.com.br/another.js';
          script.addEventListener('load', () => resolve('loaded'));
          script.addEventListener('error', () => resolve('blocked'));
          document.head.append(script);
        }),
    );

    expect(outcome).toBe('blocked');
    expect(served).toBe(0);
  });
});

test.describe('buying with a debit card', () => {
  test('is charged only after the bank answered, and tells only the bank who pays', async ({
    page,
  }) => {
    const console = watchConsole(page);
    await simulateCardLibrary(page, { challenges: true });
    const backend = await openCheckout(page, {
      options: EVERY_METHOD,
      onPurchase: ({ body }, self) => self.create({ method: body.method, status: 'PROCESSING' }),
    });
    await fillDebit(page);
    await expect(page.getByLabel('Celular')).toHaveValue('(11) 98765-4321');
    await expect(page.getByLabel('CEP')).toHaveValue('01311-300');
    await debitButton(page).click();

    await expect(heading(page, 'Seu banco quer confirmar que é você')).toBeFocused();
    await expect(page.getByText('Banco de Exemplo vai pedir')).toBeVisible();
    // Enquanto o banco fala, não há formulário para mudar.
    await expect(documentField(page)).toBeHidden();
    await expect(page.getByRole('dialog', { name: 'Janela do banco' })).toHaveCount(0);
    expect(backend.purchases).toEqual([]);

    await page.getByRole('button', { name: 'Continuar no banco' }).click();
    await page.getByRole('button', { name: 'Aprovar no banco' }).click();
    await expect(tracking(page, 'Pagamento em análise')).toBeVisible();

    const [{ body }] = backend.purchases;
    expect(backend.purchases).toHaveLength(1);
    expect(body).toEqual({
      plan: 'PRO',
      method: 'DEBIT_CARD',
      payerDocument: PAYER.sent,
      card: {
        encrypted: expect.any(String),
        holderName: CARD.holder,
        authenticationId: CARD_AUTHENTICATION,
      },
    });
    const asked = await page.evaluate(() => /** @type {any} */ (window).askedToTheBank);
    expect(asked).toEqual([
      {
        session: 'SESSAO-DOS-TESTES',
        env: 'SANDBOX',
        data: {
          customer: {
            name: 'Ana Prado',
            email: 'ana.prado@exemplo.com',
            phones: [{ country: '55', area: '11', number: '987654321', type: 'MOBILE' }],
          },
          paymentMethod: {
            type: 'DEBIT_CARD',
            installments: 1,
            card: { encrypted: expect.any(String) },
          },
          amount: { value: 4990, currency: 'BRL' },
          billingAddress: {
            street: 'Avenida de Exemplo',
            number: '100',
            city: 'São Paulo',
            regionCode: 'SP',
            country: 'BRA',
            postalCode: '01311300',
          },
          dataOnly: false,
        },
      },
    ]);
    // O mesmo cartão, cifrado duas vezes: um texto cifrado serve a um uso só.
    const { encrypted } = asked[0].data.paymentMethod.card;
    expect(openCard(encrypted)).toEqual(openCard(body.card.encrypted));
    expect(encrypted).not.toBe(body.card.encrypted);

    const kept = await keptByThePage(page);
    for (const text of ['4242 4242', CARD.number, ...Object.values(CARDHOLDER).slice(0, 5)]) {
      expect(kept).not.toContain(text);
    }
    console.expectClean();
  });

  test('a card without the confirmation charges nothing, and another method goes on', async ({
    page,
  }) => {
    await simulateCardLibrary(page, { answer: { status: 'AUTH_NOT_SUPPORTED' } });
    const backend = await openCheckout(page, { options: EVERY_METHOD });
    await fillDebit(page);
    await debitButton(page).click();

    await expect(page.getByRole('alert')).toContainText('Este cartão não faz débito pela internet');
    await expect(page.getByRole('alert')).toContainText('Nada foi cobrado.');
    await expect(page.getByLabel('E-mail')).toHaveValue(CARDHOLDER['E-mail']);
    await expect(page.getByLabel('Código de segurança')).toHaveValue('');
    expect(backend.purchases).toEqual([]);

    await method(page, 'Pix').check();
    await expect(page.getByLabel('E-mail')).toHaveCount(0);
    await pixButton(page).click();
    await expect(tracking(page, 'Aguardando o pagamento')).toBeVisible();
    expect(backend.purchases).toHaveLength(1);
  });

  test('giving up gives the form back, and charges nothing', async ({ page }) => {
    await simulateCardLibrary(page, { challenges: true });
    const backend = await openCheckout(page, { options: EVERY_METHOD });
    await fillDebit(page);
    await debitButton(page).click();
    await page.getByRole('button', { name: 'Desistir' }).click();

    await expect(debitButton(page)).toBeFocused();
    await expect(page.getByText('Confirmação interrompida')).toBeVisible();
    await expect(page.getByLabel('Número do cartão')).toHaveValue('4242 4242 4242 4242');
    expect(backend.purchases).toEqual([]);
  });

  test('giving up with the bank open reads the page again, with the method and nothing typed', async ({
    page,
  }) => {
    await simulateCardLibrary(page, { challenges: true });
    const backend = await openCheckout(page, { options: EVERY_METHOD });
    await fillDebit(page);
    await debitButton(page).click();
    await page.getByRole('button', { name: 'Continuar no banco' }).click();
    await expect(page.getByRole('dialog', { name: 'Janela do banco' })).toBeVisible();
    await page.keyboard.press('Escape');
    await page.getByRole('button', { name: 'Desistir' }).click();

    await expect(method(page, 'Cartão de débito')).toBeChecked();
    await expect(page.getByLabel('Número do cartão')).toHaveValue('');
    await expect(page.getByLabel('E-mail')).toHaveValue('');
    await expect(page.getByRole('dialog')).toHaveCount(0);
    expect(backend.purchases).toEqual([]);
  });

  test('without the confirmation of the bank available, says so and charges nothing', async ({
    page,
  }) => {
    await simulateCardLibrary(page);
    const backend = await openCheckout(page, {
      options: EVERY_METHOD,
      cardAuthentication: () => problem(503, 'payment.card_authentication_unavailable'),
    });
    await fillDebit(page);
    await debitButton(page).click();

    await expect(page.getByRole('alert')).toContainText(
      'A confirmação do banco está indisponível agora',
    );
    await expect(page.getByRole('button', { name: 'Verificar de novo' })).toHaveCount(0);
    expect(backend.purchases).toEqual([]);
  });

  test('what the bank would refuse is said at each field before anything is sent', async ({
    page,
  }) => {
    await simulateCardLibrary(page);
    const backend = await openCheckout(page, { options: EVERY_METHOD });
    await fillDebit(page);
    await page.getByLabel('Nome impresso no cartão').fill('Ana');
    await page.getByLabel('Celular').fill('1134567890');
    await debitButton(page).click();

    await expect(page.getByLabel('Nome impresso no cartão')).toBeFocused();
    await expect(page.getByLabel('Celular')).toHaveAttribute('aria-invalid', 'true');
    await expect(page.getByLabel('CEP')).not.toHaveAttribute('aria-invalid', 'true');
    expect(backend.requests.filter((sent) => sent.startsWith('POST'))).toEqual([]);
  });
});

test.describe('one intention, one purchase', () => {
  test('a double click buys once', async ({ page }) => {
    let answer;
    const answered = new Promise((resolve) => {
      answer = resolve;
    });
    const backend = await openCheckout(page, {
      onPurchase: async ({ body }, self) => {
        await answered;
        return self.create({ method: body.method });
      },
    });
    await documentField(page).fill(PAYER.written);

    await pixButton(page).dblclick();
    await documentField(page).press('Enter');
    answer();

    await expect(tracking(page, 'Aguardando o pagamento')).toBeVisible();
    expect(backend.purchases).toHaveLength(1);
  });

  test('a second tab finds the charge of the first instead of creating another', async ({
    context,
  }) => {
    await answerSession(/** @type {any} */ (context), signedIn());
    await answerOrganizations(/** @type {any} */ (context), [AURORA]);
    const backend = await simulateCheckout(context, AURORA.id, {
      options: EVERY_METHOD,
      onPurchase: ({ body }, self) =>
        self.payments.length > 0
          ? problem(409, 'payment.in_progress')
          : self.create({ method: body.method }),
    });
    const [first, second] = [await context.newPage(), await context.newPage()];
    for (const page of [first, second]) {
      await page.goto(checkoutOf(AURORA));
      await expect(purchase(page)).toBeVisible();
      await documentField(page).fill(PAYER.written);
    }
    await pixButton(first).click();
    await expect(tracking(first, 'Aguardando o pagamento')).toBeVisible();

    await pixButton(second).click();

    await expect(second.getByRole('alert')).toContainText(
      'Já existe uma cobrança em aberto nesta organização.',
    );
    await expect(second.getByLabel('Pix Copia e Cola')).toHaveValue(PIX_CODE);
    expect(backend.payments).toHaveLength(1);
  });

  test('a lost answer is looked up in the history, and never sent again', async ({ page }) => {
    const backend = await openCheckout(page, {
      onPurchase: ({ body }, self, route) => {
        // O backend criou a cobrança, e a conexão caiu antes de a resposta chegar.
        self.create({ method: body.method });
        return route.abort('connectionreset');
      },
    });
    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();

    await expect(page.getByLabel('Pix Copia e Cola')).toHaveValue(PIX_CODE);
    expect(backend.purchases).toHaveLength(1);
  });

  test('a lost answer with no charge in sight leaves the doubt written, and the choice to the person', async ({
    page,
  }) => {
    const backend = await openCheckout(page, {
      onPurchase: (bought, self, route) => route.abort('connectionreset'),
    });
    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();

    const doubt = purchase(page).getByRole('alert');
    await expect(doubt).toContainText('Não foi possível confirmar o resultado da operação');
    await expect(doubt).toContainText('nenhuma cobrança nova aparece nesta organização');
    expect(backend.purchases).toHaveLength(1);

    // A cobrança apareceu depois: verificar de novo a encontra, sem outra compra.
    backend.create({ method: 'PIX' });
    await doubt.getByRole('button', { name: 'Verificar de novo' }).click();
    await expect(page.getByLabel('Pix Copia e Cola')).toHaveValue(PIX_CODE);
    expect(backend.purchases).toHaveLength(1);
  });

  test('a repetition after a lost answer carries the same key', async ({ page }) => {
    let attempts = 0;
    const backend = await openCheckout(page, {
      onPurchase: ({ body }, self, route) => {
        attempts += 1;
        return attempts === 1
          ? route.abort('connectionreset')
          : self.create({ method: body.method });
      },
    });
    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();
    await expect(purchase(page).getByRole('alert')).toBeVisible();
    await pixButton(page).click();

    await expect(tracking(page, 'Aguardando o pagamento')).toBeVisible();
    const [first, second] = backend.purchases.map(({ idempotencyKey }) => idempotencyKey);
    expect(second).toBe(first);
  });

  test('a purchase refused because the provider is out says that nothing was charged', async ({
    page,
  }) => {
    await openCheckout(page, {
      onPurchase: () => problem(503, 'payment.purchases_unavailable'),
    });
    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();

    const alert = purchase(page).getByRole('alert');
    await expect(alert).toContainText('A contratação está indisponível agora');
    await expect(alert).toContainText('Nada foi cobrado.');
    await expect(documentField(page)).toHaveValue(PAYER.written);
  });
});

test.describe('when there is nothing to buy', () => {
  test('with the PRO in force, says until when and offers no purchase', async ({ page }) => {
    await openCheckout(page, { subscription: PRO_IN_FORCE.subscription });

    await expect(page.getByRole('heading', { name: 'O PRO está em vigor' })).toBeVisible();
    await expect(purchase(page)).toHaveCount(0);
  });

  test('without a method, says that the purchase is not available here', async ({ page }) => {
    await openCheckout(page, { options: { environment: null, methods: [] } });

    await expect(
      page.getByRole('heading', { name: 'A contratação não está disponível agora' }),
    ).toBeVisible();
    await expect(purchase(page)).toHaveCount(0);
  });

  test('an untreated late payment is told before another purchase', async ({ page }) => {
    await openCheckout(page, {
      payments: [
        payment({
          status: 'EXPIRED',
          divergences: [
            {
              reason: 'LATE_PAYMENT',
              amountCents: 4990,
              currency: 'BRL',
              detectedAt: '2027-01-20T11:50:00Z',
              outcome: null,
              treatedAt: null,
            },
          ],
        }),
      ],
    });

    await expect(page.getByRole('alert')).toContainText('O valor não ativou o PRO.');
    await expect(pixButton(page)).toBeVisible();
  });

  for (const role of ['ADMIN', 'MANAGER', 'MEMBER', 'VIEWER']) {
    test(`the role ${role} reads who contracts, and nothing financial is asked for`, async ({
      page,
    }) => {
      const backend = await openCheckout(page, { role });

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Seu papel não contrata planos',
      );
      await expect(purchase(page)).toHaveCount(0);
      // Um pedido feito logo depois de a tela aparecer também contaria.
      await page.waitForLoadState('networkidle');
      expect(backend.requests).toEqual([]);
    });
  }

  test('a suspended organization is explained, and nothing of it is asked for', async ({
    page,
  }) => {
    await signedInWith(page);
    const backend = await simulateCheckout(page, VERTICE.id);

    await page.goto(checkoutOf(VERTICE));

    await expect(page.getByRole('alert').getByRole('heading', { level: 1 })).toHaveText(
      `${VERTICE.name} está suspensa`,
    );
    await page.waitForLoadState('networkidle');
    expect(backend.requests).toEqual([]);
  });

  test('an address of no organization of the person shows nothing', async ({ page }) => {
    await signedInWith(page);

    await page.goto('/checkout?organization=3b1f8c2e-7d4a-4e9b-a6c5-0f1e2d3c4b5a');

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
  });

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto(checkoutOf(AURORA));

    await expect(page).toHaveURL(/\/$/);
  });
});

test.describe('losses on the way', () => {
  test('a session that ended during the purchase is announced once, and nothing is claimed', async ({
    page,
  }) => {
    await openCheckout(page, { onPurchase: () => sessionExpired() });
    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();

    await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toHaveCount(1);
    await expect(page.getByText(/Pagamento confirmado|Aguardando o pagamento/)).toHaveCount(0);
  });

  test('a suspension found while buying replaces the page', async ({ page }) => {
    await openCheckout(page, { onPurchase: () => problem(403, 'tenant.suspended') });
    await documentField(page).fill(PAYER.written);
    await pixButton(page).click();

    await expect(page.getByRole('alert').getByRole('heading', { level: 1 })).toHaveText(
      `${AURORA.name} está suspensa`,
    );
  });

  test('a reading that failed offers another, and no purchase in the meantime', async ({
    page,
  }) => {
    const backend = await openCheckout(page, {
      options: problem(503, 'platform.dependency_unavailable'),
    });
    await expect(page.getByRole('alert')).toContainText('Serviço temporariamente indisponível');
    await expect(purchase(page)).toHaveCount(0);

    backend.options = EVERY_METHOD;
    await page.getByRole('button', { name: 'Tentar novamente' }).click();

    await expect(purchase(page).getByRole('radio')).toHaveCount(3);
  });
});

test.describe('accessibility', () => {
  for (const [name, initial, ready] of [
    ['the purchase', { options: EVERY_METHOD }, purchase],
    ['a Pix to pay', { payments: [payment()] }, (page) => tracking(page, 'Aguardando o pagamento')],
    [
      'the PRO in force',
      { subscription: PRO_IN_FORCE.subscription },
      (page) => page.getByRole('heading', { name: 'O PRO está em vigor' }),
    ],
  ]) {
    test(`has no violation with ${name}`, async ({ page }) => {
      await openCheckout(page, /** @type {any} */ (initial));
      await expect(/** @type {any} */ (ready)(page)).toBeVisible();

      await expectAccessible(page);
    });
  }

  test('has no violation with the card fields and their problems on screen', async ({ page }) => {
    await simulateCardLibrary(page);
    await openCheckout(page, { options: EVERY_METHOD });
    await method(page, 'Cartão de crédito').check();
    await expect(page.getByLabel('Número do cartão')).toBeVisible();
    await creditButton(page).click();
    await expect(page.getByLabel('Número do cartão')).toBeFocused();

    await expectAccessible(page);
  });

  test('has no violation with what the bank asks of who pays, nor while it confirms', async ({
    page,
  }) => {
    await simulateCardLibrary(page, { challenges: true });
    await openCheckout(page, { options: EVERY_METHOD });
    await method(page, 'Cartão de débito').check();
    await expect(page.getByLabel('E-mail')).toBeVisible();
    await debitButton(page).click();
    await expect(page.getByLabel('Número do cartão')).toBeFocused();
    await expectAccessible(page);

    await fillDebit(page);
    await debitButton(page).click();
    await expect(heading(page, 'Seu banco quer confirmar que é você')).toBeFocused();
    await expectAccessible(page);
  });

  test('has no violation after a refusal', async ({ page }) => {
    await simulateCardLibrary(page);
    await openCheckout(page, {
      options: EVERY_METHOD,
      onPurchase: ({ body }, self) => self.create({ method: body.method, status: 'DECLINED' }),
    });
    await fillCard(page);
    await creditButton(page).click();
    await expect(tracking(page, 'Pagamento recusado')).toBeVisible();

    await expectAccessible(page);
  });
});
