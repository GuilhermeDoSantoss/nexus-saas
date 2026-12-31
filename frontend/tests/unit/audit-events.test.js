/**
 * Os eventos da trilha de auditoria em palavras: toda ação do contrato tem uma frase, ninguém vê um
 * código, e um evento só leva a um projeto que ele de fato nomeia.
 */
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  KNOWN_ACTIONS,
  actorName,
  describeAction,
  personName,
  projectOf,
} from '../../src/shared/utils/audit-events.js';

const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const BIA = '6b2f1d3e-8c4e-4d9b-8f70-2e3d4c5b6a71';
const PORTAL = 'd1000000-0000-4000-8000-000000000001';

const event = (overrides = {}) => ({
  id: 'e1000000-0000-4000-8000-000000000001',
  occurredAt: '2027-01-20T12:00:00Z',
  action: 'project.created',
  resourceType: 'project',
  resourceId: PORTAL,
  actor: { kind: 'IDENTITY', identityId: ANA, currentDisplayName: 'Ana Souza' },
  previousRole: null,
  newRole: null,
  ...overrides,
});

/** As ações que o contrato lista para um evento, lidas do próprio documento OpenAPI. */
function contractActions() {
  const contract = readFileSync(resolve(process.cwd(), '../openapi/nexus-api.yaml'), 'utf8');
  const [, schema] = contract.split('\n    AuditEventResponse:\n');
  // A primeira propriedade do schema é `action`; a lista termina onde a próxima começa.
  const [action] = schema.split('\n        actor:');
  return [...action.matchAll(/^ {10}- (\S+)$/gm)].map(([, code]) => code);
}

describe('the catalog of actions', () => {
  it('has words for exactly the actions of the contract', () => {
    const actions = contractActions();

    expect(actions.length).toBeGreaterThan(20);
    expect([...KNOWN_ACTIONS].sort()).toEqual([...actions].sort());
  });

  it('never shows a code, for a known action or for one it does not know', () => {
    for (const action of [...KNOWN_ACTIONS, 'payment.confirmed', 'constructor']) {
      expect(describeAction(event({ action }))).toMatch(/^[a-zçãáéíóú]+ [^._]+$/i);
    }
    expect(describeAction(event({ action: 'payment.confirmed' }))).toBe(
      'fez uma ação que esta tela ainda não sabe descrever',
    );
    expect(describeAction(event({ action: 'constructor' }))).toBe(
      'fez uma ação que esta tela ainda não sabe descrever',
    );
  });
});

describe('describeAction', () => {
  const membership = (overrides) =>
    event({ resourceType: 'membership', resourceId: BIA, ...overrides });

  it('names the roles of a change of role', () => {
    const change = { action: 'membership.role_changed', previousRole: 'MEMBER', newRole: 'ADMIN' };

    expect(describeAction(membership(change))).toBe(
      'alterou o papel de uma pessoa, de Membro para Administrador',
    );
    expect(describeAction(membership({ ...change, resourceId: ANA }))).toBe(
      'alterou o próprio papel, de Membro para Administrador',
    );
  });

  it('says only that a role changed when the event does not carry both', () => {
    expect(describeAction(membership({ action: 'membership.role_changed' }))).toBe(
      'alterou o papel de uma pessoa',
    );
  });

  it('tells leaving from being removed', () => {
    const removal = { action: 'membership.removed' };

    expect(describeAction(membership(removal))).toBe('removeu uma pessoa da organização');
    expect(describeAction(membership({ ...removal, resourceId: ANA }))).toBe('saiu da organização');
  });

  it.each([
    ['project.member_assigned', 'adicionou uma pessoa a um projeto', 'entrou em um projeto'],
    ['project.member_unassigned', 'retirou uma pessoa de um projeto', 'saiu de um projeto'],
  ])('tells whoever did it to themselves in %s', (action, toAnother, toThemselves) => {
    const participant = (person) =>
      event({ action, resourceType: 'project_member', resourceId: `${PORTAL}:${person}` });

    expect(describeAction(participant(BIA))).toBe(toAnother);
    expect(describeAction(participant(ANA))).toBe(toThemselves);
  });

  it('does not take the operator, who has no identity, for the person of the event', () => {
    const operator = { kind: 'PLATFORM_OPERATOR', identityId: null, currentDisplayName: null };

    expect(
      describeAction(
        membership({ action: 'membership.removed', actor: operator, resourceId: null }),
      ),
    ).toBe('removeu uma pessoa da organização');
  });
});

