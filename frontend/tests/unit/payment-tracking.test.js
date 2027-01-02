/**
 * O acompanhamento de uma cobrança: o que se afirma em cada situação, quando se pergunta de novo e
 * quando se para de perguntar. "Pago" só pode vir da API, e um código vencido não pode continuar na
 * tela.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  createPaymentTracking,
  FIRST_WAIT_MS,
  formatTimeLeft,
  LONGEST_WAIT_MS,
  phaseOf,
} from '../../src/features/checkout/payment-tracking.js';
import { networkError } from '../../src/shared/api/problem.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';

const ORGANIZATION = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const ID = 'e1000000-0000-4000-8000-000000000001';
const NOW = '2027-01-12T14:03:00Z';
const CODE = 'PIX SIMULADO - SEM VALOR';

const pix = (overrides = {}) => ({
  id: ID,
  plan: 'PRO',
  method: 'PIX',
  status: 'AWAITING_PAYMENT',
  amountCents: 4990,
  currency: 'BRL',
  periodDays: 30,
  createdAt: NOW,
  expiresAt: '2027-01-12T14:33:00Z',
  confirmedAt: null,
  pixCode: CODE,
  ...overrides,
});
const closed = (status) =>
  pix({ status, pixCode: null, confirmedAt: status === 'CONFIRMED' ? NOW : null });

/** O que cada leitura responde; um erro é lançado. */
let answers;
let request;
let leavesPage;
let onAnotherPurchase;
let tracking;
let hidden;

const asked = () => request.mock.calls.filter(([resource]) => resource === `/payments/${ID}`);
const title = () => document.getElementById('tracking-title');
const text = () => document.body.textContent.replaceAll('\u00a0', ' ');
const button = (label) =>
  [...document.querySelectorAll('button')].find((candidate) => candidate.textContent === label);
const settled = () => vi.advanceTimersByTimeAsync(0);

/** Acompanha um pagamento na página. */
function follow(payment = pix(), { environment = 'SIMULATED' } = {}) {
  tracking = createPaymentTracking({
    payment,
    organizationId: ORGANIZATION,
    scope: { request },
    environment,
    clock: { now: () => new Date() },
    leavesPage,
    onAnotherPurchase,
  });
  document.body.append(tracking.element);
  tracking.start();
}

/** Esconde ou mostra a aba. */
function turnTab(toHidden) {
  hidden = toHidden;
  document.dispatchEvent(new Event('visibilitychange'));
}

beforeEach(() => {
  vi.useFakeTimers({ now: new Date(NOW) });
  hidden = false;
  vi.spyOn(document, 'hidden', 'get').mockImplementation(() => hidden);
  answers = { payment: pix(), history: { items: [], nextCursor: null }, subscription: null };
  request = vi.fn(async (resource) => {
    const key = resource.startsWith(`/payments/${ID}`)
      ? 'payment'
      : resource.startsWith('/payments')
        ? 'history'
        : 'subscription';
    if (answers[key] instanceof Error) {
      throw answers[key];
    }
    return answers[key];
  });
  leavesPage = vi.fn().mockReturnValue(false);
  onAnotherPurchase = vi.fn();
});

afterEach(() => {
  tracking?.stop();
  document.body.replaceChildren();
  vi.useRealTimers();
});

describe('phaseOf', () => {
  it.each([
    ['2027-01-12T14:32:59.999Z', 'AWAITING_PAYMENT'],
    ['2027-01-12T14:33:00Z', 'CHECKING'],
    ['2027-01-12T15:00:00Z', 'CHECKING'],
  ])('at %s an unpaid Pix is %s', (now, phase) => {
    expect(phaseOf(pix(), new Date(now))).toBe(phase);
  });

  it.each(['CREATED', 'PROCESSING', 'CONFIRMED', 'DECLINED', 'EXPIRED', 'CANCELED'])(
    'a deadline that passed does not change %s',
    (status) => {
      expect(phaseOf(pix({ status }), new Date('2027-01-13T00:00:00Z'))).toBe(status);
    },
  );

  it('a charge without a deadline is never overdue', () => {
    expect(phaseOf(pix({ expiresAt: null }), new Date('2030-01-01T00:00:00Z'))).toBe(
      'AWAITING_PAYMENT',
    );
  });
});

