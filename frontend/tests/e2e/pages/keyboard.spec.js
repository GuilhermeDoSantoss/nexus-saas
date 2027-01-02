/**
 * As páginas internas só com o teclado: o atalho para o conteúdo vem primeiro, toda parada mostra o
 * indicador de foco, nenhum controle fica fora do percurso, e um diálogo que ainda está abrindo
 * mantém as teclas longe da página atrás dele. As respostas do backend são simuladas
 * (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import {
  AURORA,
  INVITATION_TOKEN,
  LUME,
  VERTICE,
  answerSession,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { simulateAudit } from '../support/audit.js';
import { CARD_PUBLIC_KEY, simulateCardLibrary } from '../support/card-library.js';
import { focusIndicator, rememberRestingStyles, stopsNeverFocused } from '../support/focus.js';
import { simulateOverview } from '../support/overview.js';
import { payment, simulateCheckout } from '../support/payments.js';
import { simulatePeople } from '../support/people.js';
import { simulatePlan } from '../support/plan.js';
import { simulateSettings } from '../support/settings.js';
import { PORTAL_ID, simulateWorkspace } from '../support/workspace.js';

const INVITATION = `/invitation#token=${INVITATION_TOKEN}`;
const PROJECT = `/project?organization=${AURORA.id}&project=${PORTAL_ID}`;

/** A sessão e os projetos simulados das páginas de projetos. */
async function withProjects(page) {
  await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
  return simulateWorkspace(page, AURORA.id);
}

/** Os participantes do projeto, desenhados com os nomes. */
const participants = (page) =>
  page.getByRole('list', { name: 'Participantes do projeto' }).getByRole('listitem');

/**
 * A página do projeto com todas as partes desenhadas, incluindo o filtro das tarefas: um controle
 * criado depois do registro dos estilos em repouso não tem registro.
 */
const projectDrawn = (page) =>
  page
    .getByRole('main')
    .filter({ has: participants(page).nth(2) })
    .filter({ hasText: 'Testar o protótipo antigo' })
    .filter({ has: page.locator('option', { hasText: 'Davi Rocha' }) })
    .filter({ hasNot: page.locator('.placeholder-glow') });

/** Quantas vezes Tab é pressionado no percurso de uma página que não diz de quantas precisa. */
const DEFAULT_PRESSES = 20;

/**
 * As páginas, como cada uma é preparada e o que diz que ela está pronta. O percurso pressiona Tab
 * mais vezes do que a página tem paradas (`presses`, para uma página com mais delas do que o
 * padrão), e a última verificação prova que ele chegou a todas.
 */
