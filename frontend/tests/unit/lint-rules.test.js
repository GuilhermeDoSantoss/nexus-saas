/**
 * The lint rules that guard the security decisions of ADR-010 must themselves be proven: a rule
 * that silently stopped matching would let the violation through with a green pipeline. Each case
 * lints a snippet as if it were a file of the project and expects the rule to report it.
 *
 * Runs in the Node environment: it reads files of the project and needs no DOM.
 *
 * @vitest-environment node
 */
import { ESLint } from 'eslint';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const root = fileURLToPath(new URL('../../', import.meta.url));
const eslint = new ESLint({ cwd: root });

/** Rule ids reported for `code` when it is linted as the file `filePath`. */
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
