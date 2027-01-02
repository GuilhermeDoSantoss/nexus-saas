/**
 * O que é feito de um formulário quando outra pessoa mudou o que ele edita: nada do que foi
 * digitado se perde, e nada do que outra pessoa fez é sobrescrito sem que a pessoa o veja.
 */
import { describe, expect, it } from 'vitest';
import { changedFields, mergeWithCurrent } from '../../src/shared/utils/version-merge.js';

const FIELDS = ['name', 'description'];
const BASE = { name: 'Portal do cliente', description: 'Entregas.' };

describe('mergeWithCurrent', () => {
  it('takes the current value of a field the person did not touch', () => {
    const merge = mergeWithCurrent({
      fields: FIELDS,
      base: BASE,
      typed: { name: 'Portal 2.0', description: 'Entregas.' },
      current: { name: 'Portal do cliente', description: 'Entregas e prazos.' },
    });

    expect(merge.values).toEqual({ name: 'Portal 2.0', description: 'Entregas e prazos.' });
    expect(merge.adopted).toEqual(['description']);
    expect(merge.conflicts).toEqual([]);
  });

  it('keeps what the person wrote and reports the conflict when both changed a field', () => {
    const merge = mergeWithCurrent({
      fields: FIELDS,
      base: BASE,
      typed: { name: 'Portal 2.0', description: 'Entregas.' },
      current: { name: 'Portal de clientes', description: 'Entregas.' },
    });

    expect(merge.values).toEqual({ name: 'Portal 2.0', description: 'Entregas.' });
    expect(merge.adopted).toEqual([]);
    expect(merge.conflicts).toEqual([
      { field: 'name', mine: 'Portal 2.0', theirs: 'Portal de clientes' },
    ]);
  });

  it('reports a conflict and an adoption in the same merge, each for its field', () => {
    const merge = mergeWithCurrent({
      fields: FIELDS,
      base: BASE,
      typed: { name: 'Portal 2.0', description: 'Entregas.' },
      current: { name: 'Portal de clientes', description: null },
    });

    expect(merge.values).toEqual({ name: 'Portal 2.0', description: null });
    expect(merge.adopted).toEqual(['description']);
    expect(merge.conflicts.map(({ field }) => field)).toEqual(['name']);
  });

  it('sees no conflict when both arrived at the same value', () => {
    const merge = mergeWithCurrent({
      fields: FIELDS,
      base: BASE,
      typed: { name: 'Portal de clientes', description: 'Entregas.' },
      current: { name: 'Portal de clientes', description: 'Entregas.' },
    });

    expect(merge.values).toEqual({ name: 'Portal de clientes', description: 'Entregas.' });
    expect(merge.adopted).toEqual([]);
    expect(merge.conflicts).toEqual([]);
  });

  it('keeps a removal the person made when somebody else rewrote the same field', () => {
    const merge = mergeWithCurrent({
      fields: FIELDS,
      base: BASE,
      typed: { name: 'Portal do cliente', description: null },
      current: { name: 'Portal do cliente', description: 'Outra descrição.' },
    });

    expect(merge.values.description).toBeNull();
    expect(merge.conflicts).toEqual([
      { field: 'description', mine: null, theirs: 'Outra descrição.' },
    ]);
  });

  it('changes nothing when the current version differs in no field of the form', () => {
    const typed = { name: 'Portal 2.0', description: 'Entregas.' };

    const merge = mergeWithCurrent({ fields: FIELDS, base: BASE, typed, current: BASE });

    expect(merge).toEqual({ values: typed, adopted: [], conflicts: [] });
  });

  it('looks only at the fields of the form', () => {
    const merge = mergeWithCurrent({
      fields: ['name'],
      base: { ...BASE, status: 'ACTIVE' },
      typed: { name: 'Portal do cliente' },
      current: { ...BASE, status: 'ARCHIVED' },
    });

    expect(merge.values).toEqual({ name: 'Portal do cliente' });
    expect(merge.adopted).toEqual([]);
  });
});

describe('changedFields', () => {
  it('answers only the fields that differ from the version the form was opened with', () => {
    expect(
      changedFields({
        fields: FIELDS,
        base: BASE,
        typed: { name: 'Portal 2.0', description: 'Entregas.' },
      }),
    ).toEqual({ name: 'Portal 2.0' });
  });

  it('carries a removal as null, which is how the API names it', () => {
    expect(
      changedFields({
        fields: FIELDS,
        base: BASE,
        typed: { name: 'Portal do cliente', description: null },
      }),
    ).toEqual({ description: null });
  });

  it('answers nothing when nothing changed', () => {
    expect(changedFields({ fields: FIELDS, base: BASE, typed: { ...BASE } })).toEqual({});
  });

  it('after a merge, sends the conflict and never the field that was adopted', () => {
    const current = { name: 'Portal de clientes', description: 'Entregas e prazos.' };
    const { values } = mergeWithCurrent({
      fields: FIELDS,
      base: BASE,
      typed: { name: 'Portal 2.0', description: 'Entregas.' },
      current,
    });

    // A versão atual é a nova base: o próximo salvamento é o deliberado.
    expect(changedFields({ fields: FIELDS, base: current, typed: values })).toEqual({
      name: 'Portal 2.0',
    });
  });
});
