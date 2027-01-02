/**
 * O primeiro acesso a uma organização: o que falta para os números dela dizerem alguma coisa.
 *
 * Uma organização recém-criada não tem o que contar. Em vez de uma parede de zeros, a visão geral
 * mostra o caminho até a primeira tarefa: criar um projeto, trazer as pessoas, escrever o trabalho.
 * Cada passo é marcado a partir dos números que o backend responde, nunca de um sinal guardado no
 * navegador, e assim a pessoa encontra o mesmo em qualquer aparelho.
 *
 * Ele termina sozinho: a partir da primeira tarefa, ou depois que um projeto foi arquivado, os
 * números tomam o lugar dele. São os números do que a pessoa lê. Um gestor que não participa de
 * nenhum projeto encontra os passos em uma organização que já trabalha, e o primeiro lhe diz para
 * pedir o projeto que talvez já exista.
 */
import { CircleCheck, Circle } from 'lucide';
import { icon } from '../../shared/components/icon.js';
import { NEW_MARK, membersAddress, projectsAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { canCreateProject, canManageInvitations } from '../../shared/utils/permissions.js';

/** @typedef {import('./dashboard-api.js').Summary} Summary */

/**
 * @typedef {object} FirstStep
 * @property {string} title o que fazer
 * @property {string} description por quê, ou como
 * @property {boolean} done se os números mostram que isso já aconteceu
 * @property {{ label: string, href: string } | null} action onde é feito; null depois de feito, ou
 *   enquanto falta um passo anterior
 */

/** Toda tarefa que o resumo conta, em qualquer situação. */
const countedTasks = ({ todo, inProgress, blocked, done, canceled }) =>
  todo + inProgress + blocked + done + canceled;

/**
 * Os passos a mostrar, ou null quando o que a pessoa deve ver são os números.
 *
 * @param {Summary} summary os números da organização, como a API os respondeu
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization a
 *   organização na tela, com o papel da pessoa nela
 * @returns {FirstStep[] | null} null também para um papel que não cria projetos: nenhum dos passos
 *   caberia a ele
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
      // Quem lê só os próprios projetos pode simplesmente ainda não estar em nenhum.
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
 * Desenha os passos.
 *
 * @param {FirstStep[]} steps
 * @returns {HTMLElement} um cartão nomeado pelo título dele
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
                // A marca é um desenho; a palavra diz o mesmo a quem não o vê.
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
