/**
 * O que se diz a quem criou um projeto ou uma tarefa e não recebeu a resposta.
 *
 * A regra em teste: conta-se o que foi encontrado, sem afirmar que foi este pedido que o criou nem
 * que nada foi criado, porque repetir a criação faz um segundo item.
 */
import { describe, expect, it, vi } from 'vitest';
import {
  PROJECT_UNCONFIRMED,
  TASK_UNCONFIRMED,
  findOwnTaskTitled,
  findProjectNamed,
} from '../../src/features/projects/unconfirmed-creation.js';

const OWN = '0b8c5f0e-2a1d-4c3b-9e4f-5a6b7c8d9e0f';
const OTHER = '1c9d6a1f-3b2e-4d4c-8f5a-6b7c8d9e0f1a';
const CREATED_AT = '2026-12-30T19:40:00Z';

/** Uma lista com uma única página. */
const page = (...items) => vi.fn(() => Promise.resolve({ items, nextCursor: null }));

describe('findProjectNamed', () => {
  it('tells about the project with the name that was sent, and when it was created', async () => {
    const read = page(
      { name: 'Portal antigo', createdAt: CREATED_AT },
      { name: 'Portal  do cliente ', createdAt: CREATED_AT },
    );

    const { finding } = await findProjectNamed(read, 'Portal do cliente');

    expect(finding.title).toBe('Já existe um projeto com este nome');
    expect(finding.message).toContain('“Portal do cliente” foi criado em ');
    expect(finding.message).toMatch(/\d{2}:\d{2}/);
    expect(finding.message).toContain('Criar de novo faz outro projeto com o mesmo nome');
    // Um projeto antigo de mesmo nome não prova que o pedido se perdeu.
    expect(finding.message).toContain('Se é um projeto mais antigo');
  });

  it('reads one page, the newest and the largest', async () => {
    const read = page();

    await findProjectNamed(read, 'Portal');

    expect(read).toHaveBeenCalledExactlyOnceWith({ cursor: null, limit: 100 });
  });

  it('does not say that nothing was created when the name is not in the list', async () => {
    const { finding } = await findProjectNamed(page({ name: 'Outro' }), 'Portal');

    expect(finding.title).toBe('Não foi possível confirmar o resultado da operação');
    expect(finding.message).toContain('ainda não aparece na lista');
    expect(finding.message).toContain('pode estar terminando');
    expect(finding.message).toContain('verifique de novo antes de criar outra vez');
  });

  it('leaves the date out when the answer has none that can be read', async () => {
    const { finding } = await findProjectNamed(page({ name: 'Portal', createdAt: null }), 'Portal');

    expect(finding.message).toContain('“Portal” foi criado. ');
  });

  it.each([[null], [{}], [{ items: [null, {}] }]])(
    'finds nothing in an answer that is not a list: %j',
    async (answer) => {
      const { finding } = await findProjectNamed(() => Promise.resolve(answer), 'Portal');

      expect(finding.title).toBe('Não foi possível confirmar o resultado da operação');
    },
  );

  it('lets the failure of the read through: nothing was found out', async () => {
    const failure = new Error('x');

    await expect(findProjectNamed(() => Promise.reject(failure), 'Portal')).rejects.toBe(failure);
  });
});

describe('findOwnTaskTitled', () => {
  const sought = { title: 'Revisar contrato', ownId: OWN };

  it('tells about the task of the person with the title that was sent', async () => {
    const read = page({ title: 'Revisar contrato', createdBy: OWN, createdAt: CREATED_AT });

    const { finding } = await findOwnTaskTitled(read, sought);

    expect(finding.title).toBe('Você já tem uma tarefa com este título');
    expect(finding.message).toContain('“Revisar contrato” foi criada por você neste projeto em ');
    expect(finding.message).toContain('Criar de novo faz outra tarefa com o mesmo título');
    expect(finding.message).toContain('Se é uma tarefa mais antiga');
    expect(read).toHaveBeenCalledExactlyOnceWith({ cursor: null, limit: 100 });
  });

  it('does not mistake the task of somebody else, with the same title, for it', async () => {
    const { finding } = await findOwnTaskTitled(
      page({ title: 'Revisar contrato', createdBy: OTHER, createdAt: CREATED_AT }),
      sought,
    );

    expect(finding.title).toBe('Não foi possível confirmar o resultado da operação');
    expect(finding.message).toContain('ainda não aparece no projeto');
    expect(finding.message).toContain('verifique de novo antes de criar outra vez');
  });
});

describe('when not even the list can be read', () => {
  it.each([
    ['project', PROJECT_UNCONFIRMED],
    ['task', TASK_UNCONFIRMED],
  ])('says of the %s that it may exist, and asks to check first', (_, { title, message }) => {
    expect(title).toBe('Não foi possível confirmar o resultado da operação');
    expect(message).toMatch(/pode ter sido criad[oa] ou não/);
    expect(message).toContain('Verifique de novo antes de criar outra vez');
  });
});
