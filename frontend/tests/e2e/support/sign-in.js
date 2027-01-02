/**
 * O login das pessoas sintéticas do realm local, para os testes que rodam contra a aplicação real e
 * o provedor de identidade real (o projeto `runtime`).
 *
 * As pessoas são as que o realm local declara (infra/keycloak/realm/nexus-realm.json); não existem
 * em mais lugar nenhum. A senha delas vem de NEXUS_SYNTHETIC_USER_PASSWORD (está no `.env`). Ela é
 * digitada no formulário do próprio provedor, na origem do provedor, e nunca é impressa, registrada
 * em log nem anexada a um relatório.
 */
import { expect } from '@playwright/test';

/**
 * @typedef {object} SyntheticPerson
 * @property {string} username o nome digitado no provedor
 * @property {string} name o nome de exibição que o provedor envia, como a interface o mostra
 * @property {string} email o endereço da conta, o que precisa receber um convite
 */

/** @type {SyntheticPerson} */
export const ANA = {
  username: 'ana.synthetic',
  name: 'Ana Synthetic',
  email: 'ana.synthetic@example.test',
};

/** @type {SyntheticPerson} */
export const BRUNO = {
  username: 'bruno.synthetic',
  name: 'Bruno Synthetic',
  email: 'bruno.synthetic@example.test',
};

/** @type {SyntheticPerson} */
export const CARLA = {
  username: 'carla.synthetic',
  name: 'Carla Synthetic',
  email: 'carla.synthetic@example.test',
};

const PASSWORD = process.env.NEXUS_SYNTHETIC_USER_PASSWORD ?? '';

/**
 * Para onde a página de início manda uma pessoa conectada, conforme quantas organizações ela tem
 * (veja src/features/home/start-destination.js). Um login termina quando o navegador está em uma
 * delas: a própria página de início (`/home`) não mostra nada e é deixada na hora.
 */
const DESTINATIONS = ['/overview', '/organizations', '/new-organization'];

/**
 * Espera até a página estar na página da aplicação a que o login leva.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
export function arrival(page) {
  return page.waitForURL((url) => DESTINATIONS.includes(url.pathname));
}

/**
 * Preenche o formulário de login do provedor na página que o está mostrando.
 *
 * @param {import('@playwright/test').Page} page uma página no formulário de login do provedor
 * @param {SyntheticPerson} person quem entra
 * @returns {Promise<void>} termina quando o formulário foi enviado
 */
async function submitProviderForm(page, person) {
  expect(PASSWORD, 'NEXUS_SYNTHETIC_USER_PASSWORD must be set (it is in .env)').not.toBe('');
  await page.locator('#username').fill(person.username);
  await page.locator('#password').fill(PASSWORD);
  await page.locator('#kc-login').click();
}

/**
 * Entra pelo formulário do provedor de identidade, a partir da página de entrada.
 *
 * @param {import('@playwright/test').Page} page uma página de um navegador que não tem sessão
 * @param {SyntheticPerson} [person] quem entra; sem ela, a Ana
 * @returns {Promise<void>} termina quando o navegador voltou à aplicação, na página que a de início
 *   escolheu para esta pessoa
 */
export async function signIn(page, person = ANA) {
  await page.goto('/');
  await page.getByRole('link', { name: 'Entrar' }).first().click();
  // A página do próprio provedor, na origem dele: a aplicação nunca vê a senha.
  await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/auth/);
  await submitProviderForm(page, person);
  await arrival(page);
}

/**
 * Acompanha um login já iniciado em uma página (uma aba aberta por um link de entrar em outra aba)
 * até a página da aplicação a que ele leva.
 *
 * O provedor mantém a própria sessão, e por isso normalmente devolve o navegador na hora, sem
 * perguntar nada; quando essa sessão também acabou, ou nunca existiu neste navegador, ele mostra o
 * formulário, que então é preenchido.
 *
 * @param {import('@playwright/test').Page} page uma página que foi mandada para a rota de login
 * @param {SyntheticPerson} [person] quem entra quando o provedor pergunta; sem ela, a Ana
 * @returns {Promise<void>} termina quando a página está na aplicação
 */
export async function finishSignIn(page, person = ANA) {
  const form = page.locator('#kc-login');
  await Promise.race([arrival(page), form.waitFor()]);
  if (await form.isVisible()) {
    await submitProviderForm(page, person);
    await arrival(page);
  }
}
