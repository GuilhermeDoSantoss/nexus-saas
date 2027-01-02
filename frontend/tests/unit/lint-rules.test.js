/**
 * As regras de lint que guardam as decisões de segurança do ADR-010 também precisam ser provadas:
 * uma regra que deixasse de casar em silêncio deixaria a violação passar com o pipeline verde. Cada
 * caso passa pelo lint um trecho como se fosse um arquivo do projeto e espera que a regra o aponte.
 *
 * Roda no ambiente Node: lê arquivos do projeto e não precisa de DOM.
 *
 * @vitest-environment node
 */
import { ESLint } from 'eslint';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const root = fileURLToPath(new URL('../../', import.meta.url));
const eslint = new ESLint({ cwd: root });

/** Os ids das regras apontadas para `code` quando ele passa pelo lint como o arquivo `filePath`. */
async function violations(code, filePath) {
  const [result] = await eslint.lintText(code, { filePath: `${root}${filePath}` });
  return result.messages.map((message) => message.ruleId);
}

const FEATURE = 'src/features/home/example.js';

describe('lint rules of the interface', () => {
  it.each([
    ['target.innerHTML = name;'],
    ['target.outerHTML = name;'],
    ["target.insertAdjacentHTML('beforeend', name);"],
    ['document.write(name);'],
  ])('reject an HTML string becoming DOM: %s', async (snippet) => {
    const code = `const target = document.body; const name = document.title; ${snippet}`;

    expect(await violations(code, FEATURE)).toContain('no-restricted-syntax');
  });

  it.each([
    ["node.setAttribute('onclick', 'run()');"],
    ["node.setAttribute('style', 'color: red');"],
  ])('reject inline handlers and inline styles: %s', async (snippet) => {
    expect(await violations(`const node = document.body; ${snippet}`, FEATURE)).toContain(
      'no-restricted-syntax',
    );
  });

  it.each([
    ["localStorage.setItem('token', 'x');", 'no-restricted-globals'],
    ["sessionStorage.setItem('token', 'x');", 'no-restricted-globals'],
    ["window.localStorage.setItem('token', 'x');", 'no-restricted-properties'],
    ["window.sessionStorage.getItem('token');", 'no-restricted-properties'],
  ])('reject web storage: %s', async (snippet, rule) => {
    expect(await violations(snippet, FEATURE)).toContain(rule);
  });

  it('reject fetch outside the shared client', async () => {
    expect(await violations("await fetch('/app/api/v1/session');", FEATURE)).toContain(
      'no-restricted-globals',
    );
    expect(await violations("await window.fetch('/app/api/v1/session');", FEATURE)).toContain(
      'no-restricted-properties',
    );
  });

  it('allow fetch inside the shared client, and still no web storage there', async () => {
    const client = 'src/shared/api/example.js';

    expect(await violations("await fetch('/app/api/v1/session');", client)).toEqual([]);
    expect(await violations("localStorage.setItem('token', 'x');", client)).toContain(
      'no-restricted-globals',
    );
  });

  it.each([
    ["eval('1 + 1');", 'no-eval'],
    ["new Function('return 1')();", 'no-new-func'],
  ])('reject dynamic code: %s', async (snippet, rule) => {
    expect(await violations(snippet, FEATURE)).toContain(rule);
  });

  it('reject console output of the product code', async () => {
    expect(await violations("console.log('session', 1);", FEATURE)).toContain('no-console');
  });
});

describe('direction of the imports', () => {
  const importing = (specifier) => `import { x } from '${specifier}'; export const y = x;`;

  it.each([
    ['a sibling feature', '../entry/entry-page.js'],
    ['a sibling feature through the source root', '../../features/entry/entry-page.js'],
    ['a file above the source tree', '../../../vite.config.js'],
    ['a path from the root of the server', '/src/features/entry/entry-page.js'],
  ])('reject a feature importing %s', async (_case, specifier) => {
    expect(await violations(importing(specifier), FEATURE)).toContain('no-restricted-imports');
  });

  it.each([
    ['its own folder', './home-sections.js'],
    ['a shared component', '../../shared/components/toast.js'],
    ['the shared client', '../../shared/api/session-api.js'],
    ['a package', 'lucide'],
    ['a file of a package', 'bootstrap/js/src/modal.js'],
  ])('allow a feature importing %s', async (_case, specifier) => {
    expect(await violations(importing(specifier), FEATURE)).toEqual([]);
  });

  it.each([
    ['a component', 'src/shared/components/example.js', '../../features/home/home-page.js'],
    ['the client', 'src/shared/api/example.js', '../../features/home/home-page.js'],
    ['a utility', 'src/shared/utils/example.js', '../../features/entry/entry-page.js'],
  ])('reject %s of shared importing a feature', async (_case, file, specifier) => {
    expect(await violations(importing(specifier), file)).toContain('no-restricted-imports');
  });

  it('reject the API layer importing a component, and allow the opposite', async () => {
    expect(
      await violations(importing('../components/toast.js'), 'src/shared/api/example.js'),
    ).toContain('no-restricted-imports');
    expect(
      await violations(importing('../api/http-client.js'), 'src/shared/components/example.js'),
    ).toEqual([]);
  });

  it('allow shared code importing shared code and packages', async () => {
    const component = 'src/shared/components/example.js';

    expect(await violations(importing('../utils/dom.js'), component)).toEqual([]);
    expect(await violations(importing('./icon.js'), component)).toEqual([]);
    expect(await violations(importing('lucide'), component)).toEqual([]);
    expect(
      await violations(importing('../utils/cancellation.js'), 'src/shared/api/example.js'),
    ).toEqual([]);
  });
});
