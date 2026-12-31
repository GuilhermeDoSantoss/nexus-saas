/**
 * O histórico de um projeto em palavras: toda ação do contrato tem uma frase, quem fez e quem foi
 * afetado são ditos pelo nome de hoje, e nada que a trilha não guarda é afirmado.
 */
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  KNOWN_PROJECT_ACTIONS,
  createProjectHistory,
  describeProjectEvent,
} from '../../src/features/projects/project-history.js';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const HISTORY = `/app/api/v1/organizations/${AURORA}/projects/${PORTAL}/history`;
const ANA = { identityId: '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60', currentDisplayName: 'Ana Souza' };
const BIA = { identityId: '6b2f1d3e-8c4e-4d9b-8f70-2e3d4c5b6a71', currentDisplayName: 'Bia Lima' };
const GONE = { identityId: 'af625173-c082-41df-83b4-6271809fae05', currentDisplayName: null };

const event = (action, actor = ANA, member = null) => ({
  id: 'f3000000-0000-4000-8000-000000000001',
  occurredAt: '2027-01-20T12:00:00Z',
  action,
  actor: { kind: 'IDENTITY', ...actor },
  member,
});

/** As ações que o contrato lista para um registro, lidas do próprio documento OpenAPI. */
function contractActions() {
  const contract = readFileSync(resolve(process.cwd(), '../openapi/nexus-api.yaml'), 'utf8');
  const [, schema] = contract.split('\n    ProjectHistoryEvent:\n');
  // A primeira propriedade do schema é `action`; a lista termina onde a próxima começa.
  const [action] = schema.split('\n        actor:');
  return [...action.matchAll(/^ {10}- (\S+)$/gm)].map(([, code]) => code);
}

describe('describeProjectEvent', () => {
  it('has words for exactly the actions of the contract', () => {
    const actions = contractActions();

    expect(actions).toHaveLength(5);
    expect([...KNOWN_PROJECT_ACTIONS].sort()).toEqual([...actions].sort());
  });

  it.each([
    ['project.created', 'criou o projeto'],
    ['project.updated', 'editou o nome ou a descrição'],
    ['project.archived', 'arquivou o projeto'],
  ])('says what %s means', (action, said) => {
    expect(describeProjectEvent(event(action), BIA.identityId)).toBe(said);
  });

  it.each([
    ['project.member_assigned', 'adicionou Bia Lima ao projeto', 'entrou no projeto'],
    ['project.member_unassigned', 'retirou Bia Lima do projeto', 'saiu do projeto'],
  ])('names who was affected by %s, and tells it from an own act', (action, other, own) => {
    expect(describeProjectEvent(event(action, ANA, BIA))).toBe(other);
    expect(describeProjectEvent(event(action, BIA, BIA))).toBe(own);
  });

  it('calls the person looking at the screen "você"', () => {
    const added = event('project.member_assigned', ANA, BIA);

    expect(describeProjectEvent(added, BIA.identityId)).toBe('adicionou você ao projeto');
  });

  it('tells somebody without a name by the end of the identifier', () => {
    expect(describeProjectEvent(event('project.member_unassigned', ANA, GONE))).toBe(
      'retirou Pessoa (final ae05) do projeto',
    );
  });

  it('does not claim an own act when the event names nobody', () => {
    const system = { kind: 'SYSTEM', identityId: null, currentDisplayName: null };

    expect(describeProjectEvent(event('project.member_unassigned', system, null))).toBe(
      'retirou uma pessoa do projeto',
    );
  });

  it.each(['project.restored', 'constructor', undefined])(
    'says that it does not know %s, and never shows the code',
    (action) => {
      expect(describeProjectEvent(event(action))).toBe(
        'fez uma mudança que esta tela ainda não sabe descrever',
      );
    },
  );
});

