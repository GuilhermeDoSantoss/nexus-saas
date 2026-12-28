/**
 * The first access to an organization: what is missing before its numbers say anything.
 *
 * An organization that has just been created has nothing to count. Instead of a wall of zeros, the
 * overview shows the way to the first task: create a project, bring the people in, write down the
 * work. Each step is marked from the numbers the backend answers, never from a flag kept in the
 * browser, so a person finds the same on every device.
 *
 * It ends by itself: from the first task on, or once a project was archived, the numbers take its
 * place. They are the numbers of what the person reads. A gestor who participates in no project
 * finds the steps in an organization that already works, and the first one tells them to ask for
 * the project that may already exist.
 */
import { CircleCheck, Circle } from 'lucide';
import { icon } from '../../shared/components/icon.js';
import { NEW_MARK, membersAddress, projectsAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { canCreateProject, canManageInvitations } from '../../shared/utils/permissions.js';

/** @typedef {import('./dashboard-api.js').Summary} Summary */

/**
 * @typedef {object} FirstStep
 * @property {string} title what to do
 * @property {string} description why, or how
 * @property {boolean} done whether the numbers show that it already happened
 * @property {{ label: string, href: string } | null} action where it is done; null once it is
 *   done, or while an earlier step is missing
 */

/** Every task the summary counts, whatever its state. */
const countedTasks = ({ todo, inProgress, blocked, done, canceled }) =>
  todo + inProgress + blocked + done + canceled;

/**
 * The steps to show, or null when the numbers are what the person should see.
 *
 * @param {Summary} summary the numbers of the organization, as the API answered them
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization the
 *   organization on screen, with the person's role in it
 * @returns {FirstStep[] | null} null too for a role that does not create projects: none of the
 *   steps would be theirs to take
 */
export function firstSteps(summary, organization) {
  const started = countedTasks(summary.tasks) > 0 || summary.projects.archived > 0;
  if (started || !canCreateProject(organization.role)) {
    return null;
  }
  const hasProject = summary.projects.active > 0;
  const hasPeople = summary.activeMembers !== null && summary.activeMembers > 1;
  const steps = [
    {
      title: 'Crie um projeto',
      // Somebody who reads only their own projects may simply not be in one yet.
      description:
        summary.scope === 'ASSIGNED' && !hasProject
          ? 'Um projeto reúne as tarefas de uma entrega e as pessoas que participam dela. Se ele já existe, peça a quem conduz um projeto para adicionar você como participante.'
          : 'Um projeto reúne as tarefas de uma entrega e as pessoas que participam dela.',
      done: hasProject,
      action: hasProject
        ? null
        : { label: 'Criar projeto', href: projectsAddress(organization.id, { [NEW_MARK]: '1' }) },
    },
    canManageInvitations(organization.role) && {
      title: 'Convide quem vai trabalhar com você',
      description:
        'Você cria um link de convite com o papel de cada pessoa e entrega a ela. Este passo se completa quando alguém aceitar.',
      done: hasPeople,
      action: hasPeople
        ? null
        : { label: 'Convidar pessoas', href: membersAddress(organization.id, { [NEW_MARK]: '1' }) },
    },
    {
      title: 'Escreva as primeiras tarefas',
      description: hasProject
        ? 'Abra o projeto e crie uma tarefa. A partir dela, esta página mostra o andamento do trabalho.'
        : 'Dentro do projeto, cada tarefa tem situação, responsável e prazo.',
      done: false,
      action: hasProject
        ? { label: 'Abrir projetos', href: projectsAddress(organization.id) }
        : null,
    },
  ];
  return /** @type {FirstStep[]} */ (steps.filter(Boolean));
}

/**
 * Draws the steps.
 *
 * @param {FirstStep[]} steps
 * @returns {HTMLElement} a card named by its title
 */
export function firstStepsCard(steps) {
  const done = steps.filter((step) => step.done).length;
  return el('section', { className: 'card', attrs: { 'aria-labelledby': 'first-steps-title' } }, [
    el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
      el('div', { className: 'nx-section-header' }, [
        el('h2', {
          className: 'card-title mb-0',
          text: 'Primeiros passos',
          attrs: { id: 'first-steps-title' },
        }),
        el('span', { className: 'badge nx-badge', text: `${done} de ${steps.length} feitos` }),
      ]),
      el(
        'ol',
        { className: 'nx-steps' },
        steps.map((step) =>
          el('li', { className: `nx-steps__item${step.done ? ' nx-steps__item--done' : ''}` }, [
            icon(step.done ? CircleCheck : Circle, { className: 'nx-icon--lg nx-steps__mark' }),
            el('div', { className: 'nx-steps__body' }, [
              el('h3', { className: 'nx-steps__title' }, [
                step.title,
                // The mark is a drawing; the word says the same to who does not see it.
                step.done && el('span', { className: 'visually-hidden', text: ' (feito)' }),
              ]),
              el('p', { className: 'nx-steps__description', text: step.description }),
            ]),
            step.action &&
              el('a', {
                className: 'btn btn-secondary btn-sm nx-steps__action',
                text: step.action.label,
                attrs: { href: step.action.href },
              }),
          ]),
        ),
      ),
    ]),
  ]);
}
