/**
 * O vocabulário dos filtros de auditoria contra o contrato: um tipo ou uma ação que o backend passa
 * a registrar reprova aqui até alguém decidir como é nomeado na tela.
 */
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  RESOURCE_TYPES,
  isItemOf,
  resourceTypeOf,
  resourceTypeOfAction,
} from '../../src/features/audit/audit-catalog.js';

const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';

/**
 * Os valores que o contrato lista para uma propriedade de um evento, tirados do próprio documento
 * OpenAPI.
 */
function contractValues(property) {
  const contract = readFileSync(resolve(process.cwd(), '../openapi/nexus-api.yaml'), 'utf8');
  const [, schema] = contract.split('\n    AuditEventResponse:\n');
  const [, declaration] = `\n${schema}`.split(`\n        ${property}:\n`);
  // A lista de uma propriedade termina onde começa a próxima linha no nível dela, ou acima.
  const [body] = declaration.split(/\n {0,8}\S/);
  return [...body.matchAll(/^ {10}- (\S+)$/gm)].map(([, value]) => value);
}

describe('RESOURCE_TYPES', () => {
  it('has exactly the types of the contract', () => {
    const types = contractValues('resourceType');

    expect(types.length).toBeGreaterThan(5);
    expect(RESOURCE_TYPES.map(({ code }) => code).sort()).toEqual([...types].sort());
  });

  it('has exactly the actions of the contract, each under one type', () => {
    const actions = contractValues('action');
    const offered = RESOURCE_TYPES.flatMap((type) => Object.keys(type.actions));

    expect(actions.length).toBeGreaterThan(20);
    expect([...offered].sort()).toEqual([...actions].sort());
  });

  it('gives a different name to every type and to every action, and never a code', () => {
    const names = [
      ...RESOURCE_TYPES.map(({ filter }) => filter),
      ...RESOURCE_TYPES.flatMap(({ actions }) => Object.values(actions)),
    ];

    expect(new Set(names).size).toBe(names.length);
    for (const name of names) {
      expect(name).toMatch(/^[A-ZÇÃÁÉÍÓÚ][^._]+$/);
    }
  });

  it('has nothing financial: the general trail carries none of it', () => {
    expect(JSON.stringify(RESOURCE_TYPES)).not.toMatch(
      /pagamento|cobran|cart[aã]o|pix|R\$|payment|charge/i,
    );
  });
});

describe('resourceTypeOf and resourceTypeOfAction', () => {
  it('find the type by its code and by one of its actions', () => {
    expect(resourceTypeOf('task').filter).toBe('Tarefas');
    expect(resourceTypeOfAction('invitation.revoked').code).toBe('invitation');
    expect(resourceTypeOfAction('project.member_assigned').code).toBe('project_member');
  });

  it.each(['payment', 'constructor', 'toString', '', null, undefined, 7])(
    'find nothing for %j',
    (value) => {
      expect(resourceTypeOf(value)).toBeNull();
      expect(resourceTypeOfAction(value)).toBeNull();
    },
  );
});

describe('isItemOf', () => {
  const project = resourceTypeOf('project');
  const participant = resourceTypeOf('project_member');

  it('takes one identifier for an item, and two for a participant of a project', () => {
    expect(isItemOf(project, PORTAL)).toBe(true);
    expect(isItemOf(participant, `${PORTAL}:${ANA}`)).toBe(true);
  });

  it.each([
    [project, `${PORTAL}:${ANA}`],
    [participant, PORTAL],
    [participant, `${PORTAL}:${ANA}:${ANA}`],
    [participant, `${PORTAL}:`],
    [project, 'portal'],
    [project, ''],
    [project, null],
    [project, undefined],
  ])('refuses what has another form (%#)', (type, value) => {
    expect(isItemOf(type, value)).toBe(false);
  });
});
