/**
 * Os diálogos fecham quando a pessoa pede e devolvem o foco, com e sem animação.
 *
 * As outras suítes usam diálogos para chegar a outra coisa, sempre com a animação do produto. Aqui
 * o fechamento é o assunto: os dois tipos de diálogo (a pergunta de confirm-dialog.js e o
 * formulário de dialog.js), os dois meios de fechar (um botão e Escape), com o movimento normal e
 * com a preferência por movimento reduzido, em que a abertura termina quase na mesma hora.
 *
 * Também é a prova do próprio auxiliar dos testes (support/dialogs.js): com a abertura alongada,
 * um clique que não esperasse o evento de abertura se perderia sempre, e não de vez em quando.
 */
import { AURORA, signedInWith } from '../support/backend.js';
import { pressToClose, slowDialogs, waitUntilOpen } from '../support/dialogs.js';
import { DEVELOPMENT_URL } from '../support/servers.js';
import { expect, test } from '../support/test.js';
import { simulateWorkspace } from '../support/workspace.js';

/**
 * Cada tipo de diálogo: como chegar à página, quem o abre e o botão que o dispensa.
 *
 * A pergunta é a da referência do Design System, e o formulário é o de uma tela do produto.
 */
const DIALOGS = {
  question: {
    arrive: (page) => page.goto(`${DEVELOPMENT_URL}/styleguide`),
    opener: 'Confirmar exclusão',
    dismiss: 'Cancelar',
  },
  form: {
    arrive: async (page) => {
      await signedInWith(page, { organizations: [AURORA] });
      await simulateWorkspace(page, AURORA.id);
      await page.goto(`/projects?organization=${AURORA.id}`);
    },
    opener: 'Novo projeto',
    dismiss: 'Fechar',
  },
};

const MOTIONS = { 'the animation of the product': 'no-preference', 'reduced motion': 'reduce' };

/** Os dois meios de fechar que uma pessoa tem em todo diálogo que pode ser dispensado. */
const WAYS = {
  'its button': (dialog, { dismiss }) => pressToClose(dialog, dismiss),
  Escape: async (dialog) => {
    await waitUntilOpen(dialog);
    await dialog.page().keyboard.press('Escape');
  },
};

for (const [kind, scenario] of Object.entries(DIALOGS)) {
  for (const [motion, reducedMotion] of Object.entries(MOTIONS)) {
    for (const [way, close] of Object.entries(WAYS)) {
      test(`a ${kind} closed with ${way} gives the focus back, with ${motion}`, async ({
        page,
      }) => {
        await page.emulateMedia({ reducedMotion });
        await scenario.arrive(page);
        const opener = page.getByRole('button', { name: scenario.opener });

        await opener.click();
        const dialog = page.getByRole('dialog');
        await close(dialog, scenario);

        await expect(page.locator('.modal.show, .modal-backdrop')).toHaveCount(0);
        await expect(opener).toBeFocused();
      });
    }
  }

  for (const [way, close] of Object.entries(WAYS)) {
    test(`a ${kind} that takes long to open is still closed with ${way}`, async ({ page }) => {
      await scenario.arrive(page);
      const opener = page.getByRole('button', { name: scenario.opener });
      await expect(opener).toBeVisible();
      await slowDialogs(page, 1);

      await opener.click();
      await close(page.getByRole('dialog'), scenario);

      await expect(page.locator('.modal.show, .modal-backdrop')).toHaveCount(0);
      await expect(opener).toBeFocused();
    });
  }
}

/**
 * Um contexto criado pelo teste não tem o registro. Sem o aviso, a espera acabaria em tempo
 * esgotado, e quem lesse o relatório procuraria um defeito no diálogo.
 */
test('the wait says what is missing on a page that does not record its dialogs', async ({
  browser,
}) => {
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(`${DEVELOPMENT_URL}/styleguide`);
  await page.getByRole('button', { name: DIALOGS.question.opener }).click();

  await expect(waitUntilOpen(page.getByRole('dialog'))).rejects.toThrow('support/test.js');

  await context.close();
});
