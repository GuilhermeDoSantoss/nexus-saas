/**
 * Os eventos mais recentes na visão geral: quem, o quê, quando, e o caminho até o projeto.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { createRecentActivity } from '../../src/features/dashboard/recent-activity.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';

const ID = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const BIA = '6b2f1d3e-8c4e-4d9b-8f70-2e3d4c5b6a71';
const PORTAL = 'd1000000-0000-4000-8000-000000000001';

const event = (overrides = {}) => ({
  id: 'e1000000-0000-4000-8000-000000000001',
  occurredAt: '2027-01-20T12:00:00Z',
  action: 'project.archived',
  resourceType: 'project',
  resourceId: PORTAL,
  actor: { kind: 'IDENTITY', identityId: BIA, currentDisplayName: 'Bia Lima' },
  previousRole: null,
  newRole: null,
  ...overrides,
});

let card;

function open(answer) {
  fetch.mockResolvedValue(
    new Response(JSON.stringify(answer), { headers: { 'Content-Type': 'application/json' } }),
  );
  card = createRecentActivity({
    session: { identityId: ANA },
    organization: { id: ID, name: 'Aurora', slug: 'aurora', status: 'ACTIVE', role: 'OWNER' },
    scope: createOrganizationScope(ID),
    page: { leavesPage: () => false },
  });
  document.body.append(card.element);
  card.open();
  return vi.waitFor(() => expect(card.element.querySelector('[role="status"]')).toBeNull());
}

const items = () => [...card.element.querySelectorAll('li')];

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
});

afterEach(() => {
  document.body.replaceChildren();
});

describe('createRecentActivity', () => {
  it('asks for the latest eight events and nothing more', async () => {
    await open({ items: [event()], nextCursor: 'more' });

    expect(fetch).toHaveBeenCalledTimes(1);
    expect(fetch.mock.calls[0][0]).toBe(`/app/api/v1/organizations/${ID}/audit?limit=8`);
  });

  it('says who did what and when, in the order of the answer', async () => {
    const mine = event({
      action: 'task.completed',
      resourceType: 'task',
      occurredAt: '2027-01-19T12:00:00Z',
      actor: { kind: 'IDENTITY', identityId: ANA, currentDisplayName: 'Ana Souza' },
    });
    await open({ items: [event(), mine] });

    expect(items().map((item) => item.querySelector('p').textContent)).toEqual([
      'Bia Lima arquivou um projeto',
      'Você concluiu uma tarefa',
    ]);
    const [time] = card.element.querySelectorAll('time');
    expect(time.textContent).toBe(formatDateTime('2027-01-20T12:00:00Z'));
    expect(time.getAttribute('datetime')).toBe('2027-01-20T12:00:00Z');
  });

  it('leads to the project the event names, and nowhere for a task', async () => {
    await open({ items: [event(), event({ resourceType: 'task' })] });

    expect(items().map((item) => item.querySelector('a')?.getAttribute('href') ?? null)).toEqual([
      `/project?organization=${ID}&project=${PORTAL}`,
      null,
    ]);
  });

  it('writes a name with markup as text', async () => {
    const currentDisplayName = '<img src=x onerror=alert(1)>';
    await open({
      items: [event({ actor: { kind: 'IDENTITY', identityId: BIA, currentDisplayName } })],
    });

    expect(card.element.querySelector('img')).toBeNull();
    expect(items()[0].textContent).toContain(currentDisplayName);
  });

  it('says when there is nothing to show', async () => {
    await open({ items: [] });

    expect(card.element.textContent).toContain('Nenhuma atividade registrada ainda.');
    expect(card.element.querySelector('ol')).toBeNull();
  });

  it('shows an answer without events as a failure', async () => {
    await open({});

    expect(card.element.querySelector('.nx-error-state')).not.toBeNull();
  });

  it('is a section named by its title that says who may see it', async () => {
    await open({ items: [] });

    expect(card.element.getAttribute('aria-labelledby')).toBe(card.element.querySelector('h2').id);
    expect(card.element.textContent).toContain('apenas para proprietários e administradores');
  });
});
