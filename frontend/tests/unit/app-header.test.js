/**
 * The application header: the organization on screen is always named, another one is a plain link
 * away, and what came from the API (names, identifiers) is written as text.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { renderAppHeader } from '../../src/shared/components/app-header.js';

const SESSION = {
  identityId: '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a',
  displayName: 'Bruno Lima',
  firstAccess: false,
  identityProviderLogoutUrl: 'https://id.example.com/logout',
};
const AURORA = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};
const BOREAL = {
  id: '1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed',
  name: 'Boreal',
  slug: 'boreal',
  status: 'SUSPENDED',
  role: 'VIEWER',
};

let header;

beforeEach(() => {
  header = document.createElement('header');
  document.body.append(header);
});

afterEach(() => {
  document.body.replaceChildren();
});

/** The entries of the switcher that lead to an organization. */
const entries = () => [...header.querySelectorAll('.nx-org-switcher__item')];

describe('renderAppHeader', () => {
  it('leads to the start by the brand', () => {
    renderAppHeader(header, { session: SESSION, organizations: [], onSignOut: vi.fn() });

    const brand = header.querySelector('.nx-brand');
    expect(brand.getAttribute('href')).toBe('/home');
    expect(brand.getAttribute('aria-label')).toBe('Nexus, página inicial');
    expect(brand.querySelector('img').getAttribute('alt')).toBe('');
  });

  it('names the organization on screen, for the eye and for assistive technology', () => {
    renderAppHeader(header, {
      session: SESSION,
      organizations: [AURORA, BOREAL],
      currentOrganizationId: AURORA.id,
      onSignOut: vi.fn(),
    });

    const trigger = header.querySelector('.nx-org-switcher__trigger');
    expect(trigger.textContent).toBe('Organização atual: Estúdio Aurora');
    expect(trigger.querySelector('.nx-org-switcher__name').textContent).toBe('Estúdio Aurora');
    expect(trigger.getAttribute('data-bs-toggle')).toBe('dropdown');
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('lists every organization as a plain link to its own page, the current one marked', () => {
    renderAppHeader(header, {
      session: SESSION,
      organizations: [AURORA, BOREAL],
      currentOrganizationId: AURORA.id,
      onSignOut: vi.fn(),
    });

    const [aurora, boreal] = entries();
    expect(entries()).toHaveLength(2);
    expect(aurora.tagName).toBe('A');
    expect(aurora.getAttribute('href')).toBe(`/overview?organization=${AURORA.id}`);
    expect(aurora.getAttribute('aria-current')).toBe('true');
    expect(aurora.querySelector('.nx-org-switcher__item-check')).not.toBeNull();
    expect(aurora.querySelector('.nx-org-switcher__item-meta').textContent).toBe('Proprietário');

    expect(boreal.getAttribute('href')).toBe(`/overview?organization=${BOREAL.id}`);
    expect(boreal.hasAttribute('aria-current')).toBe(false);
    expect(boreal.querySelector('.nx-org-switcher__item-check')).toBeNull();
    // Suspended is a word next to the role, never a color alone.
    expect(boreal.querySelector('.nx-org-switcher__item-meta').textContent).toBe(
      'Leitor · Suspensa',
    );
  });

  it('offers the list of organizations and the creation of another one', () => {
    renderAppHeader(header, { session: SESSION, organizations: [AURORA], onSignOut: vi.fn() });

    const links = [...header.querySelectorAll('.nx-org-switcher__menu a.dropdown-item')].map(
      (link) => [link.textContent, link.getAttribute('href')],
    );
    expect(links.slice(-2)).toEqual([
      ['Ver todas as organizações', '/organizations'],
      ['Nova organização', '/new-organization'],
    ]);
  });

  it('names no organization on a page that shows none', () => {
    renderAppHeader(header, { session: SESSION, organizations: [AURORA], onSignOut: vi.fn() });

    expect(header.querySelector('.nx-org-switcher__trigger').textContent).toBe('Organizações');
    expect(header.querySelector('[aria-current]')).toBeNull();
  });

  it('puts no name in the header for an identifier the backend did not list', () => {
    renderAppHeader(header, {
      session: SESSION,
      organizations: [AURORA],
      currentOrganizationId: BOREAL.id,
      onSignOut: vi.fn(),
    });

    expect(header.querySelector('.nx-org-switcher__trigger').textContent).toBe('Organizações');
    expect(header.querySelector('[aria-current]')).toBeNull();
  });

  it('says so when the person belongs to no organization, and still offers to create one', () => {
    renderAppHeader(header, { session: SESSION, organizations: [], onSignOut: vi.fn() });

    expect(entries()).toHaveLength(0);
    expect(header.querySelector('.nx-org-switcher__empty').textContent).toBe(
      'Você ainda não participa de nenhuma organização.',
    );
    expect(header.querySelector('a[href="/new-organization"]')).not.toBeNull();
  });

  it('becomes a link to the list when the organizations could not be loaded', () => {
    renderAppHeader(header, { session: SESSION, organizations: null, onSignOut: vi.fn() });

    const trigger = header.querySelector('.nx-org-switcher__trigger');
    expect(trigger.tagName).toBe('A');
    expect(trigger.getAttribute('href')).toBe('/organizations');
    expect(header.querySelector('.nx-org-switcher__menu')).toBeNull();
  });

  it('writes the name of an organization as text, whatever it contains', () => {
    const hostile = { ...AURORA, name: '<img src=x onerror=alert(1)>' };
    renderAppHeader(header, {
      session: SESSION,
      organizations: [hostile],
      currentOrganizationId: hostile.id,
      onSignOut: vi.fn(),
    });

    expect(header.querySelector('.nx-org-switcher img')).toBeNull();
    expect(header.querySelector('.nx-org-switcher__item-name').textContent).toBe(hostile.name);
    expect(header.querySelector('.nx-org-switcher__name').textContent).toBe(hostile.name);
  });

  it('shows who is signed in, by the recorded name and by the platform identity', () => {
    renderAppHeader(header, { session: SESSION, organizations: [], onSignOut: vi.fn() });

    const trigger = header.querySelector('.nx-account-trigger');
    expect(trigger.getAttribute('aria-label')).toBe('Menu da conta de Bruno Lima');
    expect(trigger.querySelector('.nx-account-trigger__name').textContent).toBe('Bruno Lima');
    expect(header.querySelector('.nx-account-menu__name').textContent).toBe('Bruno Lima');
    expect(header.querySelector('.nx-account-menu .nx-code').textContent).toBe(SESSION.identityId);
  });

  it('writes the name of the person as text, whatever it contains', () => {
    const session = { ...SESSION, displayName: '<script>alert(1)</script>' };
    renderAppHeader(header, { session, organizations: [], onSignOut: vi.fn() });

    expect(header.querySelector('script')).toBeNull();
    expect(header.querySelector('.nx-account-menu__name').textContent).toBe(session.displayName);
  });

  it('still names the menu for a person whose provider informed no name', () => {
    renderAppHeader(header, {
      session: { ...SESSION, displayName: null },
      organizations: [],
      onSignOut: vi.fn(),
    });

    const trigger = header.querySelector('.nx-account-trigger');
    expect(trigger.getAttribute('aria-label')).toBe('Menu da conta');
    expect(trigger.querySelector('.nx-account-trigger__name')).toBeNull();
    expect(header.querySelector('.nx-account-menu__name').textContent).toBe('Sua conta');
  });

  it('hands the sign-out button to the page when "Sair" is activated', () => {
    const onSignOut = vi.fn();
    renderAppHeader(header, { session: SESSION, organizations: [], onSignOut });

    const signOut = [...header.querySelectorAll('button.dropdown-item')].find(
      (button) => button.textContent === 'Sair',
    );
    signOut.click();

    expect(onSignOut).toHaveBeenCalledExactlyOnceWith(signOut);
  });

  it('replaces what the header held, so rendering twice leaves one header', () => {
    renderAppHeader(header, { session: SESSION, organizations: [AURORA], onSignOut: vi.fn() });
    renderAppHeader(header, { session: SESSION, organizations: [AURORA], onSignOut: vi.fn() });

    expect(header.querySelectorAll('.nx-brand')).toHaveLength(1);
    expect(header.querySelectorAll('.nx-account-trigger')).toHaveLength(1);
  });
});
