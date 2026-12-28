/**
 * Contrast contract of the design tokens (WCAG 2.1 AA).
 *
 * The palette is read from tokens.css itself, so the numbers checked here are the ones the product
 * ships: 4.5:1 for text against its surface (success criterion 1.4.3) and 3:1 for the boundary of
 * a control, for the focus indicator, for an icon and for a part of a drawing (1.4.11). A color
 * changed in tokens.css either still passes or fails this test with the pair and the ratio it
 * reached.
 *
 * Runs in the Node environment: it reads files of the project and needs no DOM.
 *
 * @vitest-environment node
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const css = readFileSync(
  fileURLToPath(new URL('../../src/shared/styles/tokens.css', import.meta.url)),
  'utf8',
);

/** Every custom property of the file, by name. */
const tokens = Object.fromEntries(
  [...css.matchAll(/(--nx-[a-z0-9-]+):\s*([^;]+);/g)].map(([, name, value]) => [
    name,
    value.trim(),
  ]),
);

/** Follows `var()` references down to the hex value of a color token. */
function hex(name) {
  let value = tokens[name];
  while (value?.startsWith('var(')) {
    value = tokens[value.slice(4, -1)];
  }
  if (!/^#([0-9a-f]{3}|[0-9a-f]{6})$/i.test(value ?? '')) {
    throw new Error(`${name} does not resolve to a hex color: ${value}`);
  }
  const digits = value.slice(1);
  return digits.length === 3 ? [...digits].map((digit) => digit + digit).join('') : digits;
}

const channels = (name) => [0, 2, 4].map((at) => parseInt(hex(name).slice(at, at + 2), 16));

/** The three channels as light intensities, from 0 to 1. */
const linear = (name) =>
  channels(name)
    .map((channel) => channel / 255)
    .map((channel) => (channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4));

/** Relative luminance as defined by WCAG 2.1. */
function luminance(name) {
  const [red, green, blue] = linear(name);
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
}

function contrast(foreground, background) {
  const [lighter, darker] = [luminance(foreground), luminance(background)].sort((a, b) => b - a);
  return (lighter + 0.05) / (darker + 0.05);
}

const times = (matrix, vector) =>
  matrix.map((row) => row.reduce((sum, factor, index) => sum + factor * vector[index], 0));

/**
 * How each form of color blindness, complete, sees a color: the matrices of Machado, Oliveira and
 * Fernandes (2009), over light intensities. The first one is the vision of most people.
 */
const VISIONS = {
  'full color vision': [
    [1, 0, 0],
    [0, 1, 0],
    [0, 0, 1],
  ],
  protanopia: [
    [0.152286, 1.052583, -0.204868],
    [0.114503, 0.786281, 0.099216],
    [-0.003882, -0.048116, 1.051998],
  ],
  deuteranopia: [
    [0.367322, 0.860646, -0.227968],
    [0.280085, 0.672501, 0.047413],
    [-0.01182, 0.04294, 0.968881],
  ],
  tritanopia: [
    [1.255528, -0.076749, -0.178779],
    [-0.078411, 0.930809, 0.147602],
    [0.004733, 0.691367, 0.3039],
  ],
};

/** A color, as light intensities, in OKLab: a space in which distance follows what is perceived. */
function oklab(intensities) {
  const cones = times(
    [
      [0.4122214708, 0.5363325363, 0.0514459929],
      [0.2119034982, 0.6806995451, 0.1073969566],
      [0.0883024619, 0.2817188376, 0.6299787005],
    ],
    intensities,
  ).map(Math.cbrt);
  return times(
    [
      [0.2104542553, 0.793617785, -0.0040720468],
      [1.9779984951, -2.428592205, 0.4505937099],
      [0.0259040371, 0.7827717662, -0.808675766],
    ],
    cones,
  );
}

/** How far apart two colors are for one kind of vision, in hundredths of the OKLab scale. */
function separation(one, other, vision) {
  const seen = (name) =>
    oklab(times(VISIONS[vision], linear(name)).map((value) => Math.min(1, Math.max(0, value))));
  const [a, b] = [seen(one), seen(other)];
  return 100 * Math.hypot(...a.map((value, index) => value - b[index]));
}