describe('formatTimeLeft', () => {
  it.each([
    [1_800_000, '30:00'],
    [1_745_000, '29:05'],
    [59_001, '1:00'],
    [1, '0:01'],
    [0, '0:00'],
    [-5_000, '0:00'],
  ])('%i ms is %s', (milliseconds, written) => {
    expect(formatTimeLeft(milliseconds)).toBe(written);
  });
});

describe('a Pix to be paid', () => {
  it('shows the drawing, the code, the hour it ends and the time left', () => {
    follow();
    expect(title().textContent).toBe('Aguardando o pagamento');
    expect(document.querySelector('.nx-qr-code')).not.toBeNull();
    expect(document.getElementById('pix-code').value).toBe(CODE);
    expect(text()).toContain(formatDateTime(pix().expiresAt).replaceAll('\u00a0', ' '));
    expect(text()).toContain('faltam 30:00');

    vi.advanceTimersByTime(1_000);
    expect(text()).toContain('faltam 29:59');
  });

  it.each([
    ['SIMULATED', 'Demonstração: não pode ser pago.'],
    ['SANDBOX', 'Ambiente de testes: não pague este código.'],
    // O provedor foi desligado com uma cobrança em aberto: na dúvida, também não se manda pagar.
    [null, 'Ambiente de testes: não pague este código.'],
  ])('never tells anyone to pay where no money moves (%s)', (environment, warning) => {
    follow(pix(), { environment });

    expect(text()).toContain(warning);
    expect(text()).toContain('Você não precisa pagar nada');
    expect(text()).not.toMatch(/Pague (?:pelo|até)|aplicativo do seu banco/);
  });

  it('explains why another method has to wait', () => {
    follow();
    expect(text()).toContain('32 minutos no total');
  });

  it('leaves the screen when the time ends, even without an answer', () => {
    answers.payment = networkError();
    follow();
    vi.setSystemTime(new Date('2027-01-12T14:32:59Z'));
    vi.advanceTimersByTime(1_000);

    expect(title().textContent).toBe('Conferindo o pagamento');
    expect(document.querySelector('.nx-qr-code')).toBeNull();
    expect(document.getElementById('pix-code')).toBeNull();
    expect(text()).not.toContain('Pagamento confirmado');
  });

  it('keeps the focus and the field where they are when nothing changed', async () => {
    follow();
    const field = document.getElementById('pix-code');
    field.focus();
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);

    expect(asked()).toHaveLength(1);
    expect(document.getElementById('pix-code')).toBe(field);
    expect(document.activeElement).toBe(field);
  });

  it('gives the focus to the title when what held it is gone', async () => {
    follow();
    document.getElementById('pix-code').focus();
    answers.payment = closed('CONFIRMED');
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    expect(document.activeElement).toBe(title());
  });

  it('does not take the focus from who is elsewhere on the page', async () => {
    const elsewhere = document.createElement('button');
    document.body.append(elsewhere);
    follow();
    elsewhere.focus();
    answers.payment = closed('CONFIRMED');
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    expect(title().textContent).toBe('Pagamento confirmado');
    expect(document.activeElement).toBe(elsewhere);
  });

  it('shows the code as soon as the answer brings it', async () => {
    follow(pix({ pixCode: null }));
    expect(document.getElementById('pix-code')).toBeNull();
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    expect(document.getElementById('pix-code').value).toBe(CODE);
  });
});

