/**
 * A escolha de quem faz uma tarefa: ela abre antes de as pessoas serem conhecidas, mantém o que
 * está escolhido quando elas chegam, e nunca transforma "não pôde ser lido" em uma troca de
 * responsável.
 */
import { describe, expect, it } from 'vitest';
import { assigneeField } from '../../src/features/projects/assignee-field.js';

const BRUNO = '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const CARLA = '6b2e1d3f-8c4e-4d9b-8f70-2e3d4c5b6a71';
const NAMES = { [BRUNO]: 'Bruno Lima', [ANA]: 'Ana Souza', [CARLA]: 'Carla Mendes' };

const create = () => {
  const field = assigneeField({
    idPrefix: 'task',
    nameOf: (id) => NAMES[id] ?? 'Pessoa (final)',
    ownId: BRUNO,
  });
  return {
    ...field,
    options: () => [...field.input.options].map(({ text }) => text),
    help: () => field.group.querySelector('.form-text').textContent,
  };
};

describe('assigneeField', () => {
  it('opens with nobody and says that the people are on their way', () => {
    const { options, read, help, group, input } = create();

    expect(options()).toEqual(['Sem responsável']);
    expect(read()).toBeNull();
    expect(help()).toBe('Carregando quem pode receber a tarefa.');
    expect(group.querySelector('label').htmlFor).toBe(input.id);
  });

  it('offers who a read brings, in alphabetical order, marking the person themselves', async () => {
    const { fill, options, help } = create();

    await fill(
      Promise.resolve([{ identityId: CARLA }, { identityId: BRUNO }, { identityId: ANA }]),
    );

    expect(options()).toEqual([
      'Sem responsável',
      'Ana Souza',
      'Bruno Lima (você)',
      'Carla Mendes',
    ]);
    expect(help()).toContain('O papel de leitor não recebe.');
  });

  it('keeps what was chosen while the people were on their way', async () => {
    const { fill, show, read } = create();
    show(CARLA);

    await fill(Promise.resolve([{ identityId: ANA }, { identityId: CARLA }]));

    expect(read()).toBe(CARLA);
  });

  /** Fora da lista, salvar o título mudaria em silêncio quem faz a tarefa. */
  it('keeps who does the task today even when they could no longer be chosen', async () => {
    const { fill, show, read, options } = create();
    show(CARLA);

    await fill(Promise.resolve([{ identityId: ANA }]));

    expect(read()).toBe(CARLA);
    expect(options()).toEqual(['Sem responsável', 'Ana Souza', 'Carla Mendes']);
  });

  it('keeps the assignee and says why there is no choice when the people cannot be read', async () => {
    const { fill, show, read, help } = create();
    show(CARLA);

    await expect(fill(Promise.reject(new Error('unavailable')))).rejects.toThrow('unavailable');

    expect(read()).toBe(CARLA);
    expect(help()).toContain('Não foi possível carregar quem pode receber a tarefa.');
  });

  it('shows and reads nobody as null', () => {
    const { show, read } = create();
    show(CARLA);

    show(null);

    expect(read()).toBeNull();
  });

  it('describes a person, the person themselves and nobody', () => {
    const { describe: words } = create();

    expect([words(ANA), words(BRUNO), words(null)]).toEqual([
      'Ana Souza',
      'Bruno Lima (você)',
      'Sem responsável',
    ]);
  });

  it('writes a hostile name as text', async () => {
    const field = assigneeField({ idPrefix: 'task', nameOf: () => '<img src=x>', ownId: BRUNO });

    await field.fill(Promise.resolve([{ identityId: ANA }]));

    expect(field.input.querySelector('img')).toBeNull();
    expect(field.input.options[1].text).toBe('<img src=x>');
  });
});
