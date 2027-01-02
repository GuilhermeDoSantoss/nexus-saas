/**
 * O acompanhamento de uma cobrança, da criação ao desfecho.
 *
 * A página pergunta à API de tempos em tempos e mostra o que ela responde. Regras que importam ao
 * mudar isto:
 *
 * - "Pago" só aparece quando a API disse `CONFIRMED`. Nem o relógio, nem o botão de copiar, nem a
 *   volta de outro aplicativo mudam a situação.
 * - Uma cobrança em análise não é uma recusa, e uma sem resposta não é uma cobrança que não existe.
 *   Nos dois casos a tela diz que não se deve pagar de novo.
 * - O fim do prazo de um Pix não encerra a cobrança: quem pagou no último minuto ainda pode estar
 *   certo. O QR Code sai da tela, para ninguém pagar depois, e a situação fica "conferindo" até o
 *   backend perguntar ao provedor.
 * - Só se pergunta com a página à vista, e com espera crescente. Uma aba esquecida não faz
 *   requisição nenhuma; voltar a ela pergunta na hora.
 * - A tela só é redesenhada quando algo mudou. A cada pergunta, o foco, a seleção do código e o que
 *   o leitor de tela estava lendo continuam onde estavam.
 * - Sair da página não cancela nada, e o PagBank não documenta como cancelar um Pix ainda não pago: a
 *   tela explica a espera em vez de oferecer um botão que não teria efeito.
 */