describe('the questions', () => {
  it('are asked with a growing wait, up to a limit', async () => {
    follow();
    const waits = [];
    let last = Date.now();
    request.mockImplementation(async () => {
      waits.push(Date.now() - last);
      last = Date.now();
      return pix();
    });
    await vi.advanceTimersByTimeAsync(200_000);

    expect(waits[0]).toBe(FIRST_WAIT_MS);
    expect(waits[1]).toBe(FIRST_WAIT_MS * 1.5);
    expect(Math.max(...waits)).toBe(LONGEST_WAIT_MS);
    expect(waits).toEqual([...waits].sort((a, b) => a - b));
  });

  it('stop while the tab is hidden, and one is asked at once when it is back', async () => {
    follow();
    turnTab(true);
    await vi.advanceTimersByTimeAsync(300_000);
    expect(asked()).toHaveLength(0);

    turnTab(false);
    await settled();
    expect(asked()).toHaveLength(1);
  });

  it.each(['CONFIRMED', 'DECLINED', 'EXPIRED', 'CANCELED'])(
    'end when the charge is %s',
    async (status) => {
      follow();
      answers.payment = closed(status);
      await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
      expect(asked()).toHaveLength(1);

      await vi.advanceTimersByTimeAsync(300_000);
      turnTab(true);
      turnTab(false);
      await settled();
      expect(asked()).toHaveLength(1);
    },
  );

  it('do not go on in a tab that was hidden while one was being answered', async () => {
    follow();
    const answer = Promise.withResolvers();
    request.mockReturnValueOnce(answer.promise);
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    turnTab(true);
    answer.resolve(pix());
    await vi.advanceTimersByTimeAsync(300_000);
    expect(asked()).toHaveLength(1);
  });

  it('come close together again after the charge moves', async () => {
    follow();
    await vi.advanceTimersByTimeAsync(120_000);
    answers.payment = pix({ status: 'PROCESSING', pixCode: null });
    const before = asked().length;
    while (asked().length === before) {
      await vi.advanceTimersByTimeAsync(1_000);
    }
    expect(title().textContent).toBe('Pagamento em análise');
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    expect(asked()).toHaveLength(before + 2);
  });

  it('leave nothing running behind a charge that ended', async () => {
    follow(pix({ pixCode: null }));
    // O código chega na primeira resposta, e a tela com a contagem é desenhada de novo na seguinte.
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    answers.payment = pix({ pixCode: `${CODE} 2` });
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS * 2);
    answers.payment = closed('CONFIRMED');
    await vi.advanceTimersByTimeAsync(LONGEST_WAIT_MS);
    expect(title().textContent).toBe('Pagamento confirmado');
    expect(vi.getTimerCount()).toBe(0);
  });

  it('are given up when the tracking is stopped, even the one on its way', async () => {
    follow();
    request.mockReturnValueOnce(new Promise(() => {}));
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    const [, { signal }] = asked()[0];
    expect(signal.aborted).toBe(false);
    tracking.stop();
    expect(signal.aborted).toBe(true);
    await vi.advanceTimersByTimeAsync(300_000);
    expect(asked()).toHaveLength(1);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('end when the tracking is stopped', async () => {
    follow();
    tracking.stop();
    turnTab(true);
    turnTab(false);
    await vi.advanceTimersByTimeAsync(300_000);
    expect(request).not.toHaveBeenCalled();
  });

  it.each([
    ['fails', () => networkError()],
    ['answers something else', () => ({ id: 'x' })],
  ])('keep the charge on screen, and go on, when one %s', async (_, failure) => {
    follow();
    answers.payment = failure();
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS);
    expect(title().textContent).toBe('Aguardando o pagamento');
    expect(text()).toContain('Não foi possível atualizar agora.');

    answers.payment = pix();
    // A segunda espera é a primeira já aumentada: cabe uma pergunta, e não duas.
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS * 1.5);
    expect(asked()).toHaveLength(2);
    expect(text()).not.toContain('Não foi possível atualizar agora.');
  });

  it('end when the page left the screen', async () => {
    follow();
    leavesPage.mockReturnValue(true);
    answers.payment = networkError();
    await vi.advanceTimersByTimeAsync(300_000);
    expect(asked()).toHaveLength(1);
  });

  it('wait for the person after a session that ended, and one is asked when they are back', async () => {
    follow();
    const lost = networkError();
    lost.sessionLossAnnounced = true;
    answers.payment = lost;
    await vi.advanceTimersByTimeAsync(300_000);
    expect(asked()).toHaveLength(1);

    answers.payment = pix();
    turnTab(true);
    turnTab(false);
    await settled();
    expect(asked()).toHaveLength(2);
  });

  it('can be asked by hand, and say when nothing changed', async () => {
    follow();
    button('Verificar agora').click();
    await settled();
    expect(asked()).toHaveLength(1);
    expect(text()).toMatch(/Verificado às \d{2}:\d{2}:\d{2}: nada mudou até agora\./);
  });
});