const TEXT = [
  ['--nx-color-text', '--nx-color-surface'],
  ['--nx-color-text', '--nx-color-bg'],
  ['--nx-color-text-muted', '--nx-color-surface'],
  ['--nx-color-text-muted', '--nx-color-bg'],
  ['--nx-color-text-muted', '--nx-color-surface-sunken'],
  ['--nx-color-text-subtle', '--nx-color-surface'],
  ['--nx-color-text-subtle', '--nx-color-bg'],
  ['--nx-color-text-subtle', '--nx-color-surface-sunken'],
  ['--nx-color-link', '--nx-color-surface'],
  ['--nx-color-link', '--nx-color-bg'],
  ['--nx-color-link-hover', '--nx-color-surface'],
  ['--nx-color-on-primary', '--nx-color-primary'],
  ['--nx-color-on-primary', '--nx-color-primary-hover'],
  ['--nx-color-on-primary', '--nx-color-primary-active'],
  ['--nx-color-on-primary', '--nx-color-danger'],
  ['--nx-color-on-primary', '--nx-color-danger-hover'],
  ['--nx-color-on-primary', '--nx-color-danger-active'],
  ['--nx-color-success-text', '--nx-color-success-subtle'],
  ['--nx-color-success-text', '--nx-color-surface'],
  ['--nx-color-warning-text', '--nx-color-warning-subtle'],
  ['--nx-color-warning-text', '--nx-color-surface'],
  ['--nx-color-danger-text', '--nx-color-danger-subtle'],
  ['--nx-color-danger-text', '--nx-color-surface'],
  ['--nx-color-info-text', '--nx-color-info-subtle'],
  ['--nx-indigo-800', '--nx-indigo-100'],
  ['--nx-color-text-on-brand', '--nx-color-surface-brand'],
  ['--nx-color-text-on-brand-muted', '--nx-color-surface-brand'],
  ['--nx-color-accent-on-brand', '--nx-color-surface-brand'],
  ['--nx-neutral-0', '--nx-neutral-900'],
];

const BOUNDARIES = [
  ['--nx-color-border-control', '--nx-color-surface'],
  ['--nx-color-border-control', '--nx-color-bg'],
  ['--nx-color-focus', '--nx-color-surface'],
  ['--nx-color-focus', '--nx-color-bg'],
  ['--nx-color-primary', '--nx-color-surface'],
  ['--nx-color-danger', '--nx-color-surface'],
  ['--nx-color-success', '--nx-color-surface'],
  ['--nx-color-icon-on-brand', '--nx-color-surface-brand-raised'],
  ['--nx-color-share-done', '--nx-color-surface'],
  ['--nx-color-share-progress', '--nx-color-surface'],
  ['--nx-color-share-blocked', '--nx-color-surface'],
  ['--nx-color-share-waiting', '--nx-color-surface'],
];

describe('design tokens', () => {
  it.each(TEXT)('%s on %s reaches 4.5:1 (text)', (foreground, background) => {
    expect(contrast(foreground, background)).toBeGreaterThanOrEqual(4.5);
  });

  it.each(BOUNDARIES)(
    '%s on %s reaches 3:1 (control boundary, focus, icon or drawn part)',
    (foreground, background) => {
      expect(contrast(foreground, background)).toBeGreaterThanOrEqual(3);
    },
  );

  // The parts of the proportion bar touch each other, and a part without tasks is not drawn: any
  // two may be neighbours. 8 is the distance from which two filled shapes are told apart at a
  // glance; the names and the numbers under the bar do not depend on it.
  it.each(Object.keys(VISIONS))('tells every two parts of a proportion apart in %s', (vision) => {
    const parts = Object.keys(tokens).filter((name) => name.startsWith('--nx-color-share-'));

    expect(parts).toHaveLength(4);
    for (const [index, one] of parts.entries()) {
      for (const other of parts.slice(index + 1)) {
        expect(separation(one, other, vision), `${one} and ${other}`).toBeGreaterThanOrEqual(8);
      }
    }
  });

  it('keeps every rgb triplet equal to the color it mirrors', () => {
    const triplets = Object.keys(tokens).filter((name) => name.endsWith('-rgb'));

    expect(triplets.length).toBeGreaterThan(0);
    for (const triplet of triplets) {
      expect(tokens[triplet], triplet).toBe(channels(triplet.slice(0, -'-rgb'.length)).join(', '));
    }
  });

  it('writes raw colors in the primitive scales only', () => {
    const semantic = Object.entries(tokens).filter(([name]) => name.startsWith('--nx-color-'));

    expect(semantic.length).toBeGreaterThan(0);
    for (const [name, value] of semantic) {
      expect(value, name).toMatch(/^var\(--nx-[a-z0-9-]+\)$/);
    }
  });
});
