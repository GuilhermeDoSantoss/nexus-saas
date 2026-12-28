/**
 * A simulated backend for the projects of one organization: the projects, their participants and
 * tasks, the people who can be added to one, the members and the usage of the plan.
 *
 * It keeps state, like people.js: a test archives a project and the next read of the usage has
 * one slot more, which is what the screens rely on after every change. The routes, the bodies and
 * the status codes are the ones of the contract (openapi/nexus-api.yaml); nothing here exists
 * that the backend does not answer.
 *
 * What the backend does to the data, and the screens show, is done here as well:
 *
 * - a project carries a version, answered as its entity tag. A change names the version it was
 *   made on (`If-Match`) and is refused with `412 project.version_mismatch` when that is no longer
 *   the current one, and with `428` when it names none. An edit that changes nothing does not
 *   move the version;
 * - an archived project refuses an edit with `409 project.archived`, judged BEFORE the version
 *   (DefaultUpdateProjectUseCase); an archiving judges the version first and then does nothing to
 *   a project that is already archived (DefaultArchiveProjectUseCase);
 * - a creation is refused with `409 entitlements.quota_exceeded` when the plan has no slot left,
 *   and the usage is always counted from the projects, never kept apart from them;
 * - names and descriptions are stored as the backend normalizes them (BoundedText): a name with
 *   its runs of white space collapsed and trimmed, a blank description as none;
 * - a task carries a version too. A change is judged in the order of the backend
 *   (DefaultUpdateTaskUseCase): the project is archived, the state cannot be reached from the
 *   current one, the assignee cannot have the task, and only then the version;
 * - whoever has a task participates in the project and is not a leitor. Reopening a finished task
 *   judges the person who has it again; removing a participant leaves their open tasks without
 *   anybody.
 *
 * It decides nothing about permissions or about which projects a role reads: a test gives the
 * projects that person would be answered, and asks for a refusal with `refuseNext`, with the code
 * the backend would use.
 */
import { SESSION, problem } from './backend.js';
import { ANA, BRUNO, CARLA, DAVI, UNNAMED, members } from './people.js';

const DAY = 24 * 60 * 60 * 1000;

/** A fixed "now" for the dates of the fixtures, so no assertion depends on the day of the run. */
const NOW = Date.parse('2027-01-20T12:00:00Z');

const at = (days) => new Date(NOW + days * DAY).toISOString();

/** The identifiers of the projects of the fixtures, by what each is used for. */
export const PORTAL_ID = 'd1000000-0000-4000-8000-000000000001';
export const CAMPAIGN_ID = 'd1000000-0000-4000-8000-000000000002';
export const ARCHIVE_ID = 'd1000000-0000-4000-8000-000000000003';
/** The identifier the simulated backend gives the next project it creates. */
export const CREATED_ID = 'd1000000-0000-4000-8000-000000000099';
/** An identifier with the form of one that names no project. */
export const UNKNOWN_PROJECT_ID = 'd1000000-0000-4000-8000-0000000000ff';

/**
 * The projects of the organization of the tests, newest first: two active ones and an archived
 * one, with and without a description.
 *
 * @returns {object[]}
 */
export function projects() {
  const project = (id, name, description, status, created, updated, version) => ({
    id,
    name,
    description,
    status,
    createdAt: at(created),
    updatedAt: at(updated),
    version,
  });
  return [
    project(
      PORTAL_ID,
      'Portal do cliente',
      'Área em que cada cliente acompanha as entregas.\nPrimeira versão até o fim do trimestre.',
      'ACTIVE',
      -12,
      -2,
      3,
    ),
    project(CAMPAIGN_ID, 'Campanha de lançamento', null, 'ACTIVE', -20, -20, 1),
    project(
      ARCHIVE_ID,
      'Migração do site antigo',
      'Encerrado depois da entrada do site novo.',
      'ARCHIVED',
      -90,
      -30,
      4,
    ),
  ];
}

/**
 * Who participates in each project of the fixtures. The signed-in person takes part in the
 * first one.
 *
 * @returns {Record<string, Array<{ identityId: string, assignedAt: string }>>}
 */
export function participants() {
  const participant = (person, days) => ({ identityId: person.identityId, assignedAt: at(days) });
  return {
    [PORTAL_ID]: [participant(BRUNO, -12), participant(CARLA, -10), participant(DAVI, -4)],
    [CAMPAIGN_ID]: [participant(ANA, -20)],
    [ARCHIVE_ID]: [participant(BRUNO, -90), participant(UNNAMED, -60)],
  };
}