describe('createProjectHistory', () => {
  let history;
  const leavesPage = vi.fn(() => false);

  const answer = (body, status = 200) =>
    fetch.mockImplementationOnce(
      async () =>
        new Response(JSON.stringify(body), {
          status,
          headers: {
            'Content-Type': status === 200 ? 'application/json' : 'application/problem+json',
          },
        }),
    );
  const settled = () =>
    vi.waitFor(() => expect(history.element.querySelector('[aria-busy="true"]')).toBeNull());
  const texts = () =>
    [...history.element.querySelectorAll('li .nx-activity__text')].map((line) => line.textContent);

  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn());
    leavesPage.mockClear();
    history = createProjectHistory({
      session: { identityId: ANA.identityId },
      scope: createOrganizationScope(AURORA),
      page: { leavesPage },
      projectId: PORTAL,
    });
    document.body.append(history.element);
  });

  afterEach(() => {
    document.body.replaceChildren();
  });

  it('writes who did what and when, in the order of the answer, names as text', async () => {
    answer({
      items: [
        event('project.created'),
        event('project.member_assigned', { ...BIA, currentDisplayName: '<b>Bia</b>' }, ANA),
      ],
      nextCursor: null,
    });

    history.open();
    await settled();

    expect(fetch.mock.calls.map(([address]) => address)).toEqual([`${HISTORY}?limit=25`]);
    expect(texts()).toEqual(['Você criou o projeto', '<b>Bia</b> adicionou você ao projeto']);
    expect(history.element.querySelector('b')).toBeNull();
    const [time] = history.element.querySelectorAll('time');
    expect(time.textContent).toBe(formatDateTime('2027-01-20T12:00:00Z'));
    expect(time.getAttribute('datetime')).toBe('2027-01-20T12:00:00Z');
    expect(history.element.querySelector('ul').getAttribute('aria-label')).toBe(
      'Histórico do projeto',
    );
  });

  it('shows an entry of an action it does not know, instead of failing the list', async () => {
    answer({ items: [event('project.restored')], nextCursor: null });

    history.open();
    await settled();

    expect(texts()).toEqual(['Você fez uma mudança que esta tela ainda não sabe descrever']);
    expect(history.element.querySelectorAll('li svg')).toHaveLength(1);
  });

  it('reads the page on screen again when refreshed', async () => {
    answer({ items: [event('project.created')], nextCursor: null });
    history.open();
    await settled();

    answer({ items: [event('project.created'), event('project.archived')], nextCursor: null });
    history.refresh();
    await vi.waitFor(() =>
      expect(texts()).toEqual(['Você criou o projeto', 'Você arquivou o projeto']),
    );
  });

  it('calls off the reading on its way when the page asks, and draws nothing of it', async () => {
    let deliver;
    fetch.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          deliver = () =>
            resolve(
              new Response(
                JSON.stringify({ items: [event('project.created')], nextCursor: null }),
                { headers: { 'Content-Type': 'application/json' } },
              ),
            );
        }),
    );
    history.open();
    await vi.waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));

    history.cancel();
    deliver();
    await new Promise((resolve) => {
      setTimeout(resolve);
    });

    expect(fetch.mock.calls[0][1].signal.aborted).toBe(true);
    expect(texts()).toEqual([]);
    expect(leavesPage).not.toHaveBeenCalled();
  });

  it('says so when there is nothing yet', async () => {
    answer({ items: [], nextCursor: null });

    history.open();
    await settled();

    expect(history.element.textContent).toContain('Nenhum registro ainda');
  });

  it('asks the page first about a failure, and says it with a retry when the page stays', async () => {
    answer({ status: 503, code: 'platform.dependency_unavailable' }, 503);

    history.open();
    await settled();

    expect(leavesPage).toHaveBeenCalledTimes(1);
    expect(leavesPage.mock.calls[0][0]).toMatchObject({ code: 'platform.dependency_unavailable' });
    expect(history.element.querySelector('[role="alert"]')).not.toBeNull();
    expect(history.element.querySelector('button').textContent).toContain('Tentar');
  });

  it('draws nothing more when the page took the failure over', async () => {
    leavesPage.mockReturnValueOnce(true);
    answer({ status: 404, code: 'project.not_found' }, 404);

    history.open();
    await settled();

    expect(history.element.querySelector('[role="alert"]')).toBeNull();
  });
});
