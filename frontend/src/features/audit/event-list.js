/**
 * The events of the audit trail, filtered, and page by page.
 *
 * Each event says who did what, when, and to which item. It leads to the project when it names
 * one, and to every event of the same item. What it cannot say, it does not pretend to: the trail
 * keeps no name of a project, of a task or of an invited person, and the names of people are the
 * ones they have today.
 *
 * The list only reads. A new selection is a new list: the one on screen is dropped with what it
 * had in flight, because a cursor belongs to the filters it was issued for.
 */
import { History, SearchX } from 'lucide';
import { listAuditEvents } from '../../shared/api/audit-trail.js';
import { NAMES_UNAVAILABLE } from '../../shared/api/people-directory.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { metaLine } from '../../shared/components/meta-line.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { auditAddress, projectAddress } from '../../shared/utils/app-routes.js';
import { actorName, describeAction, projectOf } from '../../shared/utils/audit-events.js';
import { dateElement } from '../../shared/utils/dates.js';
import { el, render } from '../../shared/utils/dom.js';
import { UNKNOWN_RESOURCE_ICON, isItemOf, resourceTypeOf } from './audit-catalog.js';
import {
  NOTHING_SELECTED,
  auditFilterForm,
  auditQuery,
  auditSelectionInAddress,
  isFiltered,
  keepAuditSelection,
} from './audit-filters.js';
import { describeItem, personOf } from './audit-item.js';

/** @typedef {import('../../shared/utils/audit-events.js').AuditEvent} AuditEvent */
/** @typedef {import('./audit-filters.js').AuditSelection} AuditSelection */

/** Writes a text only when it is another one, so that what did not change is not announced again. */
function write(element, text) {
  if (element.textContent !== text) {
    element.textContent = text;
  }
}

/**
 * Creates the filters and the list.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in
 *   session: the person's own acts are said to be theirs
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/api/people-directory.js').PeopleDirectory} context.directory the
 *   names of the people
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the list asks of the page
 * @returns {{ element: HTMLElement, open: () => void, refresh: () => void, cancel: () => void }}
 */
