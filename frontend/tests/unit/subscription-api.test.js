/** O plano em vigor: o que uma resposta precisa ter para alguém decidir pagar com base nela. */
import { describe, expect, it, vi } from 'vitest';
import { isSubscription, readSubscription } from '../../src/shared/api/subscription-api.js';

const FREE = { plan: 'FREE', period: null, asOf: '2027-01-20T12:00:00Z' };
const PRO = {
  plan: 'PRO',
  period: { startsAt: '2027-01-12T14:03:00Z', endsAt: '2027-02-11T14:03:00Z' },
  asOf: '2027-01-20T12:00:00Z',
};

describe('isSubscription', () => {
  it.each([FREE, PRO])('accepts %j', (answer) => {
    expect(isSubscription(answer)).toBe(true);
  });

  it.each([
    null,
    undefined,
    'PRO',
    {},
    { ...FREE, plan: 'GOLD' },
    { ...FREE, period: undefined },
    { ...PRO, period: { startsAt: PRO.period.startsAt } },
    { ...PRO, period: { ...PRO.period, endsAt: 'soon' } },
  ])('refuses %j', (answer) => {
    expect(isSubscription(answer)).toBe(false);
  });
});

it('reads it from the organization on screen, and can be cancelled', async () => {
  const request = vi.fn().mockResolvedValue(FREE);
  const { signal } = new AbortController();
  await expect(readSubscription({ request }, { signal })).resolves.toEqual(FREE);
  expect(request).toHaveBeenCalledExactlyOnceWith('/subscription', { signal });
});
