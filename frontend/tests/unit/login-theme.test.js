/**
 * A aparência das páginas de entrar e sair é a do produto.
 *
 * O provedor de identidade serve a própria folha de estilo, com uma cópia dos tokens, das fontes e do
 * símbolo que a página usa (infra/keycloak/themes/nexus). Uma cópia envelhece em silêncio: este teste
 * reprova quando a cor, a medida ou o desenho muda de um lado só, e quando o realm deixa de usar o
 * tema.
 *
 * Roda no ambiente Node: lê arquivos do projeto e não precisa de DOM.
 *
 * @vitest-environment node
 */
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const at = (path) => fileURLToPath(new URL(`../../${path}`, import.meta.url));
const read = (path) => readFileSync(at(path));
const text = (path) => read(path).toString('utf8');

const THEMES = '../infra/keycloak/themes';
const LOGIN = `${THEMES}/nexus/login`;
const realm = JSON.parse(text('../infra/keycloak/realm/nexus-realm.json'));
const stylesheet = text(`${LOGIN}/resources/css/nexus.css`);

/** Os tokens `--nx-*` que uma folha declara, com os valores sem diferença de quebra de linha. */
function tokensOf(css) {
  const declarations = css
    .replaceAll(/\/\*[\s\S]*?\*\//g, '')
    .matchAll(/(--nx-[\w-]+)\s*:\s*([^;]+);/g);
  return new Map([...declarations].map(([, name, value]) => [name, value.replaceAll(/\s+/g, ' ')]));
}

describe('the sign-in pages of the identity provider', () => {
  it('use the theme of the product, in Portuguese', () => {
    expect(readdirSync(at(THEMES))).toContain(realm.loginTheme);
    expect(realm.internationalizationEnabled).toBe(true);
    expect(realm.supportedLocales).toEqual(['pt-BR']);
    expect(realm.defaultLocale).toBe('pt-BR');
    expect(text('../compose.yaml')).toContain(
      `./infra/keycloak/themes/${realm.loginTheme}:/opt/keycloak/themes/${realm.loginTheme}:ro`,
    );
  });

  it('change the look only: no page of the provider is replaced by a copy', () => {
    const files = readdirSync(at(LOGIN), { recursive: true }).map(String);

    expect(files.filter((name) => /\.(?:ftl|js|html)$/.test(name))).toEqual([]);
    expect(text(`${LOGIN}/theme.properties`)).toMatch(/^parent=keycloak\.v2$/m);
  });

  it('declare each token with the value it has in the interface', () => {
    const product = tokensOf(text('src/shared/styles/tokens.css'));
    const theme = tokensOf(stylesheet);

    expect(theme.size).toBeGreaterThan(0);
    for (const [name, value] of theme) {
      expect(value, name).toBe(product.get(name));
    }
  });

  it('use no colour outside the tokens, and no token they do not declare', () => {
    const rules = stylesheet
      .replaceAll(/\/\*[\s\S]*?\*\//g, '')
      .replaceAll(/--nx-[\w-]+\s*:[^;]+;/g, '');
    const declared = tokensOf(stylesheet);

    expect(rules.match(/#[\da-f]{3,8}\b|\brgba?\(|\bhsla?\(/gi)).toBeNull();
    for (const [, name] of stylesheet.matchAll(/var\((--nx-[\w-]+)\)/g)) {
      expect(declared.has(name), name).toBe(true);
    }
  });

  it('show the same mark, pattern and fonts as the interface', () => {
    const copies = [
      ['img/nexus-mark.svg', 'src/shared/brand/nexus-mark.svg'],
      ['img/node-field.svg', 'src/shared/brand/node-field.svg'],
      [
        'fonts/inter-latin-wght-normal.woff2',
        'node_modules/@fontsource-variable/inter/files/inter-latin-wght-normal.woff2',
      ],
      [
        'fonts/sora-latin-wght-normal.woff2',
        'node_modules/@fontsource-variable/sora/files/sora-latin-wght-normal.woff2',
      ],
      ['fonts/inter-LICENSE.txt', 'node_modules/@fontsource-variable/inter/LICENSE'],
      ['fonts/sora-LICENSE.txt', 'node_modules/@fontsource-variable/sora/LICENSE'],
    ];

    for (const [copy, original] of copies) {
      expect(read(`${LOGIN}/resources/${copy}`).equals(read(original)), copy).toBe(true);
    }
  });

  it('ask nothing from another origin', () => {
    const addresses = [...stylesheet.matchAll(/url\(\s*['"]?([^'")]+)/g)].map(([, url]) => url);

    expect(addresses).not.toHaveLength(0);
    expect(addresses.filter((url) => !url.startsWith('../'))).toEqual([]);
    expect(stylesheet).not.toContain('@import');
  });
});
