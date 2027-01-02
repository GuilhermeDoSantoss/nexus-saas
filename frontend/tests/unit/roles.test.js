/**
 * Os cinco papéis nas palavras da interface.
 *
 * A landing page explica os papéis a um visitante, e as páginas internas nomeiam o papel da pessoa
 * conectada. Elas precisam dizer a mesma coisa: os textos de roles.js são comparados aqui com os
 * escritos em index.html, e assim uma mudança em um lado só reprova este teste.
 *
 * Roda no ambiente Node: lê um arquivo do projeto e não precisa de DOM.
 *
 * @vitest-environment node
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { ROLE_CODES, describeRole } from '../../src/shared/utils/roles.js';

const landing = readFileSync(fileURLToPath(new URL('../../index.html', import.meta.url)), 'utf8');

/** Os papéis da landing page, em ordem: nome e explicação, com as quebras de linha desfeitas. */
const landingRoles = [
  ...landing.matchAll(
    /<dt class="nx-entry__role-name">([^<]+)<\/dt>\s*<dd class="nx-entry__role-text">([^<]+)<\/dd>/g,
  ),
].map(([, label, description]) => ({
  label,
  description: description.trim().replace(/\s+/g, ' '),
}));

describe('describeRole', () => {
  it('knows the five roles of the permission matrix, from the most to the least authority', () => {
    expect(ROLE_CODES).toEqual(['OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER']);
  });

  it('says of each role what the landing page says', () => {
    expect(landingRoles).toHaveLength(5);
    expect(ROLE_CODES.map(describeRole)).toEqual(landingRoles);
  });

  it.each(['SUPERUSER', 'owner', '', '__proto__', 'constructor', 'toString', null, undefined, 7])(
    'names a role it does not know (%j) without inventing what it allows',
    (code) => {
      expect(describeRole(code)).toEqual({ label: 'Participante', description: '' });
    },
  );
});
