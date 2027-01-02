/**
 * A página pública (`/`): o que um visitante lê, como as seções são alcançadas, e para onde as
 * chamadas para ação levam em cada situação da sessão. As respostas do backend são simuladas
 * (tests/e2e/support/backend.js).
 *
 * A página afirma regras que o backend aplica (limites dos planos, validade de um convite) e diz o
 * que é ambiente de testes: a contratação do PRO, sem dinheiro real. Os números e essas afirmações
 * são conferidos aqui para que mudar um deles na página seja um ato deliberado; as fontes estão em
 * docs/architecture/WEB_FRONTEND.md.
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

/** As seções da página, na ordem do documento: o rótulo do link, a âncora e o título. */
const SECTIONS = [
  ['Recursos', 'features', 'Como a equipe se organiza no Nexus'],
  ['Colaboração', 'collaboration', 'Convide a equipe e defina o que cada pessoa pode fazer'],
  ['Segurança', 'security', 'Os dados de cada empresa ficam com ela'],
  ['Planos', 'plans', 'FREE e PRO: a diferença é o número de projetos ativos'],
  ['Perguntas', 'faq', 'Perguntas e respostas'],
];

/** O cabeçalho, a abertura e a chamada final: todas as entradas que a página oferece. */
const CALLS_TO_ACTION = 3;

/**
 * As telas do produto que a página mostra, na ordem dela: o arquivo, uma parte da descrição e a
 * legenda. São capturas da interface com dados de exemplo (tests/captures/landing-images.js).
 */
const SCREENS = [
  ['dashboard', /^Visão geral da organização/, 'Telas do Nexus com dados de exemplo.'],
  ['projects', /^Lista de projetos da organização/, 'Tela do Nexus com dados de exemplo.'],
  ['tasks', /^Quadro de tarefas de um projeto/, 'Tela do Nexus com dados de exemplo.'],
  ['members', /^Membros da organização/, 'Tela do Nexus com dados de exemplo.'],
];

