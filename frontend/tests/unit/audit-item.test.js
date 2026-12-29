/**
 * How the item of an event is written: by the name of the person when it is a person, by the end
 * of the identifier otherwise, and never by a code of the backend.
 */
import { describe, expect, it } from 'vitest';
import { describeItem, personOf } from '../../src/features/audit/audit-item.js';

const PORTAL = 'd1000000-0000-4000-8000-00000000a1b2';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const nameOf = (id) => (id === ANA ? 'Ana Souza' : 'Pessoa (final)');

describe('describeItem', () => {
  it.each([
    ['organization', PORTAL, 'Organização'],
    ['membership', ANA, 'Membro: Ana Souza'],
    ['invitation', PORTAL, 'Convite (final a1b2)'],
    ['project', PORTAL, 'Projeto (final a1b2)'],
    ['project_member', `${PORTAL}:${ANA}`, 'Participante: Ana Souza (projeto final a1b2)'],
    ['task', PORTAL, 'Tarefa (final a1b2)'],
    ['subscription', PORTAL, 'Plano (final a1b2)'],
  ])('writes an item of type %s', (resourceType, resourceId, text) => {
    expect(describeItem({ resourceType, resourceId }, nameOf)).toBe(text);
  });

  it('says that it does not know a type, without showing its code', () => {
    const text = describeItem({ resourceType: 'payment', resourceId: PORTAL }, nameOf);

    expect(text).toBe('Tipo de item que esta tela ainda não conhece');
  });

  it('writes only the type when the event brings no identifier', () => {
    expect(describeItem({ resourceType: 'task', resourceId: null }, nameOf)).toBe('Tarefa');
    expect(describeItem({ resourceType: 'membership', resourceId: undefined }, nameOf)).toBe(
      'Membro',
    );
  });

  it('never writes half of a participant whose identifier has only the project', () => {
    expect(describeItem({ resourceType: 'project_member', resourceId: PORTAL }, nameOf)).toBe(
      'Participante (projeto final a1b2)',
    );
  });
});

describe('personOf', () => {
  it('is the person of a membership and of a participant', () => {
    expect(personOf({ resourceType: 'membership', resourceId: ANA })).toBe(ANA);
    expect(personOf({ resourceType: 'project_member', resourceId: `${PORTAL}:${ANA}` })).toBe(ANA);
  });

  it.each([
    ['project', PORTAL],
    ['task', PORTAL],
    ['invitation', PORTAL],
    ['project_member', PORTAL],
    ['membership', null],
    [null, null],
  ])('is nobody for %s with %s', (resourceType, resourceId) => {
    expect(personOf({ resourceType, resourceId })).toBeNull();
  });
});
