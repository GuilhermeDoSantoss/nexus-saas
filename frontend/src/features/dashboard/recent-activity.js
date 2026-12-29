/**
 * What happened lately in the organization, for a proprietário or an administrador.
 *
 * The latest events of the audit trail, and the way to the whole of it (the audit page). Nobody
 * else is answered the trail, so the page does not even create this card for another role. The
 * trail keeps no name of a project, of a task or of an invited person: an event says what was done
 * and by whom, and leads to the project when it names one.
 */
import { listAuditEvents } from '../../shared/api/audit-trail.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { auditAddress, projectAddress } from '../../shared/utils/app-routes.js';
import { actorName, describeAction, projectOf } from '../../shared/utils/audit-events.js';
import { dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';

/** @typedef {import('../../shared/utils/audit-events.js').AuditEvent} AuditEvent */

/**
 * How many events the card shows: what fits next to the rest of the page without scrolling it.
 *
 * One act may write several events: removing somebody also records each task left without
 * assignee, each project and each invitation. They are shown one by one, as the trail has them,
 * and may take the whole card.
 */
const EVENTS_SHOWN = 8;

/**
 * Creates the card with the latest events.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in
 *   session: the person's own acts are said to be theirs
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the card asks of the page
 * @returns {import('../../shared/components/loaded-region.js').LoadedRegion} `element` is the card
 */
export function createRecentActivity({ session, organization, scope, page }) {
  /**
   * Draws one event. Names are data typed by people, written as text.
   *
   * @param {AuditEvent} event
   * @returns {HTMLElement}
   */
  function eventItem(event) {
    const projectId = projectOf(event);
    return el('li', { className: 'nx-activity__item' }, [
      el('p', { className: 'nx-activity__text' }, [
        el('strong', { text: actorName(event, session.identityId) }),
        ` ${describeAction(event)}`,
      ]),
      el('p', { className: 'nx-activity__meta' }, [
        dateElement(event.occurredAt, { withTime: true }),
        projectId &&
          el('a', {
            text: 'Abrir projeto',
            attrs: { href: projectAddress(organization.id, projectId) },
          }),
      ]),
    ]);
  }

  const region = createLoadedRegion({
    loadingLabel: 'Carregando as atividades recentes',
    unavailableText: 'As atividades recentes não puderam ser lidas agora.',
    read: (signal) => listAuditEvents(scope, { limit: EVENTS_SHOWN, signal }),
    accepts: (answer) => Array.isArray(/** @type {{ items?: unknown } | null} */ (answer)?.items),
    draw: (/** @type {{ items: AuditEvent[] }} */ { items }) => [
      items.length === 0
        ? el('p', {
            className: 'text-secondary mb-0',
            text: 'Nenhuma atividade registrada ainda.',
          })
        : el('ol', { className: 'nx-activity' }, items.map(eventItem)),
    ],
    page,
  });
  return {
    ...region,
    element: el('section', { className: 'card', attrs: { 'aria-labelledby': 'activity-title' } }, [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('div', {}, [
          el('h2', {
            className: 'card-title',
            text: 'Atividades recentes',
            attrs: { id: 'activity-title' },
          }),
          el('p', {
            className: 'nx-activity__audience',
            text: 'Visíveis apenas para proprietários e administradores.',
          }),
        ]),
        region.element,
        el('p', { className: 'nx-card-more' }, [
          el('a', {
            text: 'Ver o histórico completo',
            attrs: { href: auditAddress(organization.id) },
          }),
        ]),
      ]),
    ]),
  };
}
