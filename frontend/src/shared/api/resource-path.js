/**
 * The path of one resource of an organization, from an identifier received in a response.
 *
 * A list answers identifiers, and the next request puts one of them in its path
 * (`/projects/<id>`, `/members/<id>`). The value is checked for form first, here, once for every
 * screen: whatever is not an identifier never becomes a segment of a path, so a response that is
 * wrong, or an address somebody edited, cannot point a request anywhere else. The organization
 * scope (organization-scope.js) refuses a path that leaves the organization; this refuses the
 * malformed segment before it gets that far.
 */
import { isResourceId } from '../utils/identifiers.js';

/**
 * The path of one resource under its collection.
 *
 * @param {string} collection path of the collection, for instance `/members`
 * @param {unknown} id identifier of the resource
 * @returns {string} the path of the resource under the organization
 * @throws {TypeError} when `id` does not have the form of an identifier
 */
export function resourcePath(collection, id) {
  if (!isResourceId(id)) {
    throw new TypeError('A resource path needs the identifier the backend listed');
  }
  return `${collection}/${id}`;
}
