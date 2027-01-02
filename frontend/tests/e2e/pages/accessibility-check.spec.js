/**
 * A verificação de acessibilidade que os outros specs chamam (tests/e2e/support/accessibility.js),
 * no único ponto em que um erro da própria verificação aparece como um teste que falha de vez em
 * quando: em que momento ela lê a página.
 *
 * Um aviso não aparece de uma vez. O Bootstrap o desenha sem opacidade, espera o tempo de uma
 * transição e então o faz aparecer, e o Playwright o chama de visível desde o primeiro desses
 * momentos. Por isso uma verificação que analisa o que estiver na tela logo depois de `toBeVisible`
 * lê, de vez em quando, um aviso desenhado pela metade, e aponta como problema de contraste um
 * estado que ninguém precisa ler. Foi assim que a verificação da página da organização falhou uma
 * vez no pipeline com a mesma árvore que acabara de passar.
 *
 * As duas etapas são alongadas aqui, para o resultado não depender da velocidade da máquina: a
 * transição é desacelerada pelo relógio de animação do próprio navegador, e a etapa que a antecede
 * é retida mantendo a classe que o Bootstrap dá ao aviso nesse meio-tempo. Pelo mesmo motivo o
 * aviso é impedido de fechar sozinho enquanto um cenário roda (veja `openPageWithNotice`).
 *
 * Só no Chromium, como a suíte inteira: o relógio de animação é ajustado pelo protocolo do
 * DevTools.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { AURORA, signedInWith, withCsrfCookie } from '../support/backend.js';
import { simulateOverview } from '../support/overview.js';

/**
 * A fração da velocidade normal em que as animações rodam no cenário desacelerado. O relógio é o da
 * página inteira: a entrada do aviso e a do conteúdo, de cerca de um terço de segundo, passam a levar
 * perto de três segundos, tempo para a leitura encontrar o aviso pela metade, e ainda terminam dentro
 * da espera que a verificação permite.
 */
const SLOWED_PLAYBACK_RATE = 0.1;

/**
 * Abre a página da organização como ela fica logo depois de uma criação: o aviso "Organização
 * criada" é o componente que ainda está aparecendo.
 *
 * O aviso fecha sozinho seis segundos depois de mostrado, e cada cenário abaixo o mantém na tela
 * por vários segundos: em uma máquina lenta o fechamento chegaria no meio de um deles e decidiria o
 * resultado. Por isso o foco do teclado é posto no botão de fechar, porque um aviso em que alguém
 * está nunca fecha sozinho (o Bootstrap só agenda o fechamento enquanto não há ponteiro sobre o
 * aviso nem foco dentro dele).
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<import('@playwright/test').Locator>} o aviso, que fica até ser fechado
 */
async function openPageWithNotice(page) {
  await signedInWith(page);
  await simulateOverview(page, AURORA);
  await page.goto(`/overview?organization=${AURORA.id}&created=1`);
  const notice = page.getByRole('status').filter({ hasText: 'Organização criada' });
  await expect(notice).toBeVisible();
  await notice.getByRole('button', { name: 'Fechar notificação' }).focus();
  return notice;
}

test.describe('accessibility check', () => {
  // A verificação é o mesmo código em todos os tamanhos; o projeto de celular só a repetiria.
  test.skip(({ isMobile }) => isMobile, 'the check does not depend on the size of the screen');

  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('waits for a notice that is still fading in', async ({ page }) => {
    const devtools = await page.context().newCDPSession(page);
    await devtools.send('Animation.enable');
    await devtools.send('Animation.setPlaybackRate', { playbackRate: SLOWED_PLAYBACK_RATE });
    const notice = await openPageWithNotice(page);
    // Depois da etapa sem opacidade e dentro da transição: o momento que uma análise não pode ler.
    await expect(notice).not.toHaveClass(/showing/);
    expect(Number(await notice.evaluate((node) => getComputedStyle(node).opacity))).toBeLessThan(1);

    await expectAccessible(page);

    // Lido uma vez, sem esperar: a verificação só retornou depois que o aviso estava como uma
    // pessoa o lê.
    expect(await notice.evaluate((node) => getComputedStyle(node).opacity)).toBe('1');
  });

  test('names what is still moving when the page never comes to rest', async ({ page }) => {
    const notice = await openPageWithNotice(page);
    await expect(notice).toHaveCSS('opacity', '1');
    // A etapa que antecede a transição, retida: a classe está no aviso, que não tem opacidade, e
    // nada está rodando. A classe tira a opacidade por uma transição própria, então o cenário
    // começa quando essa termina: daí em diante as animações em andamento não dizem nada à
    // verificação, e só a classe diz.
    await notice.evaluate((node) => node.classList.add('showing'));
    await expect(notice).toHaveCSS('opacity', '0');
    await expect.poll(() => page.evaluate(() => document.getAnimations().length)).toBe(0);

    const outcome = await expectAccessible(page).then(
      () => 'analyzed',
      (error) => error.message,
    );

    expect(outcome).toContain('the page did not come to rest before the accessibility analysis');
    expect(outcome).toContain('nx-toast');
    expect(outcome).toContain('between two states');
  });
});