/**
 * The people who can be added to a project: the active members of the organization, without
 * their roles, as `GET /collaborators` answers them.
 *
 * @returns {Array<{ identityId: string, displayName: string | null }>}
 */
export function collaborators() {
  return [BRUNO, ANA, CARLA, DAVI, UNNAMED].map(({ identityId, displayName }) => ({
    identityId,
    displayName,
  }));
}

/** The identifiers of the tasks of the fixtures, by what each is used for. */
export const KICKOFF_ID = 'e2000000-0000-4000-8000-000000000001';
export const LOGIN_ID = 'e2000000-0000-4000-8000-000000000002';
export const REPORT_ID = 'e2000000-0000-4000-8000-000000000003';
export const CONTRACT_ID = 'e2000000-0000-4000-8000-000000000004';
export const SURVEY_ID = 'e2000000-0000-4000-8000-000000000005';
export const PROTOTYPE_ID = 'e2000000-0000-4000-8000-000000000006';
export const OLD_SITE_ID = 'e2000000-0000-4000-8000-000000000007';
/** The identifier the simulated backend gives the next task it creates. */
export const CREATED_TASK_ID = 'e2000000-0000-4000-8000-000000000099';

/**
 * The tasks of each project of the fixtures, newest first: at least one in every state, with and
 * without a person, a due date and a description. The due dates are far from any day a test runs
 * on, so which ones are late does not depend on it.
 *
 * @returns {Record<string, object[]>}
 */
export function tasks() {
  const task = (id, title, status, assignee, dueDate, created, description = null) => ({
    id,
    title,
    description,
    status,
    assigneeId: assignee?.identityId ?? null,
    dueDate,
    createdBy: ANA.identityId,
    createdAt: at(created),
    updatedAt: at(created + 1),
    version: 2,
  });
  return {
    [PORTAL_ID]: [
      task(
        KICKOFF_ID,
        'Preparar a reunião de abertura',
        'TODO',
        BRUNO,
        '2020-03-10',
        -2,
        'Reunir os objetivos do cliente.\nLevar o cronograma.',
      ),
      task(LOGIN_ID, 'Revisar a tela de acesso', 'TODO', null, null, -3),
      task(REPORT_ID, 'Montar o relatório de entregas', 'IN_PROGRESS', CARLA, '2099-08-20', -5),
      task(CONTRACT_ID, 'Validar o contrato com o jurídico', 'BLOCKED', DAVI, '2020-05-04', -6),
      task(SURVEY_ID, 'Ouvir os clientes atuais', 'DONE', BRUNO, '2020-02-01', -9),
      task(PROTOTYPE_ID, 'Testar o protótipo antigo', 'CANCELED', null, null, -11),
    ],
    [CAMPAIGN_ID]: [],
    [ARCHIVE_ID]: [task(OLD_SITE_ID, 'Desligar o servidor antigo', 'TODO', BRUNO, null, -80)],
  };
}

/** The states a task can go to from each one (docs/architecture/TASKS.md). */
const TASK_TRANSITIONS = {
  TODO: ['IN_PROGRESS', 'CANCELED'],
  IN_PROGRESS: ['TODO', 'BLOCKED', 'DONE', 'CANCELED'],
  BLOCKED: ['IN_PROGRESS', 'DONE', 'CANCELED'],
  DONE: ['IN_PROGRESS'],
  CANCELED: [],
};

/** A single line of text as the backend stores it, and a longer one, blank as none. */
const lineOf = (text) => text.replace(/\s+/g, ' ').trim();
const textOf = (text) => (typeof text === 'string' && text.trim() !== '' ? text.trim() : null);

/** The entity tag of a version, in the form the backend writes one: opaque and quoted. */
const tagOf = (version) => `"${version}.e2e"`;

/** The fields of a project that the contract answers; the version travels as the entity tag. */
function bodyOf({ id, name, description, status, createdAt, updatedAt }) {
  return { id, name, description, status, createdAt, updatedAt };
}

/** The fields of a task that the contract answers. */
function taskBodyOf(projectId, task) {
  const body = { ...task, projectId };
  delete body.version;
  return body;
}

