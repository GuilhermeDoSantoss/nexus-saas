/**
 * Landing page (`/`): what a visitor reads, how the sections are reached, and where the calls to
 * action lead for each session state. The backend answers are simulated
 * (tests/e2e/support/backend.js).
 *
 * The page states rules the backend enforces (limits of the plans, validity of an invitation) and
 * says what does not exist yet: the screens it describes and buying the paid plan. The figures and
 * those statements are asserted here so that changing one of them in the page is a deliberate act;
 * the sources are listed in docs/architecture/WEB_FRONTEND.md.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  answerSession,
  problem,
  sessionExpired,
  signedIn,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { focusIndicator, rememberRestingStyles, stopsNeverFocused } from '../support/focus.js';

const SIGN_IN = '/oauth2/authorization/keycloak';

/** The sections of the page, in document order: link label, anchor and heading. */
const SECTIONS = [
  ['Recursos', 'features', 'Como a equipe se organiza no Nexus'],
  ['Colaboração', 'collaboration', 'Convide a equipe e defina o que cada pessoa pode fazer'],
  ['Segurança', 'security', 'Os dados de cada empresa ficam com ela'],
  ['Planos', 'plans', 'FREE e PRO: a diferença é o número de projetos ativos'],
  ['Perguntas', 'faq', 'Perguntas e respostas'],
];

/** Header, hero and closing call: every way in the page offers. */
const CALLS_TO_ACTION = 3;

/**
 * Under each product picture, in the order of the page. Both are drawn; the first shows the tasks
 * of a project, a screen that is not built yet, and says so; the second a screen that exists
 * (/members).
 */
const CAPTIONS = [
  'Ilustração com dados de exemplo. A tela de tarefas ainda não está disponível.',
  'Ilustração com dados de exemplo.',
];

/**
 * Follows a link to a section and checks where the section stops: at the distance from the top
 * that the page reserves for the sticky header (`scroll-padding-top`), never under the header.
 * The heading sits well below the top of its section, so asserting on the heading would still
 * pass with the reserved distance gone; the section's own edge is what is measured.
 *
 * The caller turns smooth scrolling off (reduced motion): a position is asserted exactly, and a
 * scroll in progress has no end that can be read without a race. The last sections cannot reach
 * the top when the document ends first; there the section only has to be clear of the header.
 *
 * @param {import('@playwright/test').Page} page
 * @param {import('@playwright/test').Locator} link
 * @param {string} anchor
 * @returns {Promise<void>}
 */
async function expectSectionClearOfHeader(page, link, anchor) {
  await link.click();
  await expect(page).toHaveURL(new RegExp(`#${anchor}$`));
  const read = () =>
    page.evaluate((id) => {
      const root = document.documentElement;
      return {
        top: document.getElementById(id).getBoundingClientRect().top,
        reserved: Number.parseFloat(getComputedStyle(root).scrollPaddingTop),
        headerBottom: document.querySelector('header').getBoundingClientRect().bottom,
        atEnd: window.innerHeight + window.scrollY >= root.scrollHeight - 1,
      };
    }, anchor);

  await expect
    .poll(
      async () => {
        const at = await read();
        return at.atEnd || Math.abs(at.top - at.reserved) <= 1;
      },
      { message: `#${anchor} stops at the distance reserved for the header` },
    )
    .toBe(true);
  const at = await read();
  expect(at.top, `#${anchor} starts below the header`).toBeGreaterThanOrEqual(at.headerBottom);
}

