/**
 * Página de referência do design system (só no servidor de desenvolvimento).
 *
 * Ela desenha os componentes montados por script (paleta, avatares, estado vazio, ícones) e liga os
 * interativos (diálogo, gaveta, menu, dica, avisos, confirmação, botão ocupado), para cada um poder
 * ser revisto e testado separado das telas. Os componentes que trabalham com a API são demonstrados
 * com dados mantidos em memória (data-demos.js).
 */
import 'bootstrap/js/src/dropdown.js';
import 'bootstrap/js/src/modal.js';
import 'bootstrap/js/src/offcanvas.js';
import Tooltip from 'bootstrap/js/src/tooltip.js';
import { FolderOpen, Plus, RefreshCw, TriangleAlert } from 'lucide';
import { avatar } from '../../shared/components/avatar.js';
import { runWhileBusy } from '../../shared/components/busy-button.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { choiceField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { PAYMENT_METHOD_ICONS } from '../../shared/components/payment-method-icon.js';
import { shareBar } from '../../shared/components/share-bar.js';
import { showToast } from '../../shared/components/toast.js';
import { el, render } from '../../shared/utils/dom.js';
import { PAYMENT_METHODS } from '../../shared/utils/payments.js';
import { wireDataDemos } from './data-demos.js';

/** As escalas mostradas na paleta; cada passo tem uma classe correspondente em styleguide.css. */
const PALETTE = [
  {
    name: 'Marca e ações (azul)',
    hue: 'blue',
    steps: [50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 950],
  },
  {
    name: 'Neutros',
    hue: 'neutral',
    steps: [0, 25, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900],
  },
  { name: 'Plano PRO (violeta)', hue: 'violet', steps: [50, 200, 500, 600, 700] },
  { name: 'Ponto aceso (ciano)', hue: 'cyan', steps: [300, 400, 700] },
  { name: 'Sucesso', hue: 'green', steps: [50, 200, 600, 700] },
  { name: 'Atenção', hue: 'amber', steps: [50, 200, 500, 600, 700, 800] },
  { name: 'Avatar (rosa)', hue: 'rose', steps: [700] },
  { name: 'Erro e ações destrutivas', hue: 'red', steps: [50, 200, 600, 700, 800] },
];

const TOASTS = {
  success: { title: 'Convite revogado', message: 'O link deixou de funcionar imediatamente.' },
  info: { title: 'Lista atualizada', message: 'Mostrando os projetos ativos da organização.' },
  danger: { title: 'Não foi possível salvar', message: 'Verifique a conexão e tente novamente.' },
};

const ICONS = { plus: Plus, refresh: RefreshCw };

/** Desenha uma linha de amostras por escala de cor. */
function renderPalette() {
  const target = document.getElementById('sg-palette');
  if (!target) {
    return;
  }
  render(
    target,
    ...PALETTE.map(({ name, hue, steps }) =>
      el('div', { className: 'nx-sg-scale' }, [
        el('p', { className: 'nx-sg-scale__name', text: name }),
        ...steps.map((step) =>
          el('div', { className: 'nx-sg-swatch' }, [
            el('span', { className: `nx-sg-swatch__color nx-sg-swatch__color--${hue}-${step}` }),
            el('span', { text: `${hue}-${step}` }),
          ]),
        ),
      ]),
    ),
  );
}

/** Desenha os componentes que só existem como funções. */
function renderComponents() {
  const avatars = document.getElementById('sg-avatars');
  if (avatars) {
    render(
      avatars,
      avatar({ name: 'Ana Souza', size: 'sm' }),
      avatar({ name: 'Bruno Lima' }),
      avatar({ name: 'Ítalo Árabe', size: 'lg' }),
      avatar(),
    );
  }
  const choices = document.getElementById('sg-choices');
  if (choices) {
    const { group } = choiceField({
      idPrefix: 'sg',
      name: 'method',
      legend: 'Escolha com desenho',
      choices: [
        {
          value: 'PIX',
          label: PAYMENT_METHODS.PIX.label,
          description: 'A opção inteira é o alvo do clique.',
          iconNode: PAYMENT_METHOD_ICONS.PIX,
        },
        {
          value: 'CREDIT_CARD',
          label: PAYMENT_METHODS.CREDIT_CARD.label,
          description: 'A borda e o fundo acompanham a escolhida.',
          iconNode: PAYMENT_METHOD_ICONS.CREDIT_CARD,
        },
      ],
      selected: 'PIX',
    });
    render(choices, group);
  }
  const empty = document.getElementById('sg-empty');
  if (empty) {
    render(
      empty,
      emptyState({
        iconNode: FolderOpen,
        title: 'Nenhum projeto por aqui',
        description: 'Crie o primeiro projeto da organização para começar a distribuir tarefas.',
        actions: [
          el('button', {
            className: 'btn btn-primary',
            text: 'Criar projeto',
            attrs: { type: 'button' },
          }),
        ],
      }),
    );
  }
  document
    .getElementById('sg-attention')
    ?.prepend(icon(TriangleAlert, { className: 'nx-stats__sign' }));
  const share = document.getElementById('sg-share');
  if (share) {
    render(
      share,
      ...shareBar([
        { label: 'Concluídas', value: 18, tone: 'done' },
        { label: 'Bloqueadas', value: 2, tone: 'blocked' },
        { label: 'Em andamento', value: 5, tone: 'progress' },
        { label: 'A fazer', value: 9, tone: 'waiting' },
      ]),
    );
  }
  for (const holder of document.querySelectorAll('[data-sg-icon]')) {
    const iconNode = ICONS[/** @type {HTMLElement} */ (holder).dataset.sgIcon ?? ''];
    if (iconNode) {
      holder.prepend(icon(iconNode));
    }
  }
}

/** Liga as demonstrações interativas. */
function wireInteractions() {
  for (const trigger of document.querySelectorAll('[data-bs-toggle="tooltip"]')) {
    Tooltip.getOrCreateInstance(trigger);
  }
  for (const button of document.querySelectorAll('[data-sg-toast]')) {
    button.addEventListener('click', () => {
      const variant = /** @type {'success' | 'info' | 'danger'} */ (
        /** @type {HTMLElement} */ (button).dataset.sgToast
      );
      showToast({ variant, ...TOASTS[variant] });
    });
  }
  const result = document.getElementById('sg-confirm-result');
  document.getElementById('sg-confirm')?.addEventListener('click', async () => {
    const confirmed = await confirmAction({
      title: 'Arquivar o projeto Implantação do ERP?',
      message:
        'O projeto e as tarefas ficam somente para leitura. Você pode consultá-los quando quiser.',
      confirmLabel: 'Arquivar projeto',
      destructive: true,
    });
    if (result) {
      result.textContent = confirmed ? 'Ação confirmada.' : 'Ação cancelada.';
    }
  });
  const busy = /** @type {HTMLButtonElement | null} */ (document.getElementById('sg-busy'));
  busy?.addEventListener('click', () =>
    // Faz as vezes de uma requisição: o botão é liberado depois de um momento, para o estado poder
    // ser visto.
    runWhileBusy(busy, () => new Promise((resolve) => window.setTimeout(resolve, 1500))),
  );
}

renderPalette();
renderComponents();
wireInteractions();
wireDataDemos();
