/**
 * Demonstrations, on the design system page, of the components that work with the API: a form
 * that is submitted, the error state, a paginated list and the dialog of an ended session.
 *
 * No request is sent. Each demonstration stands in for the backend with data kept in memory and
 * with errors built in the shape the HTTP client produces (ApiError), so the components run
 * exactly the code a screen runs and can be reviewed and tested without a server. The one
 * exception is deliberate: once the ended session was simulated, coming back to the tab reads the
 * real session, because that reading is the behaviour under review.
 *
 * The wiring here is also the reference for a screen: how a pager, a list and its control are put
 * together, and what a form is told about the errors of its operation.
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

/** How long a simulated request takes: enough for the busy state to be seen. */
const SIMULATED_LATENCY_MS = 600;

/** Synthetic identity the session dialog is shown for. */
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
 * Waits like a request does, and ends like one when it is cancelled.
 *
 * @param {AbortSignal} [signal] cancels the wait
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
 * The answers the simulated backend can give to the form, as the HTTP client would report them.
 * The codes are the real ones of the API (docs/api/ERROR_CATALOG.md).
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
 * A form that is submitted: busy state, field errors, form errors and the unknown outcome.
 *
 * The number of submissions that reached the simulated backend is kept on the form
 * (`data-submissions`): it is how a browser test sees that a second Enter sent nothing.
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

/** The error state for the three kinds of failure a screen meets. */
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
 * A list paginated by cursor over data in memory.
 *
 * The cursor is opaque for the pager, as it is with the API; here it names the position of the
 * first item of the next page.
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

  /** Draws the page a move leads to; a move that fails leaves the list as it was. */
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
      // A session that ended is announced by the page; the list says nothing on top of it.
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
 * The notice of a session that ended, shown on request: as a dialog from the page, inside the
 * example dialog from the button that dialog has, and inside the example drawer while it is
 * still opening.
 *
 * The watcher only starts with the first simulation. A page that watches reads the session on
 * every return to the tab, and this page must send no request until asked to.
 */
function wireSessionNotice() {
  const result = document.getElementById('sg-session-result');
  if (!result) {
    return;
  }
  /** @type {ReturnType<typeof watchSession> | null} */
  let watcher = null;
  /** Starts watching on the first simulation and clears what the previous one reported. */
  function watching() {
    result.textContent = '';
    watcher ??= watchSession({
      identityId: DEMO_IDENTITY,
      // The reference page stays where it is and says where a screen would have gone.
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
      // In this order, as on a product page: the page is watching when the drawer starts to
      // open, and the answer of what the drawer loads arrives before its transition ends.
      const page = watching();
      Offcanvas.getOrCreateInstance(drawer).show();
      page.announce();
    });
  }
}

/** Wires every demonstration present in the document. */
export function wireDataDemos() {
  wireForm();
  renderErrorStates();
  wirePagedList();
  wireSessionNotice();
}