describe('the outcome', () => {
  const PERIOD = { startsAt: NOW, endsAt: '2027-02-11T14:03:00Z' };

  it('of a confirmed payment tells until when PRO is in force, as the backend says', async () => {
    answers.subscription = { plan: 'PRO', period: PERIOD, asOf: NOW };
    follow(closed('CONFIRMED'));
    expect(title().textContent).toBe('Pagamento confirmado');
    await settled();
    expect(text()).toContain(
      `O PRO está em vigor até ${formatDateTime(PERIOD.endsAt).replaceAll('\u00a0', ' ')}.`,
    );
    expect(button('Fazer nova contratação')).toBeUndefined();
  });

  it('found while watching also tells until when, and repeats nothing already said', async () => {
    answers.subscription = { plan: 'PRO', period: PERIOD, asOf: NOW };
    const history = Promise.withResolvers();
    follow();
    answers.payment = closed('CONFIRMED');
    await vi.advanceTimersByTimeAsync(FIRST_WAIT_MS - 1);
    request.mockImplementation(async (resource) => {
      if (resource === `/payments/${ID}`) {
        return answers.payment;
      }
      return resource.startsWith('/payments') ? history.promise : answers.subscription;
    });
    await vi.advanceTimersByTimeAsync(1);
    // O título já foi anunciado. Escrito de novo, mesmo igual, seria lido outra vez.
    const announced = title().firstChild;
    expect(announced.textContent).toBe('Pagamento confirmado');

    history.resolve(answers.history);
    await settled();
    expect(text()).toContain('O PRO está em vigor até');
    expect(title().firstChild).toBe(announced);
  });

  it('stays on screen when the plan could not be read', async () => {
    answers.subscription = networkError();
    follow(closed('CONFIRMED'));
    await settled();
    expect(title().textContent).toBe('Pagamento confirmado');
  });

  it('is not read any further when the tracking is stopped', () => {
    request.mockReturnValue(new Promise(() => {}));
    follow(closed('CONFIRMED'));
    const signals = request.mock.calls.map(([, { signal }]) => signal);
    expect(signals).toHaveLength(2);
    tracking.stop();
    expect(signals.every(({ aborted }) => aborted)).toBe(true);
  });

  it('of a charge closed without money offers another purchase, and reads no plan', async () => {
    follow(closed('DECLINED'));
    await settled();
    expect(title().textContent).toBe('Pagamento recusado');
    expect(request.mock.calls.some(([resource]) => resource.startsWith('/subscription'))).toBe(
      false,
    );
    button('Fazer nova contratação').click();
    expect(onAnotherPurchase).toHaveBeenCalledOnce();
  });

  it('tells of money that arrived and bought nothing, before another purchase', async () => {
    const facts = closed('EXPIRED');
    delete facts.pixCode;
    const late = {
      reason: 'LATE_PAYMENT',
      amountCents: 4990,
      currency: 'BRL',
      detectedAt: NOW,
      outcome: null,
      treatedAt: null,
    };
    // O mais recente do histórico é outro pagamento, que não tem nada a contar.
    const newer = { ...facts, id: 'e1000000-0000-4000-8000-000000000002' };
    answers.history = {
      items: [
        { ...newer, divergences: [], reversals: [] },
        { ...facts, divergences: [late], reversals: [] },
      ],
      nextCursor: null,
    };
    follow(closed('EXPIRED'));
    await settled();
    expect(document.querySelector('.alert-warning').textContent).toContain(
      'O valor não ativou o PRO.',
    );
    expect(button('Fazer nova contratação').className).not.toContain('btn-primary');
  });

  it.each(['CREATED', 'PROCESSING'])(
    'is not announced for %s: nobody is told to pay again',
    (status) => {
      follow(pix({ status, pixCode: null, method: 'CREDIT_CARD', expiresAt: null }));
      expect(text()).toMatch(/não (pague|contrate) de novo/i);
      expect(button('Fazer nova contratação')).toBeUndefined();
      expect(button('Verificar agora')).toBeDefined();
    },
  );
});
