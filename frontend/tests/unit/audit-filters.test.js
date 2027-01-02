/**
 * O que da trilha de auditoria é pedido: o que um endereço pode escolher, o que uma escolha escreve
 * nele, o período em instantes, e o formulário que aplica tudo de uma vez.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  NOTHING_SELECTED,
  auditFilterForm,
  auditQuery,
  auditSelectionInAddress,
  isFiltered,
  keepAuditSelection,
} from '../../src/features/audit/audit-filters.js';

const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';

afterEach(() => {
  window.history.replaceState(null, '', '/');
  document.body.replaceChildren();
});

describe('auditSelectionInAddress', () => {
  it('chooses nothing when the address names nothing', () => {
    expect(auditSelectionInAddress('?organization=x')).toEqual(NOTHING_SELECTED);
    expect(isFiltered(auditSelectionInAddress(''))).toBe(false);
  });

  it('reads the type, the action, the item and the period', () => {
    const search = `?type=project&action=project.archived&item=${PORTAL}&from=2027-01-01&to=2027-01-31`;

    expect(auditSelectionInAddress(search)).toEqual({
      type: 'project',
      action: 'project.archived',
      item: PORTAL,
      from: '2027-01-01',
      to: '2027-01-31',
    });
    expect(isFiltered(auditSelectionInAddress(search))).toBe(true);
  });

  it('reads an action without its type, one single day, and an item typed in capitals', () => {
    expect(auditSelectionInAddress('?action=task.completed').action).toBe('task.completed');
    expect(auditSelectionInAddress('?from=2027-01-05&to=2027-01-05')).toMatchObject({
      from: '2027-01-05',
      to: '2027-01-05',
    });
    expect(auditSelectionInAddress(`?type=task&item=${PORTAL.toUpperCase()}`).item).toBe(PORTAL);
    expect(auditSelectionInAddress(`?type=project_member&item=${PORTAL}:${ANA}`).item).toBe(
      `${PORTAL}:${ANA}`,
    );
  });

  it.each([
    'type=payment&action=payment.confirmed',
    'type=&action=&item=&from=&to=',
    'type=PROJECT&action=project.ARCHIVED',
    'type=constructor&action=toString',
    // Um item sem tipo, e dias que não existem, não estão escritos como dias ou estão fora da
    // faixa.
    `item=${PORTAL}`,
    'from=2027-02-30&to=2027-13-01',
    'from=01/01/2027&to=hoje',
    'from=1999-12-31&to=2100-01-01',
    'from=2027-01-01T00:00:00Z',
    'from=12027-01-01',
    // Um período que termina antes de começar.
    'from=2027-01-31&to=2027-01-01',
  ])('takes "%s" for no choice at all', (search) => {
    expect(auditSelectionInAddress(`?${search}`)).toEqual(NOTHING_SELECTED);
  });

  it('drops an action of another type and an item its type does not have', () => {
    expect(auditSelectionInAddress('?type=task&action=project.archived')).toEqual({
      ...NOTHING_SELECTED,
      type: 'task',
    });
    expect(auditSelectionInAddress(`?type=project_member&item=${PORTAL}`).item).toBeNull();
    expect(auditSelectionInAddress(`?type=project&item=${PORTAL}:${ANA}`).item).toBeNull();
    // Uma organização só tem a si mesma: o histórico dela é o do tipo.
    expect(auditSelectionInAddress(`?type=organization&item=${PORTAL}`)).toEqual({
      ...NOTHING_SELECTED,
      type: 'organization',
    });
  });
});

describe('keepAuditSelection', () => {
  it('writes the choice in place, keeps the rest of the address and reads back the same', () => {
    window.history.replaceState({ kept: true }, '', '/audit?organization=a');
    const entries = window.history.length;
    const selection = {
      type: 'project_member',
      action: 'project.member_assigned',
      item: `${PORTAL}:${ANA}`,
      from: '2027-01-01',
      to: null,
    };

    keepAuditSelection(selection);

    expect(window.location.pathname).toBe('/audit');
    expect(new URLSearchParams(window.location.search).get('organization')).toBe('a');
    expect(new URLSearchParams(window.location.search).has('to')).toBe(false);
    expect(auditSelectionInAddress()).toEqual(selection);
    expect(window.history.length).toBe(entries);
    expect(window.history.state).toEqual({ kept: true });
  });

  it('takes out of the address what is no longer chosen', () => {
    window.history.replaceState(null, '', '/audit?organization=a&type=task&from=2027-01-01');

    keepAuditSelection(NOTHING_SELECTED);

    expect(window.location.search).toBe('?organization=a');
  });
});

describe.each([
  ['America/Sao_Paulo', '2027-01-01T03:00:00.000Z', '2027-02-01T03:00:00.000Z'],
  ['UTC', '2027-01-01T00:00:00.000Z', '2027-02-01T00:00:00.000Z'],
  ['Pacific/Auckland', '2026-12-31T11:00:00.000Z', '2027-01-31T11:00:00.000Z'],
])('auditQuery for a person in %s', (zone, start, end) => {
  beforeEach(() => vi.stubEnv('TZ', zone));
  afterEach(() => vi.unstubAllEnvs());

  it('goes from the start of the first day to the end of the last, where the person is', () => {
    expect(
      auditQuery({
        type: 'task',
        action: 'task.created',
        item: PORTAL,
        from: '2027-01-01',
        to: '2027-01-31',
      }),
    ).toEqual({
      resourceType: 'task',
      action: 'task.created',
      resourceId: PORTAL,
      from: start,
      to: end,
    });
  });

  it('leaves out what was not chosen', () => {
    expect(auditQuery(NOTHING_SELECTED)).toEqual({
      resourceType: null,
      action: null,
      resourceId: null,
      from: null,
      to: null,
    });
  });
});

describe('auditFilterForm', () => {
  let onApply;
  let onClear;
  let form;

  function open(selection = NOTHING_SELECTED) {
    onApply = vi.fn();
    onClear = vi.fn();
    form = auditFilterForm({ selection, onApply, onClear });
    document.body.append(form.element);
  }

  const field = (name) => form.element.querySelector(`#audit-filter-${name}`);
  const button = (text) =>
    [...form.element.querySelectorAll('button')].find((node) => node.textContent === text);
  const choose = (name, value) => {
    field(name).value = value;
    field(name).dispatchEvent(new Event('change', { bubbles: true }));
  };
  const actions = () => [...field('action').options].map(({ value }) => value);
  const submit = () => form.element.requestSubmit(button('Filtrar'));

  it('opens with what is selected in its fields', () => {
    open({ ...NOTHING_SELECTED, type: 'project', action: 'project.updated', to: '2027-01-31' });

    expect(field('type').value).toBe('project');
    expect(field('action').value).toBe('project.updated');
    expect(field('from').value).toBe('');
    expect(field('to').value).toBe('2027-01-31');
  });

  it('offers every action by type, and only the ones of the type once it is chosen', () => {
    open();
    expect([...field('action').querySelectorAll('optgroup')].map(({ label }) => label)).toEqual([
      'Organização',
      'Membros',
      'Convites',
      'Projetos',
      'Participantes de projetos',
      'Tarefas',
      'Plano',
    ]);
    expect(actions()).toHaveLength(27);

    choose('type', 'project');

    expect(field('action').querySelector('optgroup')).toBeNull();
    expect(actions()).toEqual(['', 'project.created', 'project.updated', 'project.archived']);
  });

  it('keeps the action that still belongs to the type, and drops the one that does not', () => {
    open({ ...NOTHING_SELECTED, action: 'project.updated' });

    choose('type', 'project');
    expect(field('action').value).toBe('project.updated');

    choose('type', 'task');
    expect(field('action').value).toBe('');
  });

  it('asks for nothing until the button is used, and then for everything at once', async () => {
    open();

    choose('type', 'task');
    choose('action', 'task.completed');
    choose('from', '2027-01-01');
    choose('to', '2027-01-31');
    expect(onApply).not.toHaveBeenCalled();
    submit();

    await vi.waitFor(() =>
      expect(onApply).toHaveBeenCalledExactlyOnceWith({
        type: 'task',
        action: 'task.completed',
        from: '2027-01-01',
        to: '2027-01-31',
      }),
    );
  });

  it('takes empty fields for no filter', async () => {
    open();

    submit();

    await vi.waitFor(() =>
      expect(onApply).toHaveBeenCalledExactlyOnceWith({
        type: null,
        action: null,
        from: null,
        to: null,
      }),
    );
  });

  it('takes one single day, and refuses a period that ends before it starts', async () => {
    open();
    choose('from', '2027-01-31');
    choose('to', '2027-01-30');
    submit();

    await vi.waitFor(() =>
      expect(form.element.textContent).toContain('A data final vem antes da inicial.'),
    );
    expect(field('to').getAttribute('aria-invalid')).toBe('true');
    expect(onApply).not.toHaveBeenCalled();

    choose('to', '2027-01-31');
    submit();
    await vi.waitFor(() => expect(onApply).toHaveBeenCalledOnce());
  });

  it('refuses a year out of range, on the field that has it', async () => {
    open();
    choose('from', '0202-01-01');
    submit();

    await vi.waitFor(() =>
      expect(form.element.textContent).toContain('Informe uma data entre os anos 2000 e 2099.'),
    );
    expect(field('from').getAttribute('aria-invalid')).toBe('true');
    expect(field('to').getAttribute('aria-invalid')).not.toBe('true');
    expect(onApply).not.toHaveBeenCalled();
  });

  it('empties the fields and the messages when asked to clear', async () => {
    open({ type: 'task', action: 'task.created', item: null, from: '2027-01-31', to: null });
    choose('to', '2027-01-01');
    submit();
    await vi.waitFor(() => expect(form.element.textContent).toContain('A data final'));

    button('Limpar filtros').click();

    expect(['type', 'action', 'from', 'to'].map((name) => field(name).value)).toEqual([
      '',
      '',
      '',
      '',
    ]);
    expect(actions()).toHaveLength(27);
    expect(form.element.textContent).not.toContain('A data final');
    expect(onClear).toHaveBeenCalledOnce();
    expect(onApply).not.toHaveBeenCalled();
  });
});
