/**
 * FREE e PRO lado a lado, e a contratação do PRO.
 *
 * O que precisa acertar:
 *
 * - Os números da oferta estão escritos uma vez (shared/utils/plans.js). A comparação não espera o
 *   backend, e continua na tela quando o plano em vigor não pôde ser lido: ela só deixa de dizer
 *   qual dos dois é.
 * - Todo mundo compara; só quem é Proprietário contrata. Para os outros papéis a página diz quem
 *   contrata, em vez de deixar a pessoa procurando um botão.
 * - Enquanto um período PRO está em vigor não há o que contratar: não existe renovação antecipada,
 *   e a pessoa lê quando uma nova contratação passa a ser possível.
 * - O botão leva à contratação (/checkout), que lê tudo de novo e decide o que mostrar. Esta página
 *   não sabe se há uma cobrança em aberto, nem por quais meios se pode pagar.
 */
import { checkoutAddress } from '../../shared/utils/app-routes.js';
import { formatDateTime } from '../../shared/utils/dates.js';
import { el, render } from '../../shared/utils/dom.js';
import { formatReais } from '../../shared/utils/money.js';
import { canContractPlan } from '../../shared/utils/permissions.js';
import { PLANS } from '../../shared/utils/plans.js';

/** @typedef {import('../../shared/api/subscription-api.js').Subscription} Subscription */

/** @typedef {keyof typeof PLANS} PlanCode */

/** Os planos, na ordem em que aparecem. */
const PLAN_CODES = /** @type {PlanCode[]} */ (['FREE', 'PRO']);

/**
 * O que é comparado: a pergunta, e a resposta de cada plano.
 *
 * @type {Array<{ topic: string, FREE: string, PRO: string }>}
 */
const TOPICS = [
  {
    topic: 'Projetos ativos',
    FREE: `Até ${PLANS.FREE.activeProjectLimit}`,
    PRO: `Até ${PLANS.PRO.activeProjectLimit}`,
  },
  { topic: 'Preço', FREE: 'Sem custo', PRO: formatReais(PLANS.PRO.priceInCents) },
  { topic: 'Pagamento', FREE: 'Não há', PRO: 'Único, sem renovação automática' },
  {
    topic: 'Validade',
    FREE: 'Sem prazo',
    PRO: `${PLANS.PRO.periodInDays} dias a partir da confirmação do pagamento`,
  },
  {
    topic: 'No fim do período',
    FREE: 'Não se aplica',
    PRO: 'Volta ao FREE, com projetos, dados e histórico preservados',
  },
];

/**
 * O que uma pessoa lê sobre contratar o PRO, e se ela pode fazer isso agora.
 *
 * Exportada para os testes: quem contrata, e quando há o que contratar, são regras de negócio
 * (GOV-38).
 *
 * @param {unknown} role o papel da pessoa na organização
 * @param {Subscription | null} subscription o plano em vigor, ou null enquanto não se sabe
 * @returns {{ text: string, available: boolean }} `available` diz se o caminho para a contratação
 *   aparece
 */
export function contractingOf(role, subscription) {
  if (!canContractPlan(role)) {
    return {
      text: 'Quem contrata o PRO é quem tem o papel de Proprietário nesta organização.',
      available: false,
    };
  }
  if (subscription?.period) {
    return {
      text: `O PRO está em vigor até ${formatDateTime(subscription.period.endsAt)}. Uma nova contratação só é possível depois do fim do período.`,
      available: false,
    };
  }
  return {
    text: `Pagamento único de ${formatReais(PLANS.PRO.priceInCents)}, sem renovação automática. O período de ${PLANS.PRO.periodInDays} dias começa quando o pagamento é confirmado.`,
    // Enquanto não se sabe qual plano está em vigor, não se oferece contratar outro.
    available: subscription !== null,
  };
}

/**
 * Cria a comparação.
 *
 * @param {object} options
 * @param {{ id: string, role: unknown }} options.organization a organização na tela, com o papel da
 *   pessoa nela
 * @returns {{ element: HTMLElement, showCurrent: (subscription: Subscription) => void }}
 *   `element` é o cartão, completo mesmo sem saber o plano em vigor; `showCurrent` o marca
 */