/**
 * Starts the simulated projects of an organization.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} tenantId the organization of the routes
 * @param {object} [state]
 * @param {object[]} [state.projects] the projects this person is answered, newest first
 * @param {Record<string, object[]>} [state.participants] the participants of each project
 * @param {object[]} [state.collaborators] the people who can be added to a project
 * @param {Record<string, object[]>} [state.tasks] the tasks of each project, newest first
 * @param {object[]} [state.members] the members of the organization, with their roles
 * @param {'FREE' | 'PRO'} [state.plan] the plan in force
 * @param {number} [state.limit] how many active projects the plan allows
 * @param {number} [state.otherActiveProjects] active projects of the organization that this
 *   person is not answered: they count in the usage and never appear in the list
 * @returns {Promise<{
 *   projects: object[],
 *   participants: Record<string, object[]>,
 *   collaborators: object[],
 *   tasks: Record<string, object[]>,
 *   members: object[],
 *   requests: Array<{ method: string, resource: string, body: unknown, csrf: string | null, ifMatch: string | null }>,
 *   changes: () => Array<{ method: string, resource: string, body: unknown, csrf: string | null, ifMatch: string | null }>,
 *   refuseNext: (method: string, resource: string | RegExp, answer: object) => void,
 *   hold: (method: string, resource: string | RegExp, answer?: object) => { release: () => void },
 *   changedElsewhere: (projectId: string, changes: object) => void,
 *   taskChangedElsewhere: (projectId: string, taskId: string, changes: object) => void,
 *   task: (projectId: string, taskId: string) => object,
 *   tagOf: (projectId: string) => string,
 *   taskTagOf: (projectId: string, taskId: string) => string,
 * }>} the state, everything that was asked, two ways to shape the next answer (a refusal, or an
 *   answer that waits until the test releases it) and `changedElsewhere` and
 *   `taskChangedElsewhere`, which change a project or a task as another person would: its version
 *   moves and nothing tells the page
 */
