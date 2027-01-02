/** Por onde uma pessoa conectada começa, decidido pelas organizações que o backend listou. */
import { describe, expect, it } from 'vitest';
import { startDestination } from '../../src/features/home/start-destination.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BOREAL = '1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed';

const organization = (id, status = 'ACTIVE') => ({
  id,
  name: 'Organização',
  slug: 'organizacao',
  status,
  role: 'MEMBER',
});

describe('startDestination', () => {
  it('sends a person without organizations to create the first one', () => {
    expect(startDestination([])).toBe('/new-organization');
  });

  it('sends a person with one active organization straight to it', () => {
    expect(startDestination([organization(AURORA)])).toBe(`/overview?organization=${AURORA}`);
  });

  it('shows the list when the only organization is suspended, where the suspension is explained', () => {
    expect(startDestination([organization(AURORA, 'SUSPENDED')])).toBe('/organizations');
  });

  it('asks a person with several organizations to choose', () => {
    expect(startDestination([organization(AURORA), organization(BOREAL)])).toBe('/organizations');
    expect(startDestination([organization(AURORA), organization(BOREAL, 'SUSPENDED')])).toBe(
      '/organizations',
    );
  });
});