export function createPlanComparison({ organization }) {
  /** As células de cada plano, com o título primeiro, para marcar quando o plano é conhecido. */
  const cells = /** @type {Record<PlanCode, HTMLElement[]>} */ ({ FREE: [], PRO: [] });

  /** Cria uma célula de um plano e a guarda. */
  function planCell(plan, tag, options, children) {
    const cell = el(tag, options, children);
    cells[plan].push(cell);
    return cell;
  }

  /** Onde a marca do plano em vigor é escrita, no título de cada plano. */
  const marks = { FREE: el('span'), PRO: el('span') };

  const contracting = el('div', { className: 'nx-stack' });

  const offer = el('div', { className: 'card-body nx-plan-contracting' }, [
    el('h3', { className: 'nx-plan-contracting__title', text: 'Contratação do PRO' }),
    contracting,
    el('p', {
      className: 'nx-plan-contracting__note',
      text: 'O valor do PRO é o definido para a homologação do produto. Nenhum dinheiro real é cobrado nesta versão.',
    }),
  ]);

  const table = el('table', { className: 'table nx-plan-table' }, [
    el('caption', { className: 'visually-hidden', text: 'O que cada plano oferece' }),
    el('thead', {}, [
      el('tr', {}, [
        // A coluna das condições precisa de um nome para o leitor de tela; quem vê a tabela sabe o
        // que ela é pelas células.
        el('th', { attrs: { scope: 'col' } }, [
          el('span', { className: 'visually-hidden', text: 'Condição' }),
        ]),
        ...PLAN_CODES.map((plan) =>
          planCell(plan, 'th', { attrs: { scope: 'col' } }, [
            el('span', { className: 'nx-plan-table__heading' }, [
              el('span', {
                className: `nx-plan-table__name nx-plan-table__name--${plan.toLowerCase()}`,
                text: plan,
              }),
              marks[plan],
            ]),
          ]),
        ),
      ]),
    ]),
    el(
      'tbody',
      {},
      TOPICS.map((row) =>
        el('tr', {}, [
          el('th', { text: row.topic, attrs: { scope: 'row' } }),
          ...PLAN_CODES.map((plan) => planCell(plan, 'td', { text: row[plan] })),
        ]),
      ),
    ),
  ]);

  /** @param {Subscription | null} subscription o plano em vigor, ou null enquanto não se sabe */
  function show(subscription) {
    for (const plan of PLAN_CODES) {
      const inForce = plan === subscription?.plan;
      render(
        marks[plan],
        inForce &&
          el('span', {
            className: `badge nx-badge nx-badge--${plan === 'PRO' ? 'pro' : 'primary'}`,
            text: 'Em vigor',
          }),
      );
      for (const cell of cells[plan]) {
        cell.classList.toggle('nx-plan-table__current', inForce);
      }
    }
    const { text, available } = contractingOf(organization.role, subscription);
    // O pé do cartão só tem a cor do PRO quando é um convite a contratar: sem o botão, é uma nota.
    offer.classList.toggle('nx-pro-surface', available);
    render(
      contracting,
      el('p', { className: 'mb-0', text }),
      available &&
        el('div', {}, [
          el('a', {
            className: 'btn nx-btn-on-pro btn-lg',
            text: 'Contratar o PRO',
            attrs: { href: checkoutAddress(organization.id) },
          }),
        ]),
    );
  }
  show(null);

  return {
    element: el(
      'section',
      // Fora da região da página que anuncia o que chega, como as partes que carregam: marcar o
      // plano em vigor não pode fazer o leitor de tela ler a comparação inteira.
      { className: 'card', attrs: { 'aria-labelledby': 'comparison-title', 'aria-live': 'off' } },
      [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'FREE e PRO',
            attrs: { id: 'comparison-title' },
          }),
          el('p', {
            className: 'text-secondary mb-0',
            text: 'A diferença é o número de projetos ativos: os recursos são os mesmos nos dois planos.',
          }),
        ]),
        table,
        offer,
      ],
    ),
    showCurrent: show,
  };
}
