/**
 * The short name of an organization: the form the API accepts, and a suggestion made from the
 * name.
 *
 * The short name (the API calls it `slug`) is 3 to 63 characters, lower-case letters and digits in
 * groups separated by single hyphens, and unique in the platform. The form suggests one from the
 * name so that most people never have to think about the rule; the person can always type another.
 *
 * The checks here are a courtesy that answers before a request is made. The backend validates
 * again, is the only authority on the form, and is the only one that knows whether a short name is
 * taken.
 */

/** Shortest and longest short name the API accepts. */
export const SLUG_MIN_LENGTH = 3;
export const SLUG_MAX_LENGTH = 63;

/** Longest name the API accepts, counted in characters as a person counts them (code points). */
export const NAME_MAX_LENGTH = 150;

/** The form the API accepts: groups of lower-case letters and digits, joined by single hyphens. */
const SLUG = /^[a-z0-9]+(-[a-z0-9]+)*$/;

/**
 * Whether a short name has the form the API accepts.
 *
 * @param {string} slug what the person typed, already trimmed
 * @returns {boolean} true when the form and the length are acceptable
 */
export function isValidSlug(slug) {
  return slug.length >= SLUG_MIN_LENGTH && slug.length <= SLUG_MAX_LENGTH && SLUG.test(slug);
}

/**
 * Suggests a short name for a name.
 *
 * Accents are removed rather than dropped with their letter ("Estúdio Ação" becomes
 * `estudio-acao`), every run of anything else becomes one hyphen, and the result is cut to the
 * longest accepted length without ending in a hyphen. A name with too little to work with (one
 * letter, or only symbols) yields a suggestion shorter than the minimum, or none: the form then
 * shows what the person must complete, instead of inventing characters.
 *
 * @param {string} name the name of the organization, as typed
 * @returns {string} a suggestion; possibly empty or too short, never otherwise malformed
 */
export function suggestSlug(name) {
  return (
    name
      // Decomposed, so a letter and its accent are separate characters and the accent can go.
      .normalize('NFD')
      .replace(/\p{Diacritic}/gu, '')
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '')
      .slice(0, SLUG_MAX_LENGTH)
      .replace(/-+$/, '')
  );
}
