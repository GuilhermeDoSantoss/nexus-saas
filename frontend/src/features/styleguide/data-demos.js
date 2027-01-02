/**
 * Demonstrações, na página do design system, dos componentes que trabalham com a API: um formulário
 * enviado, o estado de erro, uma lista paginada e o diálogo de uma sessão que terminou.
 *
 * Nenhuma requisição é enviada. Cada demonstração faz o papel do backend com dados guardados na
 * memória e com erros na forma que o cliente HTTP produz (ApiError). Assim os componentes rodam
 * exatamente o código que uma tela roda, e podem ser revisados e testados sem um servidor. A única
 * exceção é de propósito: depois que a sessão encerrada foi simulada, voltar à aba lê a sessão de
 * verdade, porque essa leitura é o comportamento em revisão.
 *
 * A ligação feita aqui também é a referência para uma tela: como um paginador, uma lista e o
 * controle dela se juntam, e o que um formulário fica sabendo sobre os erros da operação dele.
 */
import Offcanvas from 'bootstrap/js/src/offcanvas.js';
import { createCursorPager } from '../../shared/api/cursor-pager.js';
import { ApiError, isAnnouncedSessionLoss, networkError } from '../../shared/api/problem.js';
import { errorState } from '../../shared/components/error-state.js';
import { bindForm } from '../../shared/components/form.js';
import { paginationControl } from '../../shared/components/pagination.js';
import { watchSession } from '../../shared/components/session-recovery.js';
import { showToast } from '../../shared/components/toast.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';

/** Quanto dura uma requisição simulada: o bastante para o estado de ocupado ser visto. */
const SIMULATED_LATENCY_MS = 600;

/** A identidade sintética para a qual o diálogo da sessão é mostrado. */
const DEMO_IDENTITY = '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a';

const PROJECTS = [
  'Implantação do ERP',
  'Portal do fornecedor',
  'Migração do data center',
  'Programa de integração',
  'Auditoria de contratos',
  'Aplicativo de campo',
  'Revisão do orçamento',
  'Central de atendimento',
];

/**
 * Espera como uma requisição, e termina como uma quando é cancelada.
 *
 * @param {AbortSignal} [signal] cancela a espera
 * @returns {Promise<void>}
 */
function simulatedLatency(signal) {
  return new Promise((resolve, reject) => {
    const timer = window.setTimeout(resolve, SIMULATED_LATENCY_MS);
    signal?.addEventListener(
      'abort',
      () => {
        window.clearTimeout(timer);
        reject(signal.reason);
      },
      { once: true },
    );
  });
}

/**
 * As respostas que o backend simulado pode dar ao formulário, como o cliente HTTP as relataria. Os
 * códigos são os reais da API (docs/api/ERROR_CATALOG.md).
 *
 * @type {Record<string, () => unknown>}
 */
const SIMULATED_REFUSALS = {
  field: () =>
    new ApiError({
      status: 400,
      code: 'request.validation_failed',
      details: [{ field: 'name', code: 'Size', message: 'size must be between 1 and 150' }],
    }),
  quota: () => new ApiError({ status: 409, code: 'entitlements.quota_exceeded' }),
  unknown: () => networkError({ write: true }),
};

/**
 * Um formulário enviado: estado de ocupado, erros dos campos, erros do formulário e o resultado
 * desconhecido.
 *
 * O número de envios que chegaram ao backend simulado fica no formulário (`data-submissions`): é
 * assim que um teste de navegador vê que um segundo Enter não enviou nada.
 */
function wireForm() {
  const form = /** @type {HTMLFormElement | null} */ (document.getElementById('sg-form'));
  const result = document.getElementById('sg-form-result');
  if (!form || !result) {
    return;
  }
  let submissions = 0;
  bindForm(form, {
    validate: (values) =>
      String(values.get('name') ?? '').trim() === '' ? { name: 'Informe o nome do projeto.' } : {},
    submit: async (values) => {
      submissions += 1;
      form.dataset.submissions = String(submissions);
      result.textContent = '';
      await simulatedLatency();
      const refusal = SIMULATED_REFUSALS[String(values.get('outcome'))];
      if (refusal) {
        throw refusal();
      }
      return String(values.get('name')).trim();
    },
    onSuccess: (name) => {
      result.textContent = `Projeto “${name}” criado.`;
    },
    fieldMessages: { name: 'Use de 1 a 150 caracteres.' },
    messages: {
      'entitlements.quota_exceeded': {
        title: 'Limite de projetos do plano atingido',
        message: 'Arquive um projeto para liberar espaço, ou fale com quem administra o plano.',
      },
    },
  });
}