/**
 * Segue o link de uma seção e confere onde ela para: à distância do topo que a página reserva para
 * o cabeçalho preso (`scroll-padding-top`), nunca embaixo dele. O título fica bem abaixo do começo
 * da seção, então conferir o título ainda passaria sem a distância reservada; o que se mede é a
 * borda da própria seção.
 *
 * Quem chama desliga a rolagem suave (movimento reduzido): a posição é conferida com exatidão, e
 * uma rolagem em andamento não tem um fim que se possa ler sem corrida. As últimas seções não
 * chegam ao topo quando o documento termina antes; ali a seção só precisa estar livre do cabeçalho.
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
    // Um navegador que nunca usou a aplicação não tem sessão para procurar: nenhuma requisição à
    // API.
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
    // Do fim da página de volta a cada seção: no telefone o espaço das seções é menor que a altura
    // do cabeçalho, então é aqui que a falta da distância reservada esconderia o rótulo.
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
    // O plano pago é contratado dentro de uma organização: a página diz em que condições, e não
    // oferece nada para clicar.
    await expect(pro).toContainText('Contratação em ambiente de testes');
    await expect(plans.getByRole('link')).toHaveCount(0);
    await expect(plans.getByRole('button')).toHaveCount(0);
    // O preço é o aprovado para a homologação, e ninguém é cobrado de verdade: dito ao lado dele.
    await expect(plans).toContainText(
      'O valor do PRO é o definido para a homologação do produto. Nenhum dinheiro real é cobrado nesta versão.',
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
    // Os passos descrevem como funciona; eles não são escritos como ações que esta página oferece.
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

    // O limite do plano gratuito na abertura, e o mesmo na descrição da tela de projetos.
    await expect(
      page.getByText('Toda organização começa no plano FREE, com até 5 projetos ativos.'),
    ).toBeVisible();
    await expect(page.getByRole('img', { name: SCREENS[1][1] })).toHaveAccessibleName(
      /quatro de cinco projetos ativos/,
    );
    await expect(page.getByRole('region', { name: SECTIONS[4][2] })).toContainText(
      'vale por 7 dias',
    );

    // Nenhum outro período e nenhum outro limite escrito com algarismos no texto: um número
    // acrescentado depois precisa ser um destes ou ser acrescentado aqui de propósito. Um número
    // por extenso escapa.
    const text = await page.locator('main').innerText();
    expect(new Set(text.match(/\d+\s+(?:minutos|horas|dias|semanas|meses|anos)/g))).toEqual(
      new Set(['7 dias', '30 dias']),
    );
    expect(new Set(text.match(/\d+\s+projetos(?:\s+ativos)?/g))).toEqual(
      new Set(['5 projetos ativos', '50 projetos ativos']),
    );
  });

  test('shows screens of the product, each described and labelled as example data', async ({
    page,
    isMobile,
  }) => {
    await answerSession(page, signedOut());
    await page.goto('/');

    const figures = page.getByRole('figure');
    await expect(figures).toHaveCount(SCREENS.length);
    for (const [index, [file, description, caption]] of SCREENS.entries()) {
      const figure = figures.nth(index);
      const screen = figure.getByRole('img', { name: description });
      await screen.scrollIntoViewIfNeeded();
      await expect(figure.locator('figcaption')).toBeVisible();
      await expect(figure.locator('figcaption')).toHaveText(caption);

      // A imagem chegou, é a do aparelho em uso e ocupa a forma que a página reservou para ela: uma
      // proporção diferente da declarada empurraria o resto da página quando ela carregasse.
      await expect
        .poll(() => screen.evaluate(({ complete, naturalWidth }) => complete && naturalWidth > 0))
        .toBe(true);
      const shown = await screen.evaluate((image) => ({
        source: new URL(image.currentSrc).pathname,
        natural: image.naturalWidth / image.naturalHeight,
        drawn: image.clientWidth / image.clientHeight,
      }));
      expect(shown.source).toMatch(
        isMobile
          ? new RegExp(`/${file}-phone-[\\w-]+\\.webp$`)
          : new RegExp(`/${file}(?:-half)?-[\\w-]+\\.webp$`),
      );
      expect(shown.drawn).toBeCloseTo(shown.natural, 1);
    }
  });

  test('lets a block rise once as it enters the screen, and nothing starts hidden', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    const blocks = page.locator('[data-nx-reveal]');
    const block = blocks.filter({
      has: page.getByRole('heading', { name: 'Criação da organização' }),
    });

    // Antes de chegar à tela o bloco já está inteiro no lugar dele: sem script ele seria lido igual.
    await expect(block).not.toHaveClass(/nx-entry__revealed/);
    expect(await block.evaluate((node) => getComputedStyle(node).opacity)).toBe('1');

    await block.scrollIntoViewIfNeeded();
    await expect(block).toHaveClass(/nx-entry__revealed/);
    await expect
      .poll(() => block.evaluate((node) => node.getAnimations().length), {
        message: 'the movement ends',
      })
      .toBe(0);
  });

  test('does not move a block for whoever asked the system for less motion', async ({ page }) => {
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await answerSession(page, signedOut());
    await page.goto('/');
    const block = page
      .locator('[data-nx-reveal]')
      .filter({ has: page.getByRole('heading', { name: 'Criação da organização' }) });

    await block.scrollIntoViewIfNeeded();
    await expect(block).toHaveClass(/nx-entry__revealed/);
    expect(
      await block.evaluate((node) =>
        node.getAnimations().every(({ effect }) => effect.getComputedTiming().activeDuration <= 1),
      ),
    ).toBe(true);
  });

  test('states the safeguards without claiming more than the application does', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    const security = page.getByRole('region', { name: SECTIONS[2][2] });

    // A senha fica no provedor de identidade, que faz parte do produto: o que é verdade é que a
    // aplicação nunca a recebe.
    await expect(security).toContainText('A senha não passa pela aplicação');
    await expect(security).toContainText('provedor de identidade, que é quem guarda a senha');
    // A trilha de auditoria não pode ser alterada pela aplicação; um administrador do banco está
    // fora dessa afirmação, e a página não promete o contrário.
    await expect(security).toContainText('A aplicação não consegue editar nem apagar um registro');
  });

  test('says that no real money is charged before describing the product', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');

    // A primeira coisa do conteúdo, na tela sem rolar e acima da primeira chamada para ação.
    const notice = page.locator('main > :first-child');
    await expect(notice).toBeInViewport();
    await expect(notice).toHaveText(
      'Ambiente de demonstração. Nenhum dinheiro real é cobrado nesta versão: a contratação do ' +
        'PRO usa um provedor de pagamento de testes. Use dados fictícios.',
    );
    const box = await notice.boundingBox();
    const action = page.getByRole('main').getByRole('link', { name: 'Entrar' }).first();
    expect(box.y + box.height).toBeLessThanOrEqual((await action.boundingBox()).y);

    // A última chamada para ação só promete o que entrar dá nesta versão.
    await expect(
      page.getByRole('region', { name: 'Organize os projetos da sua equipe no Nexus' }),
    ).toContainText(
      'A entrada com a sua conta, a criação da organização, os convites, a administração de ' +
        'membros, os projetos, as tarefas, a auditoria e a contratação do PRO já funcionam, sem ' +
        'cobrança de dinheiro real nesta versão.',
    );

    // E as perguntas o dizem por inteiro.
    await page.getByText('O que já funciona nesta versão?').click();
    await expect(
      page.getByText('As regras descritas nesta página (papéis, limites dos planos, convites'),
    ).toBeVisible();
  });

  test('answers a question when it is opened', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/');
    const answer = page.getByText('Sim, em ambiente de testes. Quem é proprietário');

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

    // O formatador ignora espaços no HTML (`htmlWhitespaceSensitivity: "ignore"`), então leva para
    // a linha seguinte a pontuação que vem depois de um elemento em linha, e a página mostra
    // "palavra :". Manter a pontuação dentro do elemento evita isso; aqui se confere o texto
    // mostrado.
    const text = await page.locator('main').innerText();
    expect(text.match(/\S+[ \t]+[,.;:!?](?=\s|$)/g) ?? []).toEqual([]);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/?session=expired');
    await expect(page.getByRole('status')).toBeVisible();
    // Todas as respostas na tela, para as perguntas fechadas também serem conferidas.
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
    // As chamadas para ação mudaram: este é o outro texto que a página pode mostrar.
    await expect(page.getByRole('link', { name: 'Ir para o início' })).toHaveCount(CALLS_TO_ACTION);

    await expectAccessible(page);
  });

  test('shows a focus indicator on every keyboard stop', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await answerSession(page, signedOut());
    await page.goto('/');
    await rememberRestingStyles(page);
    const withoutIndicator = [];

    // Mais vezes do que a página tem paradas; a última verificação prova que o percurso chegou a
    // todas.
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
    // O aviso do ambiente está no próprio documento, e não é acrescentado por um script.
    await expect(page.locator('main > :first-child')).toContainText('Ambiente de demonstração.');
    await expect(page.locator('figcaption')).toHaveText(SCREENS.map(([, , caption]) => caption));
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
