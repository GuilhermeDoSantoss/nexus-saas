/**
 * The first access to an organization: when the steps replace the numbers, which ones each role is
 * shown, and that a step is marked by what the backend counted.
 */
import { describe, expect, it } from 'vitest';
import { firstSteps, firstStepsCard } from '../../src/features/dashboard/first-steps.js';

const ID = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const as = (role) => ({ id: ID, name: 'Estúdio Aurora', slug: 'aurora', status: 'ACTIVE', role });

const NO_TASKS = { todo: 0, inProgress: 0, blocked: 0, done: 0, canceled: 0, overdue: 0 };

const summary = ({ projects, tasks, ...rest } = {}) => ({
  scope: 'ORGANIZATION',
  activeMembers: 1,
  ...rest,
  projects: { active: 0, archived: 0, ...projects },
  tasks: { ...NO_TASKS, ...tasks },
});

const titles = (steps) => steps.map((step) => step.title);
const marks = (steps) => steps.map((step) => step.done);
const links = (steps) => steps.map((step) => step.action?.href ?? null);

describe('firstSteps', () => {
  it.each(['OWNER', 'ADMIN'])('leads %s from the project to the people and the tasks', (role) => {
    const steps = firstSteps(summary(), as(role));

    expect(titles(steps)).toEqual([
      'Crie um projeto',
      'Convide quem vai trabalhar com você',
      'Escreva as primeiras tarefas',
    ]);
    expect(marks(steps)).toEqual([false, false, false]);
    // A task lives in a project: without one there is nowhere to send the person yet.
    expect(links(steps)).toEqual([
      `/projects?organization=${ID}&new=1`,
      `/members?organization=${ID}&new=1`,
      null,
    ]);
  });

  it('does not offer invitations to a gestor, who cannot create them', () => {
    expect(titles(firstSteps(summary(), as('MANAGER')))).toEqual([
      'Crie um projeto',
      'Escreva as primeiras tarefas',
    ]);
  });

  it('tells a gestor without projects that somebody may add them to one', () => {
    const [project] = firstSteps(summary({ scope: 'ASSIGNED' }), as('MANAGER'));

    expect(project.description).toContain('peça a quem conduz um projeto');
    expect(firstSteps(summary(), as('OWNER'))[0].description).not.toContain('peça');
  });

  it.each(['MEMBER', 'VIEWER', 'SOMETHING_NEW'])('has no steps for %s', (role) => {
    expect(firstSteps(summary({ scope: 'ASSIGNED' }), as(role))).toBeNull();
  });

  it('marks a step from the numbers and leads to the next one', () => {
    const steps = firstSteps(summary({ projects: { active: 1 }, activeMembers: 2 }), as('OWNER'));

    expect(marks(steps)).toEqual([true, true, false]);
    expect(links(steps)).toEqual([null, null, `/projects?organization=${ID}`]);
  });

  it('does not count the person alone in the organization as company', () => {
    const steps = firstSteps(summary({ projects: { active: 1 }, activeMembers: 1 }), as('ADMIN'));

    expect(marks(steps)).toEqual([true, false, false]);
  });

  it.each(['todo', 'inProgress', 'blocked', 'done', 'canceled'])(
    'gives its place to the numbers from the first task on (%s)',
    (status) => {
      const started = summary({ projects: { active: 1 }, tasks: { [status]: 1 } });

      expect(firstSteps(started, as('OWNER'))).toBeNull();
    },
  );

  it('does not come back when every project was archived', () => {
    expect(firstSteps(summary({ projects: { archived: 1 } }), as('OWNER'))).toBeNull();
  });
});

describe('firstStepsCard', () => {
  it('is a section named by its title that says how many steps are done', () => {
    const card = firstStepsCard(
      firstSteps(summary({ projects: { active: 1 }, activeMembers: 2 }), as('OWNER')),
    );

    expect(card.getAttribute('aria-labelledby')).toBe(card.querySelector('h2').id);
    expect(card.querySelector('.nx-badge').textContent).toBe('2 de 3 feitos');
  });

  it('says in words, and not only by the mark, which steps are done', () => {
    const card = firstStepsCard(firstSteps(summary({ projects: { active: 1 } }), as('OWNER')));

    expect([...card.querySelectorAll('h3')].map((title) => title.textContent)).toEqual([
      'Crie um projeto (feito)',
      'Convide quem vai trabalhar com você',
      'Escreva as primeiras tarefas',
    ]);
  });
});
