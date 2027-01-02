/**
 * Os eventos da trilha de auditoria, filtrados, e página por página.
 *
 * Cada evento diz quem fez o quê, quando, e em que item. Ele leva ao projeto quando nomeia um, e a
 * todos os eventos do mesmo item. O que não pode dizer, ele não finge: a trilha não guarda o nome
 * de um projeto, de uma tarefa ou de uma pessoa convidada, e os nomes das pessoas são os que elas
 * têm hoje.
 *
 * A lista só lê. Uma seleção nova é uma lista nova: a que está na tela é descartada com o que tinha
 * em andamento, porque um cursor pertence aos filtros para os quais foi emitido.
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

/** Escreve um texto só quando é outro, para o que não mudou não ser anunciado de novo. */
function write(element, text) {
  if (element.textContent !== text) {
    element.textContent = text;
  }
}

/**
 * Cria os filtros e a lista.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão da pessoa
 *   conectada: do que ela mesma fez se diz que foi ela
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por onde passa toda requisição da página
 * @param {import('../../shared/api/people-directory.js').PeopleDirectory} context.directory os
 *   nomes das pessoas
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que a lista pede à página
 * @returns {{ element: HTMLElement, open: () => void, refresh: () => void, cancel: () => void }}
 */
export function createEventList({ session, organization, scope, directory, page }) {
  let selection = auditSelectionInAddress();

  const namesNote = el('p', {
    className: 'nx-people__note',
    text: NAMES_UNAVAILABLE,
    attrs: { hidden: true },
  });

  /** Lê uma página de eventos, com os nomes das pessoas a quem eles dizem respeito. */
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
    // Uma leitura abandonada no meio do caminho nada diz sobre o que está na tela.
    if (!signal.aborted) {
      namesNote.hidden = !missing;
      nameItem();
    }
    return result;
  }

  /**
   * Os caminhos a partir de um evento. Todo evento usa as mesmas palavras para eles, então cada
   * link também diz, para o leitor de tela, de que item se trata.
   *
   * @param {AuditEvent} event
   * @param {string} item o item do evento, como está escrito na linha dele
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
    // Já está na tela quando a lista é o histórico desse mesmo item.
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
   * Desenha um evento. Nomes são dados digitados por pessoas, escritos como texto.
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

  /** O que a lista diz quando nada corresponde, ou quando ainda não há nada. */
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

  /** A lista da seleção atual, ainda sem leitura. */
  const createView = () =>
    pagedList({
      label: 'Eventos da organização',
      loadingLabel: 'Carregando os eventos',
      className: 'nx-people nx-timeline',
      loadPage,
      renderItem: eventItem,
      renderEmpty: emptyList,
      onFailure: page.leavesPage,
    });

  let view = createView();
  const holder = el('div', {}, [view.element]);

  // Qual é o item na tela, quando a lista é o histórico de um só, e o caminho de volta a todos.
  const itemTitle = el('p', { className: 'nx-note__title mb-0' });
  const itemScope = el('p', { className: 'nx-note__text mb-0' });
  const seeAll = el('button', {
    className: 'btn btn-secondary btn-sm',
    text: 'Ver todos os itens',
    attrs: { type: 'button' },
  });
  seeAll.addEventListener('click', () => {
    select({ item: null });
    // O botão é escondido junto com a nota: o foco vai para os filtros, logo abaixo dela.
    filters.focus();
  });
  const itemNote = el('div', { className: 'nx-note nx-stack nx-stack--sm' }, [
    itemTitle,
    itemScope,
    el('div', {}, [seeAll]),
  ]);

  /**
   * Escreve de que item a lista trata. Perguntado de novo depois de cada página lida, porque, até
   * os nomes serem conhecidos, uma pessoa é mostrada pelo fim do identificador. Só é escrito quando
   * diz outra coisa: a nota fica na região viva da página, e escrever o mesmo texto de novo o faria
   * ser anunciado a cada página.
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
   * Muda o que está sendo visto: guarda no endereço e lê os eventos correspondentes.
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

  /** Volta a mostrar todos os eventos. */
  function clearFilters() {
    filters.reset();
    select(NOTHING_SELECTED);
    // Usado a partir do estado vazio, o botão some com ele: o foco vai para os filtros que a pessoa
    // acabou de limpar, e não para o topo do documento.
    filters.focus();
  }

  const filters = auditFilterForm({
    selection,
    onApply: (chosen) =>
      // Um item pertence a um tipo: com outro tipo escolhido, ele não é mais o que se quer.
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