import { BadgeCheck, CircleX, Clock, Hourglass, QrCode, TriangleAlert } from 'lucide';
import {
  isPayment,
  isPaymentPage,
  listPayments,
  readPayment,
} from '../../shared/api/payments-api.js';
import { isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { isSubscription, readSubscription } from '../../shared/api/subscription-api.js';
import { runWhileBusy } from '../../shared/components/busy-button.js';
import { copyField } from '../../shared/components/copy-field.js';
import { detailItem } from '../../shared/components/detail-list.js';
import { icon } from '../../shared/components/icon.js';
import { planAddress, projectsAddress } from '../../shared/utils/app-routes.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { dateElement, formatDateTime } from '../../shared/utils/dates.js';
import { el, render } from '../../shared/utils/dom.js';
import { formatReais } from '../../shared/utils/money.js';
import { describePayment, isOpenPayment, PAYMENT_METHODS } from '../../shared/utils/payments.js';
import { qrCode } from './pix-qr-code.js';

/** @typedef {import('../../shared/api/payments-api.js').Payment} Payment */

/** A primeira espera entre duas perguntas, e a maior a que ela chega. */
export const FIRST_WAIT_MS = 5_000;
export const LONGEST_WAIT_MS = 30_000;

/** Quanto cada espera cresce em relação à anterior. */
const WAIT_GROWTH = 1.5;

const TIME_OF_DAY = new Intl.DateTimeFormat('pt-BR', { timeStyle: 'medium' });

/**
 * O que a tela mostra de um pagamento. É a situação da API, com um caso a mais: o Pix cujo prazo
 * terminou e que o backend ainda não encerrou.
 *
 * @typedef {import('../../shared/utils/payments.js').PaymentStatusCode | 'CHECKING'} Phase
 */

/**
 * Em que ponto um pagamento está.
 *
 * Exportada para os testes: quando um código deixa de ser mostrado é regra de negócio.
 *
 * @param {Payment} payment
 * @param {Date} now a hora do servidor
 * @returns {Phase}
 */
export function phaseOf({ status, expiresAt }, now) {
  const overdue =
    status === 'AWAITING_PAYMENT' && expiresAt !== null && now.getTime() >= Date.parse(expiresAt);
  return overdue ? 'CHECKING' : status;
}

/**
 * Quanto falta, em minutos e segundos.
 *
 * @param {number} milliseconds
 * @returns {string} por exemplo "29:05"; "0:00" quando não falta nada
 */
export function formatTimeLeft(milliseconds) {
  const seconds = Math.max(0, Math.ceil(milliseconds / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}

/**
 * O título, o desenho e a explicação de cada ponto.
 *
 * Nenhum deles manda pagar: os ambientes em que esta versão vende são o provedor simulado e o de
 * testes do PagBank (`ENVIRONMENTS`, em payments-api.js), e neles quem define o resultado é o
 * provedor. O texto de uma cobrança de verdade é escrito junto com a autorização para cobrar.
 *
 * @type {Record<Phase, { title: string, glyph: import('lucide').IconNode, tone: string,
 *   text: (payment: Payment) => string }>}
 */
const PHASES = {
  CREATED: {
    title: 'Contratação registrada, sem resposta do provedor',
    glyph: TriangleAlert,
    tone: 'warning',
    text: ({ method }) =>
      method === 'PIX'
        ? 'Ainda não sabemos se a cobrança foi criada. Não contrate de novo: a consulta ao provedor continua, e o resultado aparece aqui. Se nenhuma cobrança for encontrada, a contratação é liberada em cerca de 32 minutos.'
        : 'Ainda não sabemos se o cartão foi cobrado. Não contrate de novo: a consulta ao provedor continua, e o resultado aparece aqui. Se ela não esclarecer, a equipe que opera o Nexus precisa conferir a cobrança.',
  },
  AWAITING_PAYMENT: {
    title: 'Aguardando o pagamento',
    glyph: QrCode,
    tone: 'primary',
    text: ({ pixCode }) =>
      pixCode === null
        ? 'O provedor ainda espera o pagamento. Esta página se atualiza sozinha.'
        : 'Você não precisa pagar nada: neste ambiente, quem define o resultado é o provedor de testes. Esta página se atualiza sozinha.',
  },
  CHECKING: {
    title: 'Conferindo o pagamento',
    glyph: Hourglass,
    tone: 'warning',
    text: () =>
      'O prazo deste Pix terminou, e o código não deve mais ser pago. Se você já pagou, aguarde: estamos conferindo com o provedor, o que leva cerca de 2 minutos.',
  },
  PROCESSING: {
    title: 'Pagamento em análise',
    glyph: Hourglass,
    tone: 'warning',
    text: () =>
      'O provedor está analisando o pagamento. Isso não é uma recusa: não pague de novo. Você pode sair desta página, e o resultado fica em Plano e consumo.',
  },
  CONFIRMED: {
    title: 'Pagamento confirmado',
    glyph: BadgeCheck,
    tone: 'success',
    text: () => 'Veja o período contratado em Plano e consumo.',
  },
  DECLINED: {
    title: 'Pagamento recusado',
    glyph: CircleX,
    tone: 'danger',
    text: () =>
      'O pagamento não foi aprovado, e o PRO não foi contratado. Confira os dados, tente outro cartão ou escolha outro meio.',
  },
  EXPIRED: {
    title: 'O prazo do Pix terminou',
    glyph: Clock,
    tone: 'neutral',
    text: () =>
      'Nenhum pagamento foi confirmado dentro do prazo, e o PRO não foi contratado. Se você chegou a pagar, não pague de novo: um valor que chega depois do prazo fica registrado em Plano e consumo.',
  },
  CANCELED: {
    title: 'Cobrança encerrada',
    glyph: CircleX,
    tone: 'neutral',
    text: () =>
      'O provedor encerrou esta cobrança sem pagamento, e o PRO não foi contratado. Antes de tentar de novo, confira o CPF ou o CNPJ informado: o provedor pode não o ter aceitado.',
  },
};

/** Por que outro meio precisa esperar. Dito só enquanto há um código que pode ser pago. */
function changeOfMethodNote() {
  return el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'change-title' } }, [
    el('h3', {
      className: 'nx-note__title',
      text: 'Quer pagar de outra forma?',
      attrs: { id: 'change-title' },
    }),
    el('p', {
      className: 'nx-note__text',
      text: 'O Nexus não tem como cancelar um Pix já emitido, e com duas cobranças abertas você poderia pagar as duas. Por isso outro meio só é liberado depois que este Pix vence e o provedor confirma que ele não foi pago: cerca de 2 minutos depois do prazo, ou 32 minutos no total.',
    }),
  ]);
}

