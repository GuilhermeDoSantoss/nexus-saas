/**
 * Recolhe o que uma página escreve no console e toda falha que ela provoca.
 *
 * Uma tela não está pronta porque apareceu: um recurso bloqueado, uma violação da política de
 * conteúdo ou um erro não tratado deixa a página com a aparência certa enquanto algo está quebrado.
 * Os testes chamam `expectClean()` no fim dos caminhos em que nada deveria dar errado.
 */
import { expect } from '@playwright/test';

/**
 * @param {import('@playwright/test').Page} page
 * @returns {{ problems: string[], expectClean: () => void }}
 */
export function watchConsole(page) {
  const problems = [];
  page.on('console', (message) => {
    if (message.type() === 'error' || message.type() === 'warning') {
      problems.push(`${message.type()}: ${message.text()}`);
    }
  });
  page.on('pageerror', (error) => problems.push(`uncaught: ${error.message}`));
  page.on('requestfailed', (request) => {
    // Uma navegação que substitui a página aborta as requisições ainda em andamento; isso não é um
    // defeito.
    if (request.failure()?.errorText !== 'net::ERR_ABORTED') {
      problems.push(`request failed: ${request.url()} ${request.failure()?.errorText}`);
    }
  });
  return { problems, expectClean: () => expect(problems).toEqual([]) };
}
