/**
 * O que aconteceu há pouco na organização, para um proprietário ou um administrador.
 *
 * Os eventos mais recentes da trilha de auditoria, e o caminho até ela inteira (a página de
 * auditoria). Mais ninguém recebe a trilha, e por isso a página nem cria este cartão para outro
 * papel. A trilha não guarda o nome de um projeto, de uma tarefa ou de uma pessoa convidada: um
 * evento diz o que foi feito e por quem, e leva ao projeto quando nomeia um.
 */
import { listAuditEvents } from '../../shared/api/audit-trail.js';
import { avatar } from '../../shared/components/avatar.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { auditAddress, projectAddress } from '../../shared/utils/app-routes.js';
import { actorName, describeAction, projectOf } from '../../shared/utils/audit-events.js';
import { dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';

/** @typedef {import('../../shared/utils/audit-events.js').AuditEvent} AuditEvent */

/**
 * Quantos eventos o cartão mostra: o que cabe ao lado do resto da página sem rolá-la.
 *
 * Um ato pode escrever vários eventos: remover alguém também registra cada tarefa que ficou sem
 * responsável, cada projeto e cada convite. Eles são mostrados um a um, como a trilha os tem, e
 * podem ocupar o cartão inteiro.
 */
const EVENTS_SHOWN = 8;

/**
 * Cria o cartão com os eventos mais recentes.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão em uso: dos
 *   atos da própria pessoa, diz-se que são dela
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por que passa toda requisição da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que o cartão pede à página
 * @returns {import('../../shared/components/loaded-region.js').LoadedRegion} `element` é o cartão
 */
export function createRecentActivity({ session, organization, scope, page }) {
  /**
   * Desenha um evento. Nomes são dados digitados por pessoas, escritos como texto.
   *
   * @param {AuditEvent} event
   * @returns {HTMLElement}
   */
  function eventItem(event) {
    const projectId = projectOf(event);
    return el('li', { className: 'nx-activity__item' }, [
      // Sem nome (a equipe que opera o Nexus, uma rotina, alguém sem nome registrado), o avatar é o
      // ícone neutro.
      avatar({ name: event.actor?.currentDisplayName }),
      el('div', {}, [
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
        : el('ol', { className: 'nx-activity nx-timeline' }, items.map(eventItem)),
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