/**
 * Cria o acompanhamento.
 *
 * @param {object} options
 * @param {Payment} options.payment a cobrança, como a API a respondeu
 * @param {string} options.organizationId a organização na tela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} options.scope por
 *   onde vão as requisições
 * @param {'SIMULATED' | 'SANDBOX' | null} options.environment onde a compra acontece
 * @param {{ now: () => Date }} options.clock a hora do servidor
 * @param {(error: unknown) => boolean} options.leavesPage se um erro tira a página da tela
 *   (organization-page-host.js)
 * @param {() => void} options.onAnotherPurchase a pessoa quer contratar de novo, depois de uma
 *   cobrança encerrada sem pagamento
 * @returns {{ element: HTMLElement, start: () => void, stop: () => void, focus: () => void }}
 *   `start` desenha e começa a perguntar, `stop` encerra tudo o que está em andamento, e `focus`
 *   leva o foco ao título, para quem acabou de contratar saber onde está
 */
export function createPaymentTracking({
  payment: first,
  organizationId,
  scope,
  environment,
  clock,
  leavesPage,
  onAnotherPurchase,
}) {
  let payment = first;
  let wait = FIRST_WAIT_MS;
  /** @type {ReturnType<typeof setTimeout> | undefined} */
  let nextQuestion;
  /** @type {ReturnType<typeof setInterval> | undefined} */
  let ticking;
  const questions = createLatestOnly();
  const settling = createLatestOnly();

  /** O que se soube depois do desfecho: até quando o PRO vale, e dinheiro que não o comprou. */
  let outcome = /** @type {{ endsAt: string | null, notes: string[] }} */ ({
    endsAt: null,
    notes: [],
  });

  const glyph = el('span', { className: 'nx-tracking__icon', attrs: { 'aria-hidden': 'true' } });
  const title = el('h2', {
    className: 'nx-tracking__title',
    attrs: { id: 'tracking-title', tabindex: '-1' },
  });
  const text = el('p', { className: 'nx-tracking__text' });
  const timeLeft = el('span', { className: 'nx-tracking__clock' });
  const details = el('div', { className: 'nx-stack' });
  // O resultado de cada verificação, e a falha de uma: dito aqui, sem redesenhar nada.
  const lastQuestion = el('p', {
    className: 'nx-tracking__answer form-text mb-0',
    attrs: { role: 'status' },
  });

  const element = el(
    'section',
    { className: 'card', attrs: { 'aria-labelledby': 'tracking-title' } },
    [
      el('div', { className: 'card-body nx-stack' }, [
        // Anunciado quando muda, e só o que mudou de verdade é escrito aqui: a contagem do prazo,
        // que muda a cada segundo, fica fora.
        el('div', { className: 'nx-tracking__lead', attrs: { role: 'status' } }, [
          glyph,
          el('div', {}, [title, text]),
        ]),
        details,
        lastQuestion,
      ]),
    ],
  );

  const phase = () => phaseOf(payment, clock.now());

  /** O código do Pix: o desenho, o texto para copiar e o prazo. */
  function pixToPay(/** @type {string} */ code) {
    const simulated = environment === 'SIMULATED';
    const copy = copyField({
      id: 'pix-code',
      label: 'Pix Copia e Cola',
      value: code,
      copyText: 'Copiar código',
      copiedText: 'Código copiado',
      copiedMessage: simulated
        ? 'Código copiado. Ele é de demonstração e não pode ser pago.'
        : 'Código copiado. Ele é de testes: não o use no aplicativo do seu banco.',
      failedMessage:
        'Não foi possível copiar automaticamente. O código está selecionado: copie com Ctrl+C ou pelo menu do aparelho.',
    });
    const until = dateElement(payment.expiresAt, { withTime: true });
    return el('div', { className: 'nx-pix' }, [
      el('figure', { className: 'nx-pix__figure' }, [
        qrCode(code, {
          label: simulated ? 'QR Code de demonstração, sem valor' : 'QR Code do Pix de testes',
        }),
        el('figcaption', {
          className: 'form-text',
          text: simulated
            ? 'Demonstração: não pode ser pago.'
            : 'Ambiente de testes: não pague este código.',
        }),
      ]),
      el('div', { className: 'nx-stack nx-stack--sm' }, [
        copy.element,
        until &&
          el('p', { className: 'mb-0' }, [
            'Válido até ',
            until,
            // Para quem vê a tela. Quem a ouve tem o horário, que não muda a cada segundo.
            el('span', { attrs: { 'aria-hidden': 'true' } }, [' (faltam ', timeLeft, ')']),
            '.',
          ]),
      ]),
    ]);
  }

  /** O que foi contratado. */
  function facts() {
    return el('dl', { className: 'nx-detail-list' }, [
      detailItem('Plano', `PRO por ${payment.periodDays} dias`),
      detailItem('Valor', formatReais(payment.amountCents)),
      detailItem('Meio de pagamento', PAYMENT_METHODS[payment.method].label),
      detailItem('Contratado em', formatDateTime(payment.createdAt) ?? ''),
      detailItem('Código da cobrança', el('span', { className: 'nx-code', text: payment.id })),
    ]);
  }

  /** O botão que pergunta agora, sem esperar a próxima vez. */
  function checkButton() {
    const button = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-secondary',
        text: 'Verificar agora',
        attrs: { type: 'button' },
      })
    );
    button.addEventListener('click', () => {
      void runWhileBusy(button, async () => {
        wait = FIRST_WAIT_MS;
        if (await ask()) {
          lastQuestion.textContent = `Verificado às ${TIME_OF_DAY.format(clock.now())}: nada mudou até agora.`;
        }
      });
    });
    return button;
  }

  const link = (className, label, href) => el('a', { className, text: label, attrs: { href } });

  /** As saídas de cada ponto. */
  function actions() {
    if (isOpenPayment(payment)) {
      return [
        checkButton(),
        link('btn btn-link', 'Voltar a Plano e consumo', planAddress(organizationId)),
      ];
    }
    if (payment.status === 'CONFIRMED') {
      return [
        link('btn btn-primary', 'Ver plano e consumo', planAddress(organizationId)),
        link('btn btn-secondary', 'Ir para projetos', projectsAddress(organizationId)),
      ];
    }
    const again = el('button', {
      className: outcome.notes.length > 0 ? 'btn btn-secondary' : 'btn btn-primary',
      text: 'Fazer nova contratação',
      attrs: { type: 'button' },
    });
    again.addEventListener('click', onAnotherPurchase);
    const plan = link('btn btn-link', 'Voltar a Plano e consumo', planAddress(organizationId));
    return [again, plan];
  }

  /** O dinheiro que se moveu sem comprar o período, dito antes de qualquer nova compra. */
  function moneyNotes() {
    return (
      outcome.notes.length > 0 &&
      el('div', { className: 'alert alert-warning nx-alert' }, [
        icon(TriangleAlert, { className: 'nx-alert__icon' }),
        el(
          'div',
          { className: 'nx-alert__content' },
          outcome.notes.map((note) => el('p', { text: note })),
        ),
      ])
    );
  }

  /** O ponto que está desenhado, para reconhecer quando ele muda. */
  let drawn = /** @type {Phase | null} */ (null);

  /** Escreve um texto só quando ele muda: reescrever o mesmo faria o leitor de tela repeti-lo. */
  function write(node, value) {
    if (node.textContent !== value) {
      node.textContent = value;
    }
  }

  function draw() {
    drawn = phase();
    const shown = PHASES[drawn];
    element.dataset.phase = drawn;
    glyph.className = `nx-tracking__icon nx-tracking__icon--${shown.tone}`;
    render(glyph, icon(shown.glyph));
    write(title, shown.title);
    write(
      text,
      outcome.endsAt === null
        ? shown.text(payment)
        : `O PRO está em vigor até ${formatDateTime(outcome.endsAt)}.`,
    );
    lastQuestion.textContent = '';
    const heldFocus = details.contains(document.activeElement);
    const payable = drawn === 'AWAITING_PAYMENT' && payment.pixCode !== null;
    render(
      details,
      payable && pixToPay(/** @type {string} */ (payment.pixCode)),
      moneyNotes(),
      facts(),
      el('div', { className: 'nx-form-actions' }, actions()),
      payable && changeOfMethodNote(),
    );
    if (heldFocus) {
      // O controle que tinha o foco saiu com o desenho anterior.
      title.focus({ preventScroll: true });
    }
    clearInterval(ticking);
    if (payable && payment.expiresAt !== null) {
      tick();
      ticking = setInterval(tick, 1000);
    }
  }

  /** Atualiza a contagem e, no fim do prazo, retira o código da tela. */
  function tick() {
    timeLeft.textContent = formatTimeLeft(
      Date.parse(/** @type {string} */ (payment.expiresAt)) - clock.now().getTime(),
    );
    if (phase() !== drawn) {
      draw();
    }
  }

  /**
   * Depois do desfecho, lê o que a situação sozinha não diz: até quando o PRO vale, ou se chegou
   * dinheiro que não o comprou. É um acréscimo: se não puder ser lido, o desfecho continua na tela.
   */
  async function settle() {
    try {
      outcome = await settling.run(async (signal) => {
        const [history, subscription] = await Promise.all([
          listPayments(scope, { signal }),
          // Só um pagamento confirmado comprou um período.
          payment.status === 'CONFIRMED' ? readSubscription(scope, { signal }) : null,
        ]);
        const entry = isPaymentPage(history)
          ? history.items.find(({ id }) => id === payment.id)
          : undefined;
        return {
          endsAt: isSubscription(subscription) ? (subscription.period?.endsAt ?? null) : null,
          notes: entry ? describePayment(entry).notes : [],
        };
      });
    } catch {
      return;
    }
    if (outcome.endsAt !== null || outcome.notes.length > 0) {
      draw();
    }
  }

  /**
   * Pergunta à API e mostra a resposta, se ela mudou algo.
   *
   * @returns {Promise<boolean>} true quando a resposta chegou e nada mudou
   */
  async function ask() {
    clearTimeout(nextQuestion);
    try {
      const answer = await questions.run((signal) => readPayment(scope, payment.id, { signal }));
      if (!isPayment(answer)) {
        throw new TypeError('Unexpected payment');
      }
      const before = drawn;
      const codeBefore = payment.pixCode;
      payment = answer;
      const changed = phase() !== before || payment.pixCode !== codeBefore;
      if (changed) {
        wait = FIRST_WAIT_MS;
        draw();
      } else {
        lastQuestion.textContent = '';
      }
      if (!isOpenPayment(payment)) {
        void settle();
      }
      schedule();
      return !changed;
    } catch (error) {
      if (isCancellation(error)) {
        return false;
      }
      if (leavesPage(error)) {
        stop();
        return false;
      }
      if (isAnnouncedSessionLoss(error)) {
        // A página já está dizendo que a sessão terminou, e perguntar de novo só repetiria. Quem
        // entra de novo em outra aba volta para esta, e a volta pergunta na hora.
        return false;
      }
      lastQuestion.textContent =
        'Não foi possível atualizar agora. A cobrança continua como está, e uma nova tentativa é feita em instantes.';
      schedule();
      return false;
    }
  }

  /** Marca a próxima pergunta, se ainda há o que perguntar e alguém olhando. */
  function schedule() {
    clearTimeout(nextQuestion);
    if (!isOpenPayment(payment) || document.hidden) {
      return;
    }
    nextQuestion = setTimeout(() => void ask(), wait);
    wait = Math.min(wait * WAIT_GROWTH, LONGEST_WAIT_MS);
  }

  function onVisibilityChange() {
    if (document.hidden) {
      clearTimeout(nextQuestion);
    } else if (isOpenPayment(payment)) {
      wait = FIRST_WAIT_MS;
      void ask();
    }
  }

  function stop() {
    clearTimeout(nextQuestion);
    clearInterval(ticking);
    questions.cancel();
    settling.cancel();
    document.removeEventListener('visibilitychange', onVisibilityChange);
  }

  return {
    element,
    start() {
      document.addEventListener('visibilitychange', onVisibilityChange);
      draw();
      if (isOpenPayment(payment)) {
        schedule();
      } else {
        void settle();
      }
    },
    stop,
    focus: () => title.focus(),
  };
}
