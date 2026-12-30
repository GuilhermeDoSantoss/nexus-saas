/**
 * Como os testes fecham e observam os diálogos do Bootstrap.
 *
 * O Bootstrap ignora o que fecharia um diálogo que ainda está abrindo (Escape, um botão que o
 * dispensa), e uma pergunta de confirmação nunca se lembra de um clique ignorado, de propósito
 * (confirm-dialog.js): o diálogo simplesmente continua na tela. O Playwright espera o controle
 * parar de se mover antes de clicar, e aqui isso não basta: a abertura começa com a caixa parada
 * por alguns milissegundos, e um clique nesse instante se perde.
 *
 * O que diz que um diálogo pode ser fechado é o evento `shown.bs.modal`, que o Bootstrap emite na
 * mesma tarefa em que volta a aceitar o fechamento. Ele vale com e sem animação: com movimento
 * reduzido só chega antes. Nada aqui depende de tempo nem de observar a animação.
 */
import { expect } from '@playwright/test';

/** Onde o registro fica em cada página. Só os testes o criam; o produto não o conhece. */
const REGISTRY = 'nexusOpenDialogs';

/**
 * Passa a registrar, em toda página do contexto, quais diálogos terminaram de abrir. Chamado por
 * `support/test.js`; um teste só precisa dele para um contexto que ele mesmo criou.
 *
 * @param {import('@playwright/test').BrowserContext} context antes de abrir a página
 * @returns {Promise<void>}
 */
export async function recordOpenDialogs(context) {
  await context.addInitScript((registry) => {
    const open = new WeakSet();
    window[registry] = open;
    // Na captura, antes dos ouvintes do produto: um diálogo que recebeu a ordem de fechar enquanto
    // abria começa a fechar dentro do próprio `shown.bs.modal`. Registrado depois, ele ficaria
    // como aberto quando já está saindo.
    document.addEventListener('shown.bs.modal', (event) => open.add(event.target), true);
    document.addEventListener('hide.bs.modal', (event) => open.delete(event.target), true);
  }, REGISTRY);
}

/**
 * Espera um diálogo terminar de abrir, que é quando ele pode ser fechado.
 *
 * Dispensável quando o teste já esperou o foco que o diálogo recebe ao abrir, e nos controles que
 * funcionam durante a abertura: um formulário é enviado, e um diálogo fechado pelo próprio código
 * se lembra do pedido (dialog.js).
 *
 * @param {import('@playwright/test').Locator} dialog o único diálogo na tela
 * @returns {Promise<void>}
 * @throws {Error} se a página foi aberta sem o registro
 */
export async function waitUntilOpen(dialog) {
  await expect(dialog).toBeVisible();
  const recorded = await dialog.evaluate((_, registry) => registry in window, REGISTRY);
  if (!recorded) {
    throw new Error(
      'This page does not record its dialogs: import `test` from support/test.js, or call ' +
        'recordOpenDialogs on the context created by the test.',
    );
  }
  await expect
    .poll(() => dialog.evaluate((element, registry) => window[registry].has(element), REGISTRY), {
      message: 'the dialog did not finish opening',
      intervals: [50],
    })
    .toBe(true);
}

/**
 * Aciona um botão que fecha um diálogo assim que o diálogo responde a ele (`waitUntilOpen`): as
 * respostas de uma pergunta e o botão "Fechar" de qualquer diálogo.
 *
 * @param {import('@playwright/test').Locator} dialog o único diálogo na tela
 * @param {string} name o nome acessível do botão
 * @returns {Promise<void>}
 */
export async function pressToClose(dialog, name) {
  await waitUntilOpen(dialog);
  await dialog.getByRole('button', { name }).click();
}

/**
 * Deixa lentas as transições de todo diálogo da página, para um teste agir sobre um diálogo que
 * ainda está abrindo ou que já está fechando.
 *
 * São duas, e o Bootstrap espera uma diferente em cada ponta: o movimento da caixa quando o
 * diálogo abre, o esmaecimento do conjunto quando ele fecha. Alongar só a primeira deixa um
 * diálogo que fecha na tela pelos 150 ms que dura no produto.
 *
 * As duas duram uma fração de segundo no produto. Um teste que disputasse esse instante passaria ou
 * falharia conforme a velocidade da máquina; aqui o instante é longo o bastante para ser
 * alcançado sempre.
 *
 * A regra vai em uma folha de estilo construída porque a página proíbe estilos em linha (a sua
 * política de segurança de conteúdo), e a política faz parte daquilo sob o que estes testes rodam.
 *
 * @param {import('@playwright/test').Page} page
 * @param {number} [seconds] quanto dura uma transição a partir de agora
 * @returns {Promise<void>}
 */
export async function slowDialogs(page, seconds = 2) {
  await page.evaluate((duration) => {
    const sheet = new CSSStyleSheet();
    sheet.replaceSync(
      `.modal.fade { transition: opacity ${duration}s linear !important; }
       .modal.fade .modal-dialog { transition: transform ${duration}s linear !important; }`,
    );
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
  }, seconds);
}

/**
 * Aciona de novo, com o mouse e com o teclado, um controle de um diálogo que está fechando.
 *
 * Quem chama guarda o ponto enquanto o controle ainda podia ser usado. Os acionamentos são os de
 * uma pessoa, naquele ponto da tela: um clique feito por script alcançaria o controle em qualquer
 * estado do diálogo.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ x: number, y: number }} point onde o controle está
 * @returns {Promise<void>}
 */
export async function pressAgain(page, { x, y }) {
  await page.keyboard.press('Enter');
  await page.mouse.click(x, y);
}

/**
 * O centro de um controle na tela.
 *
 * @param {import('@playwright/test').Locator} control
 * @returns {Promise<{ x: number, y: number }>}
 */
export async function middleOf(control) {
  const box = await control.boundingBox();
  if (box === null) {
    throw new Error('The control is not on screen.');
  }
  return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
}