export async function simulateWorkspace(page, tenantId, state = {}) {
  const workspace = {
    projects: state.projects ?? projects(),
    participants: state.participants ?? participants(),
    collaborators: state.collaborators ?? collaborators(),
    tasks: state.tasks ?? tasks(),
    members: state.members ?? members(),
    requests: [],
    changes: () => workspace.requests.filter(({ method }) => method !== 'GET'),
    refuseNext(method, resource, answer) {
      overrides.push({ method, resource, answer });
    },
    hold(method, resource, answer) {
      let release;
      const released = new Promise((resolve) => {
        release = resolve;
      });
      overrides.push({ method, resource, wait: released, answer });
      return { release };
    },
    changedElsewhere(projectId, changes) {
      const found = workspace.projects.find(({ id }) => id === projectId);
      Object.assign(found, changes, { version: found.version + 1, updatedAt: at(0) });
    },
    taskChangedElsewhere(projectId, taskId, changes) {
      const found = workspace.task(projectId, taskId);
      Object.assign(found, changes, { version: found.version + 1, updatedAt: at(0) });
    },
    task: (projectId, taskId) => (workspace.tasks[projectId] ?? []).find(({ id }) => id === taskId),
    tagOf: (projectId) => tagOf(workspace.projects.find(({ id }) => id === projectId).version),
    taskTagOf: (projectId, taskId) => tagOf(workspace.task(projectId, taskId).version),
  };
  /** @type {Array<{ method: string, resource: string | RegExp, answer?: object, wait?: Promise<void> }>} */
  const overrides = [];
  const base = `/app/api/v1/organizations/${tenantId}`;
  const plan = state.plan ?? 'FREE';
  const limit = state.limit ?? 5;
  const otherActiveProjects = state.otherActiveProjects ?? 0;

  const activeProjects = () =>
    workspace.projects.filter(({ status }) => status === 'ACTIVE').length + otherActiveProjects;

  /** One page of a list, with an opaque cursor that is the index of its first item. */
  function pageOf(items, url) {
    const pageLimit = Number(url.searchParams.get('limit') ?? 50);
    const start = Number((url.searchParams.get('cursor') ?? 'c0').slice(1));
    const end = start + pageLimit;
    return {
      json: { items: items.slice(start, end), nextCursor: end < items.length ? `c${end}` : null },
    };
  }

  /** A project with its entity tag, as a read or a change answers it. */
  const projectAnswer = (project, status = 200, headers = {}) => ({
    status,
    headers: { ETag: tagOf(project.version), ...headers },
    json: bodyOf(project),
  });

  /** The refusal of a precondition, or null when the tag names the current version. */
  function preconditionRefusal({ version }, ifMatch, mismatch = 'project.version_mismatch') {
    if (ifMatch === null) {
      return problem(428, 'request.precondition_required');
    }
    return ifMatch === tagOf(version) ? null : problem(412, mismatch);
  }

  /** A task with its entity tag, as a read or a change answers it. */
  const taskAnswer = (projectId, task, status = 200, headers = {}) => ({
    status,
    headers: { ETag: tagOf(task.version), ...headers },
    json: taskBodyOf(projectId, task),
  });

  /** The refusal of a person who cannot have a task of the project, or null. */
  function assigneeRefusal(projectId, assigneeId) {
    if (assigneeId === null) {
      return null;
    }
    const participates = (workspace.participants[projectId] ?? []).some(
      ({ identityId }) => identityId === assigneeId,
    );
    if (!participates) {
      return problem(422, 'task.assignee_not_participant');
    }
    const member = workspace.members.find(
      ({ identityId, status }) => identityId === assigneeId && status === 'ACTIVE',
    );
    return member?.role === 'VIEWER' ? problem(422, 'task.assignee_not_eligible') : null;
  }

  /** The answer for a route of the tasks of a project. */
  function taskRouteAnswer(method, project, taskId, url, body, ifMatch) {
    const list = (workspace.tasks[project.id] ??= []);
    if (!taskId) {
      if (method === 'GET') {
        const status = url.searchParams.get('status');
        const assigneeId = url.searchParams.get('assigneeId');
        // The identifier of a person is a version 4 UUID, for the real backend too (IdentityId).
        if (assigneeId !== null && !/^.{14}4.{4}[89ab].{16}$/.test(assigneeId)) {
          return problem(400, 'task.invalid_filter');
        }
        const matching = list.filter(
          (task) =>
            (status === null || task.status === status) &&
            (assigneeId === null || task.assigneeId === assigneeId),
        );
        return pageOf(
          matching.map((task) => taskBodyOf(project.id, task)),
          url,
        );
      }
      if (project.status === 'ARCHIVED') {
        return problem(409, 'project.archived');
      }
      const refusal = assigneeRefusal(project.id, body.assigneeId ?? null);
      if (refusal) {
        return refusal;
      }
      const created = {
        id: CREATED_TASK_ID,
        title: lineOf(body.title),
        description: textOf(body.description),
        status: 'TODO',
        assigneeId: body.assigneeId ?? null,
        dueDate: body.dueDate ?? null,
        createdBy: SESSION.identityId,
        createdAt: at(0),
        updatedAt: at(0),
        version: 0,
      };
      list.unshift(created);
      return taskAnswer(project.id, created, 201, {
        Location: `${base}/projects/${project.id}/tasks/${created.id}`,
      });
    }
    const task = list.find(({ id }) => id === taskId);
    if (!task) {
      return problem(404, 'task.not_found');
    }
    if (method === 'GET') {
      return taskAnswer(project.id, task);
    }
    if (project.status === 'ARCHIVED') {
      return problem(409, 'project.archived');
    }
    const next = { ...task };
    for (const [field, value] of Object.entries(body)) {
      next[field] = { title: lineOf, description: textOf }[field]?.(value) ?? value;
    }
    if (next.status !== task.status && !TASK_TRANSITIONS[task.status].includes(next.status)) {
      return problem(409, 'task.invalid_transition');
    }
    const reopened = task.status === 'DONE' && next.status === 'IN_PROGRESS';
    if (next.assigneeId !== task.assigneeId || reopened) {
      const refusal = assigneeRefusal(project.id, next.assigneeId);
      if (refusal) {
        return refusal;
      }
    }
    const refusal = preconditionRefusal(task, ifMatch, 'task.version_mismatch');
    if (refusal) {
      return refusal;
    }
    if (Object.keys(body).some((field) => next[field] !== task[field])) {
      Object.assign(task, next, { version: task.version + 1, updatedAt: at(0) });
    }
    return taskAnswer(project.id, task);
  }

  /** The answer of the contract for a request, changing the state as the backend would. */
  function answer(method, resource, url, body, ifMatch) {
    if (method === 'GET' && resource === '/usage') {
      const active = activeProjects();
      return {
        json: {
          plan,
          activeProjectLimit: limit,
          activeProjects: active,
          slotsLeft: Math.max(limit - active, 0),
          overLimit: active > limit,
          asOf: at(0),
        },
      };
    }
    if (method === 'GET' && resource === '/collaborators') {
      return pageOf(workspace.collaborators, url);
    }
    if (method === 'GET' && resource === '/members') {
      const status = url.searchParams.get('status') ?? 'ACTIVE';
      return pageOf(
        workspace.members.filter((member) => member.status === status),
        url,
      );
    }
    if (method === 'GET' && resource === '/projects') {
      return pageOf(workspace.projects.map(bodyOf), url);
    }
    if (method === 'POST' && resource === '/projects') {
      if (activeProjects() >= limit) {
        return problem(409, 'entitlements.quota_exceeded');
      }
      const description = typeof body.description === 'string' ? body.description.trim() : '';
      const created = {
        id: CREATED_ID,
        name: body.name.replace(/\s+/g, ' ').trim(),
        description: description === '' ? null : description,
        status: 'ACTIVE',
        createdAt: at(0),
        updatedAt: at(0),
        version: 1,
      };
      workspace.projects.unshift(created);
      // Whoever creates a project participates in it (PRJ-01).
      workspace.participants[created.id] = [{ identityId: SESSION.identityId, assignedAt: at(0) }];
      return projectAnswer(created, 201, { Location: `${base}/projects/${created.id}` });
    }
    const taskRoute = resource.match(/^\/projects\/([^/]+)\/tasks(?:\/([^/]+))?$/);
    if (taskRoute && ['GET', 'POST', 'PATCH'].includes(method)) {
      const project = workspace.projects.find(({ id }) => id === taskRoute[1]);
      return project
        ? taskRouteAnswer(method, project, taskRoute[2], url, body, ifMatch)
        : problem(404, 'project.not_found');
    }
    const projectRoute = resource.match(/^\/projects\/([^/]+)(\/members(?:\/([^/]+))?)?$/);
    if (projectRoute) {
      const [, projectId, membersRoute, identityId] = projectRoute;
      const project = workspace.projects.find(({ id }) => id === projectId);
      if (!project) {
        return problem(404, 'project.not_found');
      }
      if (!membersRoute) {
        if (method === 'GET') {
          return projectAnswer(project);
        }
        if (method === 'PATCH') {
          if (project.status === 'ARCHIVED') {
            return problem(409, 'project.archived');
          }
          const refusal = preconditionRefusal(project, ifMatch);
          if (refusal) {
            return refusal;
          }
          const name = 'name' in body ? body.name.replace(/\s+/g, ' ').trim() : project.name;
          const description = 'description' in body ? body.description : project.description;
          if (name !== project.name || description !== project.description) {
            Object.assign(project, {
              name,
              description,
              version: project.version + 1,
              updatedAt: at(0),
            });
          }
          return projectAnswer(project);
        }
        if (method === 'DELETE') {
          const refusal = preconditionRefusal(project, ifMatch);
          if (refusal) {
            return refusal;
          }
          if (project.status === 'ACTIVE') {
            Object.assign(project, {
              status: 'ARCHIVED',
              version: project.version + 1,
              updatedAt: at(0),
            });
          }
          return { status: 204 };
        }
      }
      const list = (workspace.participants[projectId] ??= []);
      if (method === 'GET' && !identityId) {
        return pageOf(list, url);
      }
      if (identityId && project.status === 'ARCHIVED') {
        return problem(409, 'project.archived');
      }
      if (method === 'PUT' && identityId) {
        if (!list.some((participant) => participant.identityId === identityId)) {
          list.push({ identityId, assignedAt: at(0) });
        }
        return { status: 204 };
      }
      if (method === 'DELETE' && identityId) {
        workspace.participants[projectId] = list.filter(
          (participant) => participant.identityId !== identityId,
        );
        for (const task of workspace.tasks[projectId] ?? []) {
          if (task.assigneeId === identityId && !['DONE', 'CANCELED'].includes(task.status)) {
            Object.assign(task, { assigneeId: null, version: task.version + 1 });
          }
        }
        return { status: 204 };
      }
    }
    throw new Error(`The simulated backend has no answer for ${method} ${resource}`);
  }

  await page.route(`**${base}/**`, async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const resource = url.pathname.slice(base.length);
    const method = request.method();
    const body = request.postDataJSON();
    const headers = request.headers();
    const ifMatch = headers['if-match'] ?? null;
    // Recorded before anything is waited for, so the record is there as soon as the request is.
    workspace.requests.push({
      method,
      resource: `${resource}${url.search}`,
      body,
      csrf: headers['x-xsrf-token'] ?? null,
      ifMatch,
    });
    const index = overrides.findIndex(
      (override) =>
        override.method === method &&
        (override.resource instanceof RegExp
          ? override.resource.test(resource)
          : override.resource === resource),
    );
    if (index === -1) {
      return route.fulfill(answer(method, resource, url, body, ifMatch));
    }
    const [override] = overrides.splice(index, 1);
    if (override.wait) {
      await override.wait;
      return route.fulfill(override.answer ?? answer(method, resource, url, body, ifMatch));
    }
    return route.fulfill(override.answer);
  });
  return workspace;
}
