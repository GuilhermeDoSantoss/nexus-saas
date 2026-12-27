/**
 * Design system reference: the interactive components, tested once here so every screen that uses
 * them inherits the behavior. Focus management and keyboard operation are what automated
 * accessibility rules cannot see, so they are asserted explicitly.
 *
 * The reference is a development tool and is not in the build, so these tests open it on the
 * development server instead of the built pages the other specs use.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import { DEVELOPMENT_URL } from '../support/servers.js';

test.use({ baseURL: DEVELOPMENT_URL });

test.describe('design system', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/styleguide');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Design System');
  });

  test('renders every section without a console problem', async ({ page }) => {
    const console = watchConsole(page);
    await page.reload();

    await expect(page.getByRole('heading', { level: 2 })).toHaveText([
      'Marca',
      'Cores',
      'Tipografia',
      'Botões',
      'Campos de formulário',
      'Formulário com envio',
      'Badges e avatares',
      'Alertas',
      'Tabela, navegação e paginação',
      'Carregamento e estado vazio',
      'Estado de erro',
      'Sobreposições e avisos',
    ]);
    await expect(page.locator('.nx-sg-swatch')).toHaveCount(35);
    console.expectClean();
  });

  test('uses the typeface shipped with the application', async ({ page }) => {
    await page.evaluate(() => document.fonts.ready);

    const loaded = await page.evaluate(() =>
      [...document.fonts].some(
        (font) => font.family === 'Inter Variable' && font.status === 'loaded',
      ),
    );

    expect(loaded).toBe(true);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await expectAccessible(page);
  });

  test('the dialog traps focus, closes with Escape and returns focus', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    const opener = page.getByRole('button', { name: 'Abrir diálogo' });

    await opener.focus();
    await page.keyboard.press('Enter');

    const dialog = page.getByRole('dialog', { name: 'Novo projeto' });
    await expect(dialog).toBeVisible();
    await expectAccessible(page);
    // Almost two rounds of Tab: focus may pass through the browser's own controls (`body` here),
    // returns to the first control of the dialog, and never lands on the page behind it. Nine
    // presses end on a control of the dialog, where Escape is handled.
    const stops = [];
    for (let press = 0; press < 9; press += 1) {
      await page.keyboard.press('Tab');
      stops.push(
        await page.evaluate(() => {
          const active = document.activeElement;
          if (active === document.body) {
            return 'browser';
          }
          return active.closest('#sg-modal')
            ? 'dialog'
            : `outside: ${active.outerHTML.slice(0, 60)}`;
        }),
      );
    }
    expect(stops.filter((stop) => stop.startsWith('outside'))).toEqual([]);
    expect(stops.filter((stop) => stop === 'dialog')).toHaveLength(8);

    await page.keyboard.press('Escape');
    await expect(dialog).toBeHidden();
    await expect(opener).toBeFocused();
  });

  test('the side panel closes with Escape and returns focus', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    const opener = page.getByRole('button', { name: 'Abrir painel lateral' });

    await opener.focus();
    await page.keyboard.press('Enter');

    const panel = page.getByRole('dialog', { name: 'Detalhes da tarefa' });
    await expect(panel).toBeVisible();
    await expectAccessible(page);

    await page.keyboard.press('Escape');
    await expect(panel).toBeHidden();
    await expect(opener).toBeFocused();
  });

  test('the menu opens, moves with the arrow keys and closes with Escape', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    const trigger = page.getByRole('button', { name: 'Ações', exact: true });

    await trigger.focus();
    await page.keyboard.press('Enter');
    await expect(trigger).toHaveAttribute('aria-expanded', 'true');
    await page.keyboard.press('ArrowDown');
    await expect(page.getByRole('button', { name: 'Editar' })).toBeFocused();
    await page.keyboard.press('ArrowDown');
    await expect(page.getByRole('button', { name: 'Duplicar' })).toBeFocused();

    await page.keyboard.press('Escape');
    await expect(trigger).toHaveAttribute('aria-expanded', 'false');
    await expect(trigger).toBeFocused();
  });

  test('the hint appears on keyboard focus, not only on hover', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');

    await page.getByRole('button', { name: 'Dica de contexto' }).focus();

    await expect(page.getByRole('tooltip')).toHaveText(
      'Disponível para proprietários e administradores',
    );
  });

  test('the confirmation starts on the safe choice and answers what was chosen', async ({
    page,
  }) => {
    const opener = page.getByRole('button', { name: 'Confirmar exclusão' });
    const result = page.locator('#sg-confirm-result');

    await opener.click();
    const dialog = page.getByRole('dialog', { name: 'Arquivar o projeto Implantação do ERP?' });
    await expect(dialog).toBeVisible();
    await expect(dialog).toHaveAttribute('aria-modal', 'true');
    await expect(dialog).toHaveAccessibleDescription(
      'O projeto e as tarefas ficam somente para leitura. Você pode consultá-los quando quiser.',
    );
    await expect(dialog.getByRole('button', { name: 'Cancelar' })).toBeFocused();
    await expectAccessible(page);
    await dialog.getByRole('button', { name: 'Cancelar' }).click();
    await expect(result).toHaveText('Ação cancelada.');
    await expect(dialog).toHaveCount(0);

    await opener.click();
    await page.getByRole('dialog').getByRole('button', { name: 'Arquivar projeto' }).click();
    await expect(result).toHaveText('Ação confirmada.');
  });

  test('dismissing the confirmation with Escape counts as "no"', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    const opener = page.getByRole('button', { name: 'Confirmar exclusão' });

    await opener.click();
    // Focus arrives when the dialog has finished opening; a person presses Escape after that.
    await expect(page.getByRole('dialog').getByRole('button', { name: 'Cancelar' })).toBeFocused();
    await page.keyboard.press('Escape');

    await expect(page.locator('#sg-confirm-result')).toHaveText('Ação cancelada.');
    await expect(opener).toBeFocused();
  });

  test('an error notice stays until dismissed; a success notice is polite', async ({ page }) => {
    await page.getByRole('button', { name: 'Aviso de erro' }).click();
    const error = page.locator('.nx-toast[role="alert"]');
    await expect(error).toBeVisible();

    await page.getByRole('button', { name: 'Aviso de sucesso' }).click();
    const success = page.locator('.nx-toast[role="status"]');
    await expect(success).toContainText('Convite revogado');
    await expect(success).toHaveAttribute('aria-live', 'polite');
    await expectAccessible(page);

    await error.getByRole('button', { name: 'Fechar notificação' }).click();
    await expect(error).toHaveCount(0);
  });

  test('the busy button blocks a second activation and keeps its name', async ({ page }) => {
    const button = page.getByRole('button', { name: 'Salvar alterações' });

    await button.click();

    await expect(button).toBeDisabled();
    await expect(button).toHaveAttribute('aria-busy', 'true');
    await expect(button).toBeEnabled({ timeout: 5000 });
  });

  test('the busy button has the focus again when it is released', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    const button = page.getByRole('button', { name: 'Salvar alterações' });
    await button.focus();

    await page.keyboard.press('Enter');
    await expect(button).toBeDisabled();
    // A browser takes the focus away from a control that becomes disabled.
    await expect
      .poll(() => page.evaluate(() => document.activeElement === document.body))
      .toBe(true);

    await expect(button).toBeEnabled({ timeout: 5000 });
    // Back where the person was: the next Tab does not start from the top of the page.
    await expect(button).toBeFocused();
  });

  test('every focusable control shows a visible focus indicator', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    const withoutIndicator = [];

    for (let stop = 0; stop < 40; stop += 1) {
      await page.keyboard.press('Tab');
      const focused = await page.evaluate(async () => {
        // The ring fades in; read the style once the transition has finished, not its first frame.
        // Transitions only: the spinner and the skeleton of this page animate forever.
        const transitions = document
          .getAnimations()
          .filter((animation) => animation instanceof CSSTransition);
        // `allSettled`: a transition replaced by a newer one rejects, and that is not a failure.
        await Promise.allSettled(transitions.map((transition) => transition.finished));
        const element = document.activeElement;
        if (!element || element === document.body) {
          return null;
        }
        const style = getComputedStyle(element);
        const outlined = style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) > 0;
        const ringed = style.boxShadow !== 'none';
        return {
          name: element.textContent.trim().slice(0, 40) || element.id,
          visible: outlined || ringed,
        };
      });
      if (focused && !focused.visible) {
        withoutIndicator.push(focused.name);
      }
    }

    expect(withoutIndicator).toEqual([]);
  });
});