test.describe('landing page', () => {
  test('presents the product and starts the sign-in at the backend', async ({ page }) => {
    const console = watchConsole(page);
    const session = await answerSession(page, signedOut());

    await page.goto('/');

    await expect(page).toHaveTitle(/Nexus/);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Projetos e tarefas da sua empresa em um só lugar',
    );
    const actions = page.getByRole('link', { name: 'Entrar' });
    await expect(actions).toHaveCount(CALLS_TO_ACTION);
    for (const action of await actions.all()) {
      await expect(action).toHaveAttribute('href', SIGN_IN);
    }
    await expect(page.getByRole('heading', { level: 2 })).toHaveText([
      ...SECTIONS.map(([, , heading]) => heading),
      'Organize os projetos da sua equipe no Nexus',
    ]);
    // A browser that never used the application has no session to look for: no API request.
    expect(session.count()).toBe(0);
    console.expectClean();
  });

  test('sends a visitor who is already signed in to the start page', async ({
    page,
    context,
    baseURL,
  }) => {
    const console = watchConsole(page);
    await withCsrfCookie(context, baseURL);
    await answerSession(page, signedIn());

    await page.goto('/');

    const actions = page.getByRole('link', { name: 'Ir para o início' });
    await expect(actions).toHaveCount(CALLS_TO_ACTION);
    for (const action of await actions.all()) {
      await expect(action).toHaveAttribute('href', '/home');
    }
    await expect(page.getByRole('link', { name: 'Entrar' })).toHaveCount(0);
    console.expectClean();
  });

  test('keeps "Entrar" for a browser whose session is gone', async ({ page, context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
    const session = await answerSession(page, sessionExpired());

    await page.goto('/');

    await expect.poll(session.count).toBe(1);
    await expect(page.getByRole('link', { name: 'Entrar' })).toHaveCount(CALLS_TO_ACTION);
  });

  test('explains why a person was sent back after the session ended', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto('/?session=expired');

    await expect(page.getByRole('status')).toHaveText(
      'Sua sessão terminou. Entre novamente para continuar de onde parou.',
    );
  });

  test('ignores any other value of the session parameter', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto('/?session=%3Cimg%20src%3Dx%20onerror%3Dalert(1)%3E');

    await expect(page.getByRole('status')).toHaveCount(0);
    await expect(page.locator('#entry-notice')).toBeEmpty();
  });

  for (const [name, answer] of [
    ['unavailable', problem(503, 'platform.dependency_unavailable')],
    ['rate limited', problem(429, 'rate_limit.exceeded')],
  ]) {
    test(`stays usable when the session request is ${name}`, async ({ page, context, baseURL }) => {
      await withCsrfCookie(context, baseURL);
      const session = await answerSession(page, answer);

      await page.goto('/');

      await expect.poll(session.count).toBe(1);
      await expect(page.getByRole('link', { name: 'Entrar' }).first()).toHaveAttribute(
        'href',
        SIGN_IN,
      );
      await expect(page.getByRole('alert')).toHaveCount(0);
    });
  }

  test('stays usable when the backend cannot be reached', async ({ page, context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
    await page.route('**/app/api/v1/session', (route) => route.abort('connectionrefused'));

    await page.goto('/');

    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toHaveAttribute(
      'href',
      SIGN_IN,
    );
  });

  test('leads to each section from the header', async ({ page, isMobile }) => {
    test.skip(isMobile, 'The header shows the section links from 992 px up.');
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await answerSession(page, signedOut());
    await page.goto('/');
    const navigation = page.getByRole('navigation', { name: 'Seções da página', exact: true });

    for (const [label, anchor, heading] of SECTIONS) {
      await expectSectionClearOfHeader(page, navigation.getByRole('link', { name: label }), anchor);
      await expect(page.getByRole('heading', { level: 2, name: heading })).toBeInViewport();
    }
  });

  test('repeats the section links in the footer, where a phone finds them', async ({
    page,
    isMobile,
  }) => {
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await answerSession(page, signedOut());
    await page.goto('/');
    const header = page.getByRole('navigation', { name: 'Seções da página', exact: true });
    const footer = page.getByRole('navigation', { name: 'Seções da página, no rodapé' });

    if (isMobile) {
      await expect(header).toBeHidden();
    }
    // From the end of the page back to each section: on a phone the sections have less padding
    // than the header is tall, so this is where a missing reserved distance would hide the label.
    for (const [label, anchor, heading] of SECTIONS) {
      const link = footer.getByRole('link', { name: label });
      await expect(link).toHaveAttribute('href', `#${anchor}`);
      await expectSectionClearOfHeader(page, link, anchor);
      await expect(page.getByRole('heading', { level: 2, name: heading })).toBeInViewport();
    }
  });

  test('keeps the way in on screen while the page scrolls', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');

    await page.getByRole('contentinfo').scrollIntoViewIfNeeded();

    await expect(page.getByRole('banner').getByRole('link', { name: 'Entrar' })).toBeInViewport();
  });

  test('states the limits and the price of the plans without offering a purchase', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    const plans = page.getByRole('region', { name: SECTIONS[3][2] });
    const free = plans.getByRole('article', { name: 'FREE', exact: true });
    const pro = plans.getByRole('article', { name: 'PRO', exact: true });

    await expect(free).toContainText('Sem custo');
    await expect(free).toContainText('Até 5 projetos ativos');
    await expect(pro).toContainText(/R\$\s49,90/);
    await expect(pro).toContainText('por 30 dias, em pagamento único');
    await expect(pro).toContainText('Até 50 projetos ativos');
    await expect(pro).toContainText('Sem renovação automática');
    // Buying the paid plan is not built: the page says so and offers nothing to click.
    await expect(pro).toContainText('Contratação ainda não disponível');
    await expect(plans.getByRole('link')).toHaveCount(0);
    await expect(plans.getByRole('button')).toHaveCount(0);
    // The price is the one approved for homologation, and nobody is charged: said beside it.
    await expect(plans).toContainText(
      'O valor do PRO é o definido para a homologação do produto. Nenhuma cobrança é feita nesta versão.',
    );
  });

  test('states how an invitation works: validity, single display and no e-mail', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    const collaboration = page.getByRole('region', { name: SECTIONS[1][2] });

    await expect(collaboration).toContainText('vale por 7 dias');
    await expect(collaboration).toContainText('O link aparece uma única vez');
    await expect(collaboration).toContainText('O Nexus não envia e-mails');
    // The steps describe how it works; they are not written as actions this page offers today.
    await expect(collaboration.getByRole('heading', { level: 3 })).toHaveText([
      'Criação da organização',
      'Convite por link',
      'Aceite pela pessoa convidada',
      'O que cada papel pode fazer',
    ]);
    await expect(collaboration.getByRole('term')).toHaveText([
      'Proprietário',
      'Administrador',
      'Gestor',
      'Membro',
      'Leitor',
    ]);
  });

  test('repeats each figure the same way wherever it appears', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    await page.evaluate(() => {
      for (const question of document.querySelectorAll('details')) {
        question.open = true;
      }
    });

    // The limit of the free plan: hero, picture of a project and the description of the picture.
    await expect(
      page.getByText('Toda organização começa no plano FREE, com até 5 projetos ativos.'),
    ).toBeVisible();
    const project = page.getByRole('img', { name: /^Ilustração de um projeto/ });
    await expect(project).toHaveAccessibleName(/3 de 5 projetos ativos/);
    await expect(project).toContainText('3 de 5');
    // The validity of an invitation: picture of the members, its description and the answer.
    const members = page.getByRole('img', { name: /^Ilustração da lista de membros/ });
    await expect(members).toHaveAccessibleName(/vence em 7 dias/);
    await expect(members).toContainText('Vence em 7 dias');
    await expect(page.getByRole('region', { name: SECTIONS[4][2] })).toContainText(
      'vale por 7 dias',
    );

    // No other period and no other limit written with digits in the text: a figure added later
    // has to be one of these or be added here on purpose. A number spelled out is not caught.
    const text = await page.locator('main').innerText();
    expect(new Set(text.match(/\d+\s+(?:minutos|horas|dias|semanas|meses|anos)/g))).toEqual(
      new Set(['7 dias', '30 dias']),
    );
    expect(new Set(text.match(/\d+\s+projetos(?:\s+ativos)?/g))).toEqual(
      new Set(['5 projetos ativos', '50 projetos ativos']),
    );
  });

  test('presents the product pictures as illustrations', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');

    const figures = page
      .locator('figure')
      .filter({ has: page.getByRole('img', { name: /^Ilustração/ }) });
    await expect(figures).toHaveCount(2);
    // Each picture carries its own caption on screen: two captions under one picture, or a
    // caption that exists but is hidden, would leave the other one unlabeled.
    for (const [index, figure] of (await figures.all()).entries()) {
      await expect(figure.getByRole('img', { name: /^Ilustração/ })).toBeVisible();
      await expect(figure.locator('figcaption')).toBeVisible();
      await expect(figure.locator('figcaption')).toHaveText(CAPTIONS[index]);
    }
    // Which caption belongs to which picture: only the screen that is not built says so.
    await expect(
      figures.filter({ has: page.getByRole('img', { name: /^Ilustração de um projeto/ }) }),
    ).toContainText('A tela de tarefas ainda não está disponível.');
    await expect(
      figures.filter({ has: page.getByRole('img', { name: /^Ilustração da lista de membros/ }) }),
    ).not.toContainText('ainda não está disponível');
    // The description read to a screen reader says what the picture shows: one task of the four
    // has nobody responsible, and the description does not claim otherwise.
    const project = page.getByRole('img', { name: /^Ilustração de um projeto/ });
    await expect(project).toHaveAccessibleName(/três delas com responsável e uma ainda sem/);
    await expect(project.locator('.nx-illustration__row')).toHaveCount(4);
    await expect(project.locator('.nx-illustration__unassigned')).toHaveCount(1);
  });

  test('states the safeguards without claiming more than the application does', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    const security = page.getByRole('region', { name: SECTIONS[2][2] });

    // The password is kept by the identity provider, which belongs to the product: what is true
    // is that the application never receives it.
    await expect(security).toContainText('A senha não passa pela aplicação');
    await expect(security).toContainText('provedor de identidade, que é quem guarda a senha');
    // The audit trail cannot be changed by the application; a database administrator is outside
    // that statement, and the page does not promise otherwise.
    await expect(security).toContainText('A aplicação não consegue editar nem apagar um registro');
  });

  test('says what works today before describing the product', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');

    // First thing in the content and on screen without scrolling, above the first call to action.
    const notice = page.locator('main > :first-child');
    await expect(notice).toBeInViewport();
    await expect(notice).toHaveText(
      'Em construção. Hoje você entra com a sua conta, cria organizações, alterna entre elas, ' +
        'convida pessoas, administra os membros, aceita um convite recebido e cria e conduz ' +
        'projetos com os seus participantes. A tela de tarefas descrita nesta página ainda está ' +
        'sendo construída.',
    );
    const box = await notice.boundingBox();
    const action = page.getByRole('main').getByRole('link', { name: 'Entrar' }).first();
    expect(box.y + box.height).toBeLessThanOrEqual((await action.boundingBox()).y);

    // The last call to action promises only what signing in gives today.
    await expect(
      page.getByRole('region', { name: 'Organize os projetos da sua equipe no Nexus' }),
    ).toContainText(
      'A entrada com a sua conta, a criação da organização, os convites, a administração de ' +
        'membros e os projetos já funcionam. As tarefas chegam com a próxima tela.',
    );

    // And the questions say it in full.
    await page.getByText('O que já funciona nesta versão?').click();
    await expect(
      page.getByText('As regras descritas nesta página (papéis, limites dos planos, convites'),
    ).toBeVisible();
  });

  test('answers a question when it is opened', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    const answer = page.getByText('Ainda não. Nesta versão todas as organizações usam');

    await expect(answer).toBeHidden();
    await page.getByText('Já é possível contratar o PRO?').click();
    await expect(answer).toBeVisible();
    await page.getByText('Já é possível contratar o PRO?').click();
    await expect(answer).toBeHidden();
  });

  test('opens and closes a question from the keyboard', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await answerSession(page, signedOut());
    await page.goto('/');
    const question = page.locator('summary', { hasText: 'Como convido a minha equipe?' });
    const answer = page.getByText('Só a pessoa convidada consegue aceitá-lo.');

    await question.focus();
    await page.keyboard.press('Enter');
    await expect(answer).toBeVisible();
    await page.keyboard.press('Space');
    await expect(answer).toBeHidden();
  });

  test('leaves no space before punctuation', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    await page.evaluate(() => {
      for (const question of document.querySelectorAll('details')) {
        question.open = true;
      }
    });

    // The formatter ignores whitespace in HTML (`htmlWhitespaceSensitivity: "ignore"`), so it moves
    // punctuation that follows an inline element to the next line, and the page renders "word :".
    // Keeping the punctuation inside the element avoids it; this guards the rendered text.
    const text = await page.locator('main').innerText();
    expect(text.match(/\S+[ \t]+[,.;:!?](?=\s|$)/g) ?? []).toEqual([]);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/?session=expired');
    await expect(page.getByRole('status')).toBeVisible();
    // Every answer on screen, so the closed questions are checked too.
    await page.evaluate(() => {
      for (const question of document.querySelectorAll('details')) {
        question.open = true;
      }
    });

    await expectAccessible(page);
  });

  test('has no automatically detectable accessibility problem for a signed-in visitor', async ({
    page,
    context,
    baseURL,
  }) => {
    await withCsrfCookie(context, baseURL);
    await answerSession(page, signedIn());
    await page.goto('/');
    // The calls to action have changed: this is the other text the page can show.
    await expect(page.getByRole('link', { name: 'Ir para o início' })).toHaveCount(CALLS_TO_ACTION);

    await expectAccessible(page);
  });

  test('shows a focus indicator on every keyboard stop', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await answerSession(page, signedOut());
    await page.goto('/');
    await rememberRestingStyles(page);
    const withoutIndicator = [];

    // More presses than the page has stops; the last assertion proves the walk reached them all.
    for (let press = 0; press < 40; press += 1) {
      await page.keyboard.press('Tab');
      const focused = await focusIndicator(page);
      if (focused && !focused.visible) {
        withoutIndicator.push(focused.name);
      }
    }

    expect(withoutIndicator).toEqual([]);
    expect(await stopsNeverFocused(page)).toEqual([]);
  });

  test('offers a skip link as the first keyboard stop', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await answerSession(page, signedOut());
    await page.goto('/');

    await page.keyboard.press('Tab');
    const skip = page.getByRole('link', { name: 'Ir para o conteúdo' });
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();

    await page.keyboard.press('Enter');
    await expect(page.locator('main')).toBeFocused();
  });
});

test.describe('landing page without JavaScript', () => {
  test.use({ javaScriptEnabled: false });

  test('is complete and can start the sign-in', async ({ page }) => {
    await page.goto('/');

    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toHaveAttribute(
      'href',
      SIGN_IN,
    );
    await expect(page.getByRole('heading', { level: 2 })).toHaveCount(SECTIONS.length + 1);
    // What works today is said in the document itself, not added by a script.
    await expect(page.locator('main > :first-child')).toContainText('Em construção.');
    await expect(page.locator('figcaption')).toHaveText(CAPTIONS);
  });

  test('opens a question and reaches a section', async ({ page }) => {
    await page.goto('/');

    await page.getByText('Como entro no Nexus? Preciso criar uma senha?').click();
    await expect(page.getByText('Nesta versão não há cadastro aberto')).toBeVisible();

    await page
      .getByRole('navigation', { name: 'Seções da página, no rodapé' })
      .getByRole('link', { name: 'Segurança' })
      .click();
    await expect(page.getByRole('heading', { level: 2, name: SECTIONS[2][2] })).toBeInViewport();
  });
});
