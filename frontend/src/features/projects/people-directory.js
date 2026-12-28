/**
 * The names of the people of the organization, for a screen that only has their identifiers.
 *
 * A participant of a project is answered as an identifier and a date; the name is in another
 * read, the list of collaborators (`GET /collaborators`), which gives every active member with
 * the name of their last sign-in and nothing else. The directory reads that list page by page,
 * only as far as it takes to name the people asked for, and remembers what it read while the page
 * is open. It is kept in memory and nowhere else.
 *
 * The names are a courtesy on top of a list that is already correct, so nothing here may break
 * that list:
 *
 * - A person the directory cannot name is shown by the end of the identifier, which still tells
 *   two people apart.
 * - The role of leitor is not answered the list of collaborators. For a leitor the directory asks
 *   for nothing and says so, and the screen explains why it shows no names.
 * - A failed read leaves the names unknown and is told to whoever asked for them; it is tried
 *   again the next time names are asked for. The one failure that is not kept here is the one
 *   that is news about the whole page (the organization was suspended, or is no longer the
 *   person's): it is handed back for the page to react to.
 * - Several parts of a page ask at the same time (the participants and each column of the board
 *   of tasks). They share the read in flight: the same page is never asked for twice, and a part
 *   that no longer wants its answer stops waiting without taking the read from the others.
 * - The reads are bounded: an organization with more people than the bound has the others shown
 *   by the end of their identifier.
 */
import { isCancellation, unlessAborted } from '../../shared/utils/cancellation.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { LARGEST_PAGE, listCollaborators } from './projects-api.js';

/**
 * How many pages of collaborators are read at most while the page is open: with the largest page
 * the API answers, the names of a thousand people. Far below the budget of requests of one person
 * (docs/security/RATE_LIMITING.md), and far above the organizations the plans are meant for.
 */
const MOST_PAGES = 10;

/** What a list says when the names of its people could not be read. */
export const NAMES_UNAVAILABLE =
  'Os nomes não puderam ser carregados agora: cada pessoa aparece pelo final do identificador. Atualize a página para tentar de novo.';

/**
 * What became of the names asked for, which the screen may have to explain.
 *
 * @typedef {'named' | 'unavailable' | 'not-offered'} DirectoryState
 * `named`: they were looked up. `unavailable`: a read failed, and people may be missing a name
 * they have. `not-offered`: the person's role is not answered the names.
 */

/**
 * @typedef {object} PeopleDirectory
 * @property {(identityIds: string[], signal?: AbortSignal) => Promise<DirectoryState>} resolve
 *   reads as much of the list as it takes to name these people; never rejects for a failure of
 *   the names themselves, and says what became of them
 * @property {(collaborators: unknown) => void} learn keeps the names of a page of collaborators
 *   that a screen read for a purpose of its own, so that they are not asked for again
 * @property {(identityId: unknown) => string} nameOf the name to show for a person
 * @property {(identityId: unknown) => string | null} knownName the person's name, or null when
 *   the directory does not have it
 */

/**
 * Creates the directory of the page.
 *
 * @param {object} options
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} options.scope the
 *   organization on screen
 * @param {import('../../shared/api/session-api.js').Session} options.session the signed-in
 *   session: the person's own name comes from it, for every role
 * @param {boolean} options.offered whether the person's role is answered the list of
 *   collaborators (permissions.js)
 * @param {(error: unknown) => boolean} options.leavesPage whether a refusal ended what the page
 *   can show (organization-page-host.js)
 * @returns {PeopleDirectory}
 */
export function createPeopleDirectory({ scope, session, offered, leavesPage }) {
  /** Name of each person read so far; null for a person without one. */
  const names = /** @type {Map<string, string | null>} */ (new Map());
  /** Cursor of the next page to read; null before the first read and after the last. */
  let cursor = /** @type {string | null} */ (null);
  let pagesRead = 0;
  /** True once the list was read to its end, or to the bound. */
  let exhausted = false;
  /** The page being read now, for everyone who asks meanwhile; null when none is. */
  let reading = /** @type {Promise<void> | null} */ (null);

  /** A name as text worth showing, or null. */
  const usable = (name) => (typeof name === 'string' && name.trim() ? name.trim() : null);

  const ownName = usable(session.displayName);

  /**
   * Keeps the names of the entries of a page of collaborators.
   *
   * @param {unknown} items the entries, as the API answered them
   */
  function learn(items) {
    for (const item of Array.isArray(items) ? items : []) {
      // Only an entry with the form of one is kept: a name is never tied to something that is
      // not an identifier.
      if (isResourceId(item?.identityId)) {
        names.set(item.identityId.toLowerCase(), usable(item.displayName));
      }
    }
  }

  /** Reads the next page of the list into the directory. */
  async function readNextPage() {
    const page = /** @type {{ items?: unknown, nextCursor?: unknown } | null} */ (
      await listCollaborators(scope, { cursor, limit: LARGEST_PAGE })
    );
    learn(page?.items);
    pagesRead += 1;
    cursor = typeof page?.nextCursor === 'string' && page.nextCursor ? page.nextCursor : null;
    exhausted = cursor === null || pagesRead >= MOST_PAGES;
  }

  /**
   * The read of the next page: the one in flight when there is one, or a new one.
   *
   * It carries the signal of nobody who asked. It ends with the page of the document, when the
   * scope is closed; until then what it brings is kept, whoever stopped waiting for it.
   *
   * @returns {Promise<void>}
   */
  function nextPage() {
    if (reading === null) {
      reading = readNextPage().finally(() => {
        reading = null;
      });
      // Everyone who asked may have stopped waiting: a failure is then nobody's to handle.
      reading.catch(() => {});
    }
    return reading;
  }

  /**
   * The person's name, or null when the directory does not have it.
   *
   * @param {unknown} identityId
   * @returns {string | null}
   */
  function knownName(identityId) {
    if (typeof identityId !== 'string') {
      return null;
    }
    // The person's own name comes from the session, so every role sees it, a leitor included.
    if (identityId === session.identityId && ownName) {
      return ownName;
    }
    return names.get(identityId.toLowerCase()) ?? null;
  }

  return {
    learn,
    knownName,
    async resolve(identityIds, signal) {
      if (!offered) {
        return 'not-offered';
      }
      const missing = () =>
        identityIds.some((id) => typeof id === 'string' && !names.has(id.toLowerCase()));
      try {
        while (!exhausted && missing()) {
          await unlessAborted(nextPage(), signal);
        }
      } catch (error) {
        if (isCancellation(error) || leavesPage(error)) {
          throw error;
        }
        // The names stay unknown and the list they decorate is shown anyway.
        return 'unavailable';
      }
      return 'named';
    },
    nameOf(identityId) {
      const known = knownName(identityId);
      if (known) {
        return known;
      }
      return typeof identityId === 'string' && identityId
        ? `Pessoa (final ${identityId.slice(-4)})`
        : 'Pessoa';
    },
  };
}
