/**
 * O `test` das telas que abrem diálogos: o do Playwright, com um registro de quais diálogos já
 * terminaram de abrir em cada página.
 *
 * O registro precisa existir antes da página, porque o fim da abertura é um evento
 * (`shown.bs.modal`) e um evento que já passou não pode ser esperado. Por isso ele entra no
 * contexto do navegador, e não na hora em que um teste precisa dele.
 *
 * Quem usa `pressToClose` ou `waitUntilOpen` (dialogs.js) importa `test` daqui. Com o `test` do
 * Playwright os dois param na primeira chamada, dizendo o que falta: uma espera que não tem como
 * terminar bem não pode virar um tempo esgotado sem explicação.
 */
import { test as playwrightTest } from '@playwright/test';
import { recordOpenDialogs } from './dialogs.js';

export { expect } from '@playwright/test';

export const test = playwrightTest.extend({
  context: async ({ context }, use) => {
    await recordOpenDialogs(context);
    await use(context);
  },
});