export function createEventList({ session, organization, scope, directory, page }) {
  let selection = auditSelectionInAddress();

  const namesNote = el('p', {
    className: 'nx-people__note',
    text: NAMES_UNAVAILABLE,
    attrs: { hidden: true },
  });

  /** Reads one page of events, with the names of the people they were done to. */
  async function loadPage({ cursor, limit, signal }) {
    const result = await listAuditEvents(scope, {
      ...auditQuery(selection),
      cursor,
      limit,
      signal,
    });
    const people = [
      ...(Array.isArray(result?.items) ? result.items : []),
      { resourceType: selection.type, resourceId: selection.item },
    ]
      .map((item) => personOf(item))
      .filter((id) => id !== null);
    const missing = (await directory.resolve(people, signal)) === 'unavailable';
    // A read that was dropped meanwhile says nothing about what is on screen.
    if (!signal.aborted) {
      namesNote.hidden = !missing;
      nameItem();
    }
    return result;
  }

  /**
   * The ways on from an event. Every event has the same words for them, so each link also says,
   * for a screen reader, which item it is about.
   *
   * @param {AuditEvent} event
   * @param {string} item the item of the event, as written in its entry
   * @returns {HTMLElement[]}
   */
  function linksOf(event, item) {
    const link = (text, href) =>
      el('a', { text, attrs: { href, 'aria-label': `${text}: ${item}` } });
    const links = [];
    const projectId = projectOf(event);
    if (projectId) {
      links.push(link('Abrir projeto', projectAddress(organization.id, projectId)));
    }
    const type = resourceTypeOf(event.resourceType);
    // Already on screen when the list is the history of that very item.
    if (type?.history && isItemOf(type, event.resourceId) && selection.item !== event.resourceId) {
      links.push(
        link(
          type.history,
          auditAddress(organization.id, { type: type.code, item: event.resourceId }),
        ),
      );
    }
    return links;
  }

  /**
   * Draws one event. Names are data typed by people, written as text.
   *
   * @param {AuditEvent} event
   * @returns {HTMLElement}
   */
  function eventItem(event) {
    const item = describeItem(event, directory.nameOf);
    const links = linksOf(event, item);
    return el('li', { className: 'nx-people__item' }, [
      el('span', { className: 'nx-people__icon' }, [
        icon(resourceTypeOf(event.resourceType)?.iconNode ?? UNKNOWN_RESOURCE_ICON),
      ]),
      el('div', { className: 'nx-people__body' }, [
        el('p', { className: 'nx-activity__text' }, [
          el('strong', { text: actorName(event, session.identityId) }),
          ` ${describeAction(event)}`,
        ]),
        metaLine([dateElement(event.occurredAt, { withTime: true }), el('span', { text: item })]),
      ]),
      links.length > 0 && el('div', { className: 'nx-people__aside nx-event-links' }, links),
    ]);
  }

  /** What the list says when nothing matches, or when there is nothing yet. */
  function emptyList() {
    if (!isFiltered(selection)) {
      return emptyState({
        iconNode: History,
        title: 'Nenhum evento registrado ainda',
        description: 'O que for feito nesta organização aparece aqui.',
      });
    }
    const clear = el('button', {
      className: 'btn btn-secondary',
      text: 'Ver todos os eventos',
      attrs: { type: 'button' },
    });
    clear.addEventListener('click', clearFilters);
    return emptyState({
      iconNode: SearchX,
      title: 'Nenhum evento com estes filtros',
      description: 'Mude o recurso, a ação ou o período, ou veja todos os eventos.',
      actions: [clear],
    });
  }

  /** The list for the current selection, not yet read. */
  const createView = () =>
    pagedList({
      label: 'Eventos da organização',
      loadingLabel: 'Carregando os eventos',
      className: 'nx-people',
      loadPage,
      renderItem: eventItem,
      renderEmpty: emptyList,
      onFailure: page.leavesPage,
    });

  let view = createView();
  const holder = el('div', {}, [view.element]);

  // Which single item is on screen, when the list is the history of one, and the way back to all
  // of them.
  const itemTitle = el('p', { className: 'nx-note__title mb-0' });
  const itemScope = el('p', { className: 'nx-note__text mb-0' });
  const seeAll = el('button', {
    className: 'btn btn-secondary btn-sm',
    text: 'Ver todos os itens',
    attrs: { type: 'button' },
  });
  seeAll.addEventListener('click', () => {
    select({ item: null });
    // The button is hidden with the note: the focus goes to the filters, right under it.
    filters.focus();
  });
  const itemNote = el('div', { className: 'nx-note nx-stack nx-stack--sm' }, [
    itemTitle,
    itemScope,
    el('div', {}, [seeAll]),
  ]);

  /**
   * Writes which item the list is about. Asked again after every page read, because until the
   * names are known a person is shown by the end of the identifier. Written only when it says
   * something else: the note is in the live region of the page, and writing the same text again
   * would have it announced at every page.
   */
  function nameItem() {
    const type = selection.item === null ? null : resourceTypeOf(selection.type);
    itemNote.hidden = type === null;
    if (type !== null) {
      const item = { resourceType: type.code, resourceId: selection.item };
      write(itemTitle, type.history);
      write(itemScope, `${describeItem(item, directory.nameOf)}. ${type.historyScope}`);
    }
  }

  /**
   * Changes what is being looked at: keeps it in the address and reads the events for it.
   *
   * @param {Partial<AuditSelection>} change
   */
  function select(change) {
    selection = { ...selection, ...change };
    keepAuditSelection(selection);
    nameItem();
    namesNote.hidden = true;
    view.cancel();
    view = createView();
    render(holder, view.element);
    void view.open();
  }

  /** Shows every event again. */
  function clearFilters() {
    filters.reset();
    select(NOTHING_SELECTED);
    // Used from the empty state, the button is gone with it: the focus goes to the filters the
    // person has just cleared, not to the top of the document.
    filters.focus();
  }

  const filters = auditFilterForm({
    selection,
    onApply: (chosen) =>
      // One item belongs to one type: with another type chosen, it is no longer what is wanted.
      select({ ...chosen, item: chosen.type === selection.type ? selection.item : null }),
    onClear: () => select(NOTHING_SELECTED),
  });
  nameItem();

  return {
    element: el('div', { className: 'nx-stack' }, [itemNote, filters.element, namesNote, holder]),
    open: () => void view.open(),
    refresh: () => void view.refresh(),
    cancel: () => view.cancel(),
  };
}
