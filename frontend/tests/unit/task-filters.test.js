/**
 * Como as tarefas são vistas, guardado no endereço: o que um endereço pode escolher, o que uma
 * escolha escreve nele, e o controle que diz de quem são as tarefas mostradas.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  MINE,
  assigneeFilter,
  keepTaskSelection,
  statusFilter,
  taskSelectionInAddress,
  viewSwitch,
} from '../../src/features/projects/task-filters.js';

const BRUNO = '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const CARLA = '6b2e1d3f-8c4e-4d9b-8f70-2e3d4c5b6a71';
const NAMES = { [BRUNO]: 'Bruno Lima', [ANA]: 'Ana Souza', [CARLA]: 'Carla Mendes' };
const nameOf = (id) => NAMES[id] ?? 'Pessoa (final)';

/** Diz se a tela tem espaço para as colunas lado a lado. */
const withRoom = (matches) =>
  vi.stubGlobal(
    'matchMedia',
    vi.fn(() => ({ matches })),
  );

beforeEach(() => withRoom(true));

afterEach(() => {
  window.history.replaceState(null, '', '/');
  document.body.replaceChildren();
});

describe('taskSelectionInAddress', () => {
  it('opens the board where its columns fit and the list everywhere else', () => {
    expect(taskSelectionInAddress('?project=x')).toEqual({
      view: 'board',
      status: null,
      assignee: null,
    });
    withRoom(false);
    expect(taskSelectionInAddress('').view).toBe('list');
  });

  it('keeps the view of the address, whatever the size of the screen', () => {
    withRoom(false);
    expect(taskSelectionInAddress('?view=board').view).toBe('board');
    withRoom(true);
    expect(taskSelectionInAddress('?view=list').view).toBe('list');
  });

  it('reads the state and the person', () => {
    expect(taskSelectionInAddress(`?view=list&status=BLOCKED&assignee=${ANA}`)).toEqual({
      view: 'list',
      status: 'BLOCKED',
      assignee: ANA,
    });
    expect(taskSelectionInAddress('?assignee=me').assignee).toBe(MINE);
    expect(taskSelectionInAddress(`?assignee=${ANA.toUpperCase()}`).assignee).toBe(ANA);
  });

  it.each([
    'view=kanban&status=ARCHIVED&assignee=ana',
    'view=&status=&assignee=',
    'status=todo&assignee=ME',
    `status=constructor&assignee=${encodeURIComponent(`${ANA}/../../members`)}`,
    'status=%3Cscript%3E&assignee=%00',
    // Um identificador, de uma versão que nenhuma pessoa tem: a API recusaria a requisição inteira.
    'assignee=11111111-1111-1111-1111-111111111111',
  ])('takes "%s" for no choice at all', (search) => {
    expect(taskSelectionInAddress(`?${search}`)).toEqual({
      view: 'board',
      status: null,
      assignee: null,
    });
  });
});

describe('keepTaskSelection', () => {
  it('writes the choice in the address, in place, and keeps the rest of it', () => {
    window.history.replaceState({ kept: true }, '', '/project?organization=a&project=b');
    const entries = window.history.length;

    keepTaskSelection({ view: 'list', status: 'DONE', assignee: MINE });

    expect(window.location.search).toBe(
      '?organization=a&project=b&view=list&status=DONE&assignee=me',
    );
    expect(window.history.length).toBe(entries);
    expect(window.history.state).toEqual({ kept: true });
  });

  it('takes out of the address what is no longer chosen', () => {
    window.history.replaceState(null, '', '/project?project=b&view=list&status=DONE&assignee=me');

    keepTaskSelection({ view: 'board', status: null, assignee: null });

    expect(window.location.search).toBe('?project=b&view=board');
  });

  it('writes what taskSelectionInAddress reads back', () => {
    const selection = { view: 'list', status: 'IN_PROGRESS', assignee: CARLA };

    keepTaskSelection(selection);

    expect(taskSelectionInAddress()).toEqual(selection);
  });
});

describe('viewSwitch', () => {
  it('is one choice of two, with the view on screen taken', () => {
    const onChange = vi.fn();
    const group = viewSwitch('board', onChange);
    document.body.append(group);
    const [board, list] = group.querySelectorAll('input');

    expect(group.querySelector('legend').textContent).toBe('Forma de ver as tarefas');
    expect([...group.querySelectorAll('label')].map((label) => label.textContent)).toEqual([
      'Quadro',
      'Lista',
    ]);
    expect([board.checked, list.checked]).toEqual([true, false]);

    list.click();
    expect(onChange).toHaveBeenCalledExactlyOnceWith('list');
    board.click();
    expect(onChange).toHaveBeenLastCalledWith('board');
  });
});

describe('statusFilter', () => {
  it('offers every state after "todos", and answers null for that one', () => {
    const onChange = vi.fn();
    const group = statusFilter('BLOCKED', onChange);
    const select = group.querySelector('select');

    expect([...select.options].map(({ text }) => text)).toEqual([
      'Todas as situações',
      'A fazer',
      'Em andamento',
      'Bloqueada',
      'Concluída',
      'Cancelada',
    ]);
    expect(select.value).toBe('BLOCKED');

    select.value = 'DONE';
    select.dispatchEvent(new Event('change'));
    expect(onChange).toHaveBeenLastCalledWith('DONE');
    select.value = '';
    select.dispatchEvent(new Event('change'));
    expect(onChange).toHaveBeenLastCalledWith(null);
  });
});

describe('assigneeFilter', () => {
  const create = (selected = null) => {
    const onChange = vi.fn();
    const filter = assigneeFilter({ selected, ownId: BRUNO, nameOf, onChange });
    const select = filter.element.querySelector('select');
    const options = () => [...select.options].map(({ text }) => text);
    return { ...filter, select, options, onChange };
  };

  it('starts with everybody and the person alone, before the participants are read', () => {
    const { select, options } = create();

    expect(options()).toEqual(['Todos os responsáveis', 'Minhas tarefas']);
    expect(select.value).toBe('');
  });

  it('offers the participants in alphabetical order, the person themselves only as "Minhas"', () => {
    const { offer, options } = create();

    offer(new Set([CARLA, BRUNO, ANA]));

    expect(options()).toEqual([
      'Todos os responsáveis',
      'Minhas tarefas',
      'Ana Souza',
      'Carla Mendes',
    ]);
  });

  it('keeps on the control the person of the address, whether or not they still participate', () => {
    const { offer, select, options } = create(CARLA);
    expect(select.selectedOptions[0].text).toBe('Carla Mendes');

    offer([ANA]);

    expect(select.value).toBe(CARLA);
    expect(options()).toContain('Carla Mendes');
  });

  it('keeps what was chosen while the participants were on their way, without announcing it', () => {
    const { offer, select, onChange } = create();
    select.value = MINE;

    offer([ANA, CARLA]);

    expect(select.value).toBe(MINE);
    expect(onChange).not.toHaveBeenCalled();
  });

  it('answers the choice: a person, the person themselves, or nobody in particular', () => {
    const { offer, select, onChange } = create();
    offer([ANA]);

    for (const [value, expected] of [
      [ANA, ANA],
      [MINE, MINE],
      ['', null],
    ]) {
      select.value = value;
      select.dispatchEvent(new Event('change'));
      expect(onChange).toHaveBeenLastCalledWith(expected);
    }
  });

  it('goes back to everybody without announcing a choice nobody made', () => {
    const { clear, select, onChange } = create(MINE);

    clear();

    expect(select.value).toBe('');
    expect(onChange).not.toHaveBeenCalled();
  });
});
