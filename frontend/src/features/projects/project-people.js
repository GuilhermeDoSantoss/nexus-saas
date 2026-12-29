/**
 * Who takes part in a project, read whole: the identifiers a screen needs before it can offer a
 * choice among the participants.
 *
 * The list on screen (participant-list.js) reads one page at a time. A choice cannot: the dialog
 * that adds people has to mark who already takes part, the filter of the tasks has to offer
 * everybody a task may be assigned to. Those read every participant, up to a bound.
 *
 * Whoever may be assigned a task is narrower. A leitor takes part in projects and cannot be given
 * a task (`422 task.assignee_not_eligible`), and the list of participants does not say the role
 * of anybody: it comes from the list of members, which the roles that assign tasks can read.
 */
import { LARGEST_PAGE } from '../../shared/api/cursor-pager.js';
import { listMembers } from '../../shared/api/organization-members.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { listParticipants } from './projects-api.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/**
 * How many pages of a list are read at most: with the largest page the API answers, a thousand
 * people. Far above the projects the plans are meant for, and a bound all the same: a list that
 * never ended would otherwise be read for ever.
 */
const MOST_PAGES = 10;

/** The entries of a page of a list, whatever came in its place. */
const itemsOf = (result) => (Array.isArray(result?.items) ? result.items : []);

/**
 * The identifiers of the people of a page of a list, keeping only what has the form of one.
 *
 * @param {unknown} result a page, as the API answered it
 * @returns {string[]}
 */
export function identifiersOf(result) {
  return itemsOf(result)
    .map((item) => item?.identityId)
    .filter(isResourceId);
}

/**
 * Reads a list page by page until its end, the bound, or until whoever reads has enough.
 *
 * @param {(cursor: string | null) => Promise<unknown>} readPage reads the page of a cursor
 * @param {(result: unknown) => boolean} keep takes what matters of a page; answers false when
 *   nothing more is needed
 * @returns {Promise<boolean>} false when the bound was reached with pages left to read
 */
async function readPages(readPage, keep) {
  let cursor = /** @type {string | null} */ (null);
  for (let pages = 0; pages < MOST_PAGES; pages += 1) {
    const result = /** @type {{ nextCursor?: unknown } | null} */ (await readPage(cursor));
    if (!keep(result)) {
      return true;
    }
    cursor = typeof result?.nextCursor === 'string' && result.nextCursor ? result.nextCursor : null;
    if (cursor === null) {
      return true;
    }
  }
  return false;
}

/**
 * Reads who takes part in a project.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {AbortSignal} [signal] cancels the reads when aborted
 * @returns {Promise<{ ids: Set<string>, complete: boolean }>} the identifiers, in the order of
 *   the list; `complete` is false when the project has more participants than are read
 */
export async function readParticipantIds(scope, projectId, signal) {
  const ids = /** @type {Set<string>} */ (new Set());
  const complete = await readPages(
    (cursor) => listParticipants(scope, projectId, { cursor, limit: LARGEST_PAGE, signal }),
    (result) => {
      identifiersOf(result).forEach((id) => ids.add(id));
      return true;
    },
  );
  return { ids, complete };
}

/**
 * Reads who a task of a project may be assigned to: its participants who are not leitores.
 *
 * The answer is a courtesy, like everything a screen offers: somebody may leave the project or
 * change role before the task is saved, and the backend refuses the assignment then.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {AbortSignal} [signal] cancels the reads when aborted
 * @returns {Promise<Array<import('../../shared/api/organization-members.js').Member>>} the
 *   members, in the order of the list of members, with the name each has
 * @throws {import('../../shared/api/problem.js').ApiError} `403` when the role is not answered
 *   the list of members, or a failure of the service
 */
export async function readAssignableMembers(scope, projectId, signal) {
  const { ids } = await readParticipantIds(scope, projectId, signal);
  const missing = new Set(ids);
  const assignable = [];
  if (missing.size === 0) {
    return assignable;
  }
  await readPages(
    (cursor) => listMembers(scope, { status: 'ACTIVE', cursor, limit: LARGEST_PAGE, signal }),
    (result) => {
      for (const member of itemsOf(result)) {
        if (missing.delete(member?.identityId) && member.role !== 'VIEWER') {
          assignable.push(member);
        }
      }
      // Every participant was found: the rest of the organization does not matter here.
      return missing.size > 0;
    },
  );
  return assignable;
}
