/**
 * O tamanho que a página de entrada declara para cada imagem é o do arquivo.
 *
 * `width` e `height` reservam o espaço antes de a imagem chegar, e a largura em `srcset` decide qual
 * arquivo o navegador baixa. As duas coisas são digitadas no documento, e as imagens são refeitas por
 * um script (tests/captures/landing-images.js): sem esta conferência, uma captura de outro tamanho
 * deformaria a figura ou moveria a página sem que nada acusasse.
 *
 * Roda no ambiente Node: lê arquivos do projeto e não precisa de DOM.
 *
 * @vitest-environment node
 */
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const file = (path) => fileURLToPath(new URL(`../../${path}`, import.meta.url));
const DIRECTORY = 'src/features/entry/images';
const landing = readFileSync(file('index.html'), 'utf8');

/**
 * A largura e a altura de um WebP no formato estendido, que é o que o navegador grava: dois números
 * de 24 bits no cabeçalho `VP8X`, cada um guardado como o valor menos um (RFC 9649).
 */
function sizeOf(name) {
  const bytes = readFileSync(file(`${DIRECTORY}/${name}`));
  expect(bytes.toString('latin1', 8, 16), `${name} is an extended WebP`).toBe('WEBPVP8X');
  return { width: bytes.readUIntLE(24, 3) + 1, height: bytes.readUIntLE(27, 3) + 1 };
}

/**
 * As marcações de imagem da página que usam a pasta das capturas. Um `>` dentro de aspas não fecha a
 * marcação: `sizes` e `media` comparam larguras com ele.
 */
const images = [...landing.matchAll(/<(?:img|source)\b(?:"[^"]*"|[^">])*>/g)]
  .map(([markup]) => markup)
  .filter((markup) => markup.includes(`${DIRECTORY}/`));

const numberOf = (markup, attribute) =>
  Number(markup.match(new RegExp(`\\s${attribute}="(\\d+)"`))?.[1]);

describe('the screens on the landing page', () => {
  it('declare the size of the largest file each one may show', () => {
    expect(images.length).toBeGreaterThan(0);
    for (const markup of images) {
      const sizes = [...markup.matchAll(/images\/([\w-]+\.webp)/g)].map(([, name]) => sizeOf(name));
      const largest = sizes.reduce((one, other) => (other.width > one.width ? other : one));

      expect({ width: numberOf(markup, 'width'), height: numberOf(markup, 'height') }).toEqual(
        largest,
      );
    }
  });

  it('name the real width of each file the browser may choose', () => {
    const candidates = [...landing.matchAll(/images\/([\w-]+\.webp)\s+(\d+)w/g)];

    // Duas larguras para cada uma das quatro telas do computador.
    expect(candidates).toHaveLength(8);
    for (const [, name, width] of candidates) {
      expect(sizeOf(name).width, name).toBe(Number(width));
    }
  });

  it('use every file of the folder, and only files that exist', () => {
    const used = new Set([...landing.matchAll(/images\/([\w-]+\.webp)/g)].map(([, name]) => name));

    expect([...used].sort()).toEqual(readdirSync(file(DIRECTORY)).sort());
  });

  it('wait to load until they are near the screen, except the first one', () => {
    const eager = images.filter(
      (markup) => markup.startsWith('<img') && !markup.includes('loading="lazy"'),
    );

    expect(eager).toHaveLength(1);
    expect(eager[0]).toContain('dashboard');
  });
});