describe('actorName', () => {
  it('is the current name of the person', () => {
    expect(actorName(event(), BIA)).toBe('Ana Souza');
  });

  it('is "Você" for the person looking at the screen', () => {
    expect(actorName(event(), ANA)).toBe('Você');
  });

  it.each([[null], [''], ['   '], [undefined]])(
    'tells unnamed people apart by the end of the identifier (name %j)',
    (currentDisplayName) => {
      const actor = { kind: 'IDENTITY', identityId: ANA, currentDisplayName };

      expect(actorName(event({ actor }), BIA)).toBe('Pessoa (final 5f60)');
    },
  );

  it('names the team that operates the platform, and never a login', () => {
    const actor = { kind: 'PLATFORM_OPERATOR', identityId: null, currentDisplayName: null };

    expect(actorName(event({ actor }), ANA)).toBe('A equipe que opera o Nexus');
  });

  it.each([
    ['subscription.activated', 'O Nexus ativou o plano PRO'],
    ['subscription.expired', 'O Nexus encerrou o plano PRO no fim do período'],
  ])('is the platform for %s, which nobody did, and not an unidentified person', (action, said) => {
    const actor = { kind: 'SYSTEM', identityId: null, currentDisplayName: null };
    const ofThePlan = event({ action, resourceType: 'subscription', actor });

    expect(`${actorName(ofThePlan, ANA)} ${describeAction(ofThePlan)}`).toBe(said);
    expect(projectOf(ofThePlan)).toBeNull();
  });

  it('tells who interrupted the plan, and nothing about the money that left', () => {
    const actor = { kind: 'PLATFORM_OPERATOR', identityId: null, currentDisplayName: null };
    const interruption = event({
      action: 'subscription.suspended',
      resourceType: 'subscription',
      actor,
    });

    expect(`${actorName(interruption, ANA)} ${describeAction(interruption)}`).toBe(
      'A equipe que opera o Nexus interrompeu o plano PRO',
    );
  });

  it('says so when the event names nobody, even to a session without an identity', () => {
    expect(actorName(event({ actor: undefined }), undefined)).toBe('Pessoa não identificada');
  });
});

describe('personName', () => {
  it('is the current name, without the spaces around it', () => {
    expect(personName({ identityId: ANA, currentDisplayName: ' Ana Souza ' }, 'ninguém')).toBe(
      'Ana Souza',
    );
  });

  it('is the end of the identifier for somebody without a name', () => {
    expect(personName({ identityId: ANA, currentDisplayName: null }, 'ninguém')).toBe(
      'Pessoa (final 5f60)',
    );
  });

  it.each([[null], [undefined], [{}], [{ identityId: null, currentDisplayName: '  ' }]])(
    'is what the caller says when nobody is named (%j)',
    (person) => {
      expect(personName(person, 'uma pessoa')).toBe('uma pessoa');
    },
  );
});

describe('projectOf', () => {
  it('is the project of an event of a project or of its participants', () => {
    expect(projectOf(event())).toBe(PORTAL);
    expect(
      projectOf(event({ resourceType: 'project_member', resourceId: `${PORTAL}:${BIA}` })),
    ).toBe(PORTAL);
  });

  it.each([
    ['a task, whose event does not name the project', 'task', PORTAL],
    ['a membership', 'membership', BIA],
    ['an identifier with another form', 'project', '../usage'],
    ['a participant without a project', 'project_member', `:${BIA}`],
    ['no identifier', 'project', null],
  ])('is null for %s', (_, resourceType, resourceId) => {
    expect(projectOf(event({ resourceType, resourceId }))).toBeNull();
  });
});
