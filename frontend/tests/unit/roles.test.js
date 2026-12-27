/**
 * The five roles in the words of the interface.
 *
 * The landing page explains the roles to a visitor, and the internal pages name the role of the
 * signed-in person. They must say the same thing: the texts of roles.js are compared here with the
 * ones written in index.html, so a change on one side alone fails this test.
 *
 * Runs in the Node environment: it reads a file of the project and needs no DOM.
 *
 * @vitest-environment node
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { ROLE_CODES, describeRole } from '../../src/shared/utils/roles.js';

const landing = readFileSync(fileURLToPath(new URL('../../index.html', import.meta.url)), 'utf8');

/** The roles of the landing page, in order: name and explanation, with the line breaks folded. */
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