/** O estado de erro para os três tipos de falha que uma tela encontra. */
function renderErrorStates() {
  const examples = [
    [
      'sg-error-network',
      networkError(),
      { onRetry: () => showToast({ title: 'Tentando de novo' }) },
    ],
    [
      'sg-error-forbidden',
      new ApiError({ status: 403, code: 'authorization.permission_denied' }),
      { onRetry: () => {} },
    ],
    [
      'sg-error-unexpected',
      new ApiError({
        status: 500,
        code: 'platform.internal_error',
        correlationId: '0f8fad5b-d9cb-469f-a165-70867728950e',
      }),
      { onRetry: () => showToast({ title: 'Tentando de novo' }) },
    ],
  ];
  for (const [id, error, options] of examples) {
    const target = document.getElementById(/** @type {string} */ (id));
    if (target) {
      render(target, errorState(error, { headingLevel: 3, .../** @type {object} */ (options) }));
    }
  }
}

/**
 * Uma lista paginada por cursor sobre dados na memória.
 *
 * O cursor é opaco para o paginador, como é com a API; aqui ele nomeia a posição do primeiro item
 * da página seguinte.
 */
function wirePagedList() {
  const list = document.getElementById('sg-paged-list');
  const holder = document.getElementById('sg-pagination');
  if (!list || !holder) {
    return;
  }
  const pager = createCursorPager({
    limit: 3,
    loadPage: async ({ cursor, limit, signal }) => {
      await simulatedLatency(signal);
      const start = cursor === null ? 0 : Number(cursor);
      const end = start + limit;
      return {
        items: PROJECTS.slice(start, end),
        nextCursor: end < PROJECTS.length ? String(end) : null,
      };
    },
  });

  /** Desenha a página a que um movimento leva; um que falha deixa a lista como estava. */
  async function show(move) {
    list.setAttribute('aria-busy', 'true');
    try {
      const page = await move;
      render(
        list,
        ...page.items.map((name) => el('li', { className: 'list-group-item', text: name })),
      );
      control.update(page);
    } catch (error) {
      if (isCancellation(error)) {
        return;
      }
      control.setBusy(false);
      // Uma sessão que terminou é anunciada pela página; a lista não diz nada por cima disso.
      if (!isAnnouncedSessionLoss(error)) {
        showToast({ variant: 'danger', title: 'Não foi possível carregar a lista' });
      }
    }
    list.removeAttribute('aria-busy');
  }

  const control = paginationControl({
    label: 'Páginas da lista de projetos do exemplo',
    onPrevious: () => show(pager.previous()),
    onNext: () => show(pager.next()),
    list,
  });
  render(holder, control.element);
  show(pager.first());
}

/**
 * O aviso de uma sessão que terminou, mostrado a pedido: como diálogo a partir da página, dentro do
 * diálogo de exemplo pelo botão que ele tem, e dentro da gaveta de exemplo enquanto ela ainda abre.
 *
 * O acompanhamento só começa com a primeira simulação. Uma página que acompanha lê a sessão a cada
 * volta à aba, e esta não pode enviar nenhuma requisição até que peçam.
 */
function wireSessionNotice() {
  const result = document.getElementById('sg-session-result');
  if (!result) {
    return;
  }
  /** @type {ReturnType<typeof watchSession> | null} */
  let watcher = null;
  /** Começa a acompanhar na primeira simulação e limpa o que a anterior relatou. */
  function watching() {
    result.textContent = '';
    watcher ??= watchSession({
      identityId: DEMO_IDENTITY,
      // A página de referência fica onde está e diz aonde uma tela teria ido.
      navigate: (path) => {
        result.textContent = `A página iria para ${path}.`;
      },
    });
    return watcher;
  }
  for (const trigger of document.querySelectorAll('[data-sg-session-ended]')) {
    trigger.addEventListener('click', () => watching().announce());
  }
  for (const trigger of document.querySelectorAll('[data-sg-session-ended-on-open]')) {
    const drawer = document.querySelector(
      trigger.getAttribute('data-sg-session-ended-on-open') ?? '',
    );
    if (!drawer) {
      continue;
    }
    trigger.addEventListener('click', () => {
      // Nesta ordem, como em uma página do produto: a página já acompanha quando a gaveta começa a
      // abrir, e a resposta do que ela carrega chega antes do fim da transição.
      const page = watching();
      Offcanvas.getOrCreateInstance(drawer).show();
      page.announce();
    });
  }
}

/** Liga todas as demonstrações presentes no documento. */
export function wireDataDemos() {
  wireForm();
  renderErrorStates();
  wirePagedList();
  wireSessionNotice();
}
