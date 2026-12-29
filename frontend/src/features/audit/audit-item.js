/**
 * How the item of an event is written: the type, and what tells it from the others of its type.
 *
 * The trail keeps identifiers and no names (docs/architecture/AUDIT.md), so a project, a task and
 * an invitation are told apart by the end of their identifier. A person is an exception: the name
 * they have today is in the list of collaborators (people-directory.js).
 */
import { resourceTypeOf } from './audit-catalog.js';

/** The end of an identifier, enough to tell two items of a page apart. */
const ending = (id) => `final ${id.slice(-4)}`;

/**
 * The person an event was done to, when the event names one.
 *
 * The identifier of a membership is the person's. The one of a participant is
 * `<project>:<person>`.
 *
 * @param {{ resourceType: unknown, resourceId: unknown }} event
 * @returns {string | null}
 */
export function personOf({ resourceType, resourceId }) {
  if (typeof resourceId !== 'string') {
    return null;
  }
  if (resourceType === 'membership') {
    return resourceId;
  }
  return resourceType === 'project_member' ? (resourceId.split(':')[1] ?? null) : null;
}

/**
 * Writes the item of an event.
 *
 * @param {{ resourceType: unknown, resourceId: unknown }} event
 * @param {(identityId: string) => string} nameOf the name a person is shown by
 * @returns {string} "Projeto (final 3f10)", "Membro: Carla Dias"; a type the interface has no
 *   name for is said to be unknown, never shown as its code
 */
export function describeItem({ resourceType, resourceId }, nameOf) {
  const type = resourceTypeOf(resourceType);
  if (type === null) {
    return 'Tipo de item que esta tela ainda não conhece';
  }
  if (type.code === 'organization' || typeof resourceId !== 'string') {
    return type.label;
  }
  const person = personOf({ resourceType, resourceId });
  if (type.code === 'project_member') {
    const project = ending(resourceId.split(':')[0]);
    return person === null
      ? `${type.label} (projeto ${project})`
      : `${type.label}: ${nameOf(person)} (projeto ${project})`;
  }
  return person === null
    ? `${type.label} (${ending(resourceId)})`
    : `${type.label}: ${nameOf(person)}`;
}