const PAGES = [
  {
    name: 'organizations',
    path: '/organizations',
    prepare: (page) => signedInWith(page),
    ready: (page) => page.getByRole('list', { name: 'Suas organizações' }),
  },
  {
    name: 'new organization',
    path: '/new-organization',
    prepare: (page) => signedInWith(page),
    ready: (page) => page.getByLabel('Nome da organização'),
  },
  {
    name: 'organization',
    path: `/overview?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateOverview(page, AURORA);
    },
    // Todas as partes desenhadas: um controle criado depois do registro dos estilos em repouso não
    // tem registro.
    ready: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('region', { name: 'Andamento das tarefas' }) })
        .filter({ has: page.getByRole('meter') })
        .filter({ hasText: 'arquivou um projeto' }),
  },
  {
    name: 'members',
    path: `/members?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulatePeople(page, AURORA.id);
    },
    // As duas listas desenhadas: um controle criado depois do registro dos estilos em repouso não
    // tem registro.
    ready: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('list', { name: 'Membros ativos' }) })
        .filter({ has: page.getByRole('list', { name: 'Convites' }) }),
    // Dois botões por membro e um por convite pendente, além do cabeçalho e do filtro.
    presses: 45,
  },
  {
    name: 'projects',
    path: `/projects?organization=${AURORA.id}`,
    prepare: withProjects,
    // A lista e o consumo desenhados: os dois chegam depois da página.
    ready: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('list', { name: 'Projetos' }) })
        .filter({ has: page.getByRole('meter') }),
  },
  {
    name: 'plan',
    path: `/plan?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulatePlan(page, AURORA.id);
    },
    ready: (page) => page.getByRole('meter'),
  },
  {
    // A compra com os campos do cartão, que é o formulário mais longo da página.
    name: 'checkout',
    path: `/checkout?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateCardLibrary(page);
      await simulateCheckout(page, AURORA.id, {
        options: {
          environment: 'SANDBOX',
          methods: [{ method: 'CREDIT_CARD', cardPublicKey: CARD_PUBLIC_KEY }],
        },
      });
    },
    ready: (page) => page.getByLabel('Nome impresso no cartão'),
  },
  {
    name: 'checkout with a Pix to pay',
    path: `/checkout?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateCheckout(page, AURORA.id, { payments: [payment()] });
    },
    ready: (page) => page.getByLabel('Pix Copia e Cola'),
  },
  {
    name: 'audit',
    path: `/audit?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateAudit(page, AURORA);
    },
    ready: (page) => page.getByRole('list', { name: 'Eventos da organização' }),
    // Os filtros, com as partes de duas datas e os calendários delas, e até dois links por evento.
    presses: 50,
  },
  {
    name: 'settings',
    path: `/settings?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateSettings(page, AURORA);
    },
    ready: (page) => page.getByRole('button', { name: 'Alterar nome' }),
  },
  {
    name: 'project with the board of tasks',
    path: `${PROJECT}&view=board`,
    prepare: withProjects,
    ready: projectDrawn,
    // Dois botões por tarefa, cada coluna e o próprio quadro, além do cabeçalho, dos filtros e dos
    // participantes.
    presses: 50,
  },
  {
    name: 'project with the list of tasks',
    path: `${PROJECT}&view=list`,
    prepare: withProjects,
    ready: projectDrawn,
    presses: 50,
  },
  {
    name: 'invitation',
    path: INVITATION,
    prepare: (page) => signedInWith(page),
    ready: (page) => page.getByRole('button', { name: 'Aceitar convite' }),
  },
  {
    name: 'invitation of a visitor',
    path: INVITATION,
    prepare: (page) => answerSession(page, signedOut()),
    ready: (page) => page.getByRole('link', { name: 'Entrar em nova aba' }),
  },
  // As páginas de uma recusa: estáticas, e por isso prontas assim que abrem.
  ...[
    ['not found', '/not-found', 'Ir para o início'],
    ['sign-in failed', '/sign-in-failed', 'Entrar novamente'],
    // Sem o atalho para o conteúdo, de propósito: o fragmento dele tomaria o lugar do que está no
    // endereço que a pessoa abria, que pode ser um convite.
    ['unavailable', '/unavailable', 'Ir para o início', false],
  ].map(([name, path, wayOut, skipLink]) => ({
    name,
    path,
    prepare: async () => {},
    ready: (page) => page.getByRole('link', { name: wayOut }),
    skipLink,
  })),
];

test.describe('internal pages with the keyboard', () => {
  test.skip(({ isMobile }) => isMobile, 'Keyboard navigation is exercised in the desktop project.');

  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  for (const entry of PAGES) {
    const { name, path, prepare, ready, presses = DEFAULT_PRESSES, skipLink = true } = entry;

    test(`${name}: every keyboard stop shows a focus indicator`, async ({ page }) => {
      await prepare(page);
      await page.goto(path);
      await expect(ready(page)).toBeVisible();
      await rememberRestingStyles(page);
      const withoutIndicator = [];

      // Mais vezes do que a página tem paradas.
      for (let press = 0; press < presses; press += 1) {
        await page.keyboard.press('Tab');
        const focused = await focusIndicator(page);
        if (focused && !focused.visible) {
          withoutIndicator.push(focused.name);
        }
      }

      expect(withoutIndicator).toEqual([]);
      expect(await stopsNeverFocused(page)).toEqual([]);
    });

    if (!skipLink) {
      continue;
    }

    test(`${name}: the skip link is the first stop and leads to the content`, async ({ page }) => {
      await prepare(page);
      await page.goto(path);
      await expect(ready(page)).toBeVisible();

      await page.keyboard.press('Tab');
      const skip = page.getByRole('link', { name: 'Ir para o conteúdo' });
      await expect(skip).toBeFocused();
      await expect(skip).toBeInViewport();

      await page.keyboard.press('Enter');
      await expect(page.locator('main')).toBeFocused();
      if (path === INVITATION) {
        // O fragmento deste endereço é o convite: seguir o atalho como um link o trocaria por
        // `#main`, e recarregar a página não encontraria mais convite nenhum.
        await expect(page).toHaveURL(INVITATION);
        await page.reload();
        await expect(ready(page)).toBeVisible();
      }
    });
  }

  test('the ring of an organization of the list surrounds the whole entry', async ({ page }) => {
    await signedInWith(page);
    await page.goto('/organizations');
    const entry = page.getByRole('listitem').filter({ hasText: LUME.name });
    const link = entry.getByRole('link', { name: LUME.name });
    await expect(link).toBeVisible();

    // Alcançado pelo teclado, para o navegador tratar o foco como visível.
    await page.getByRole('main').getByRole('link', { name: 'Nova organização' }).focus();
    await page.keyboard.press('Tab');
    await page.keyboard.press('Tab');
    await expect(link).toBeFocused();

    const ring = await link.evaluate((node) => {
      const after = getComputedStyle(node, '::after');
      const item = node.closest('li').getBoundingClientRect();
      // O pseudoelemento preenche o item por dentro da borda: um pixel a menos de cada lado, e uma
      // fração de pixel de arredondamento em uma altura que não é um número inteiro.
      const fills = (size, of) => of - Number.parseFloat(size) < 3 && Number.parseFloat(size) <= of;
      return {
        style: after.outlineStyle,
        width: Number.parseFloat(after.outlineWidth),
        covers: fills(after.width, item.width) && fills(after.height, item.height),
        own: getComputedStyle(node).outlineStyle,
      };
    });
    expect(ring).toEqual({ style: 'solid', width: 2, covers: true, own: 'none' });
  });

  // O Bootstrap só prende o foco quando o diálogo termina de abrir (cerca de 450 ms). Até lá o
  // fundo mantém o mouse longe da página, e src/shared/components/modal-opening.js faz o mesmo com
  // Tab. Sem ele, as três teclas abaixo abrem um segundo diálogo sobre o primeiro.
  test.describe('while a dialog is still opening', () => {
    test('a dialog with content keeps Tab and Enter away from the page behind it', async ({
      page,
    }) => {
      const workspace = await withProjects(page);
      await page.goto(PROJECT);
      await expect(participants(page)).toHaveCount(3);

      // O controle logo depois deste na página é "Sair do projeto".
      await page.getByRole('button', { name: 'Adicionar participantes' }).focus();
      await page.keyboard.press('Enter');
      await page.keyboard.press('Tab');
      await page.keyboard.press('Enter');

      const dialog = page.getByRole('dialog');
      await expect(dialog.getByRole('button', { name: 'Concluir' })).toBeFocused();
      await expect(page.locator('.modal')).toHaveCount(1);
      await expect(dialog).toHaveAccessibleName('Adicionar participantes a Portal do cliente');
      expect(workspace.changes()).toEqual([]);
    });

    test('a question keeps Tab and Enter away from the page behind it', async ({ page }) => {
      const workspace = await withProjects(page);
      await page.goto(PROJECT);
      await expect(participants(page)).toHaveCount(3);

      // O controle logo depois deste na página é "Nova tarefa".
      await page.getByRole('button', { name: 'Arquivar', exact: true }).focus();
      await page.keyboard.press('Enter');
      await page.keyboard.press('Tab');
      await page.keyboard.press('Enter');

      const question = page.getByRole('dialog');
      await expect(question.getByRole('button', { name: 'Cancelar' })).toBeFocused();
      await expect(page.locator('.modal')).toHaveCount(1);
      await expect(question).toHaveAccessibleName('Arquivar o projeto Portal do cliente?');
      // Nada foi pedido ao backend, e o teclado volta a funcionar quando a pergunta aparece.
      expect(workspace.changes()).toEqual([]);
      await page.keyboard.press('Tab');
      await expect(question.getByRole('button', { name: 'Arquivar projeto' })).toBeFocused();
    });

    test('Tab walks the dialog, and only the dialog, once it is on screen', async ({ page }) => {
      await withProjects(page);
      await page.goto(PROJECT);
      await expect(participants(page)).toHaveCount(3);

      await page.getByRole('button', { name: 'Editar' }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Nome')).toBeFocused();
      await page.keyboard.press('Tab');

      // A retenção terminou com a abertura: o campo seguinte recebe o foco.
      await expect(dialog.getByLabel('Descrição (opcional)')).toBeFocused();
    });
  });
});
