/**
 * What becomes of a form when the resource it edits was changed by somebody else meanwhile.
 *
 * Several people can change the same project or task. A form is opened on one version (the
 * base); when it is sent, the API may answer `412`: the resource is now at another version (the
 * current one). Two things must hold from there, and this module is where both are decided:
 *
 * - Nothing the person typed is lost. A field they changed keeps what they wrote.
 * - Nothing somebody else changed is overwritten without the person seeing it. A field they did
 *   not touch takes the current value, so the next save does not bring an old value back. A field
 *   both changed, to different values, is a conflict: the form keeps what the person wrote, the
 *   screen shows the current value next to it, and only a save made after that, deliberately,
 *   replaces it.
 *
 * The comparison is by field and by value, with `===`: the caller compares values it has already
 * normalized the way the API stores them (a name without surrounding spaces, an absent
 * description as `null`). Pure functions: no request, no document.
 */

/**
 * @template {Record<string, unknown>} T
 * @typedef {object} MergeResult
 * @property {T} values what the form shows from now on: the person's value for the fields they
 *   changed, the current value for the others
 * @property {Array<keyof T & string>} adopted fields the person had not touched and that somebody
 *   else changed: they now show the current value
 * @property {Array<{ field: keyof T & string, mine: unknown, theirs: unknown }>} conflicts fields
 *   both changed, to different values: `mine` stays in the form, `theirs` is the current value
 */

/**
 * Brings a form up to the current version of what it edits.
 *
 * @template {Record<string, unknown>} T
 * @param {object} versions
 * @param {Array<keyof T & string>} versions.fields the fields the form edits
 * @param {T} versions.base the values the form was opened with
 * @param {T} versions.typed the values in the form now
 * @param {T} versions.current the values of the version in force
 * @returns {MergeResult<T>}
 */
export function mergeWithCurrent({ fields, base, typed, current }) {
  const values = /** @type {T} */ ({});
  /** @type {MergeResult<T>['adopted']} */
  const adopted = [];
  /** @type {MergeResult<T>['conflicts']} */
  const conflicts = [];
  for (const field of fields) {
    const mineChanged = typed[field] !== base[field];
    const theirsChanged = current[field] !== base[field];
    if (!mineChanged) {
      values[field] = current[field];
      if (theirsChanged) {
        adopted.push(field);
      }
    } else {
      values[field] = typed[field];
      // Both arrived at the same value: there is nothing to choose between.
      if (theirsChanged && typed[field] !== current[field]) {
        conflicts.push({ field, mine: typed[field], theirs: current[field] });
      }
    }
  }
  return { values, adopted, conflicts };
}

/**
 * The fields of a form that differ from the version it was opened with: what a partial update
 * sends. A field the person did not change is left out, so it can never overwrite what somebody
 * else did to it.
 *
 * @template {Record<string, unknown>} T
 * @param {object} versions
 * @param {Array<keyof T & string>} versions.fields the fields the form edits
 * @param {T} versions.base the values the form was opened with
 * @param {T} versions.typed the values in the form now
 * @returns {Partial<T>} only the fields that changed; empty when none did
 */
export function changedFields({ fields, base, typed }) {
  const changes = /** @type {Partial<T>} */ ({});
  for (const field of fields) {
    if (typed[field] !== base[field]) {
      changes[field] = typed[field];
    }
  }
  return changes;
}
