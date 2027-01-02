/** A hora do servidor: o prazo de um Pix não pode depender de o relógio da pessoa estar certo. */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createServerClock } from '../../src/shared/utils/server-clock.js';

describe('createServerClock', () => {
  beforeEach(() => vi.useFakeTimers({ now: new Date('2027-01-12T10:00:00Z') }));
  afterEach(() => vi.useRealTimers());

  it.each([
    ['behind', '2027-01-12T14:00:00Z'],
    ['ahead', '2027-01-12T09:58:30Z'],
  ])('keeps the time of the server when this device is %s', (_, serverInstant) => {
    const clock = createServerClock(serverInstant);
    expect(clock.now()).toEqual(new Date(serverInstant));

    vi.advanceTimersByTime(90_000);
    expect(clock.now().getTime()).toBe(Date.parse(serverInstant) + 90_000);
  });

  it('measures the difference against the moment the answer arrived', () => {
    const receivedAt = Date.now() - 4_000;
    expect(createServerClock('2027-01-12T14:00:00Z', receivedAt).now()).toEqual(
      new Date('2027-01-12T14:00:04Z'),
    );
  });

  it.each([undefined, null, 'not a date', 12])(
    'uses the time of the device when the server said %s',
    (serverInstant) => {
      expect(createServerClock(serverInstant).now()).toEqual(new Date('2027-01-12T10:00:00Z'));
    },
  );
});
