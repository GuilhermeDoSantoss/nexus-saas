/**
 * Um backend simulado para os projetos de uma organização: os projetos, os participantes, as
 * tarefas e o histórico deles, as pessoas que podem ser adicionadas a um, os membros e o consumo do
 * plano.
 *
 * Ele guarda estado, como people.js: um teste arquiva um projeto e a próxima leitura do consumo tem
 * uma vaga a mais, que é do que as telas dependem depois de cada alteração. As rotas, os corpos e
 * os códigos de status são os do contrato (openapi/nexus-api.yaml); nada existe aqui que o backend
 * não responda.
 *
 * O que o backend faz com os dados, e as telas mostram, é feito aqui também:
 *
 * - um projeto tem versão, respondida como a sua etiqueta de entidade. Uma alteração nomeia a
 *   versão sobre a qual foi feita (`If-Match`) e é recusada com `412 project.version_mismatch`
 *   quando essa não é mais a atual, e com `428` quando não nomeia nenhuma. Uma edição que não muda
 *   nada não move a versão;
 * - um projeto arquivado recusa uma edição com `409 project.archived`, julgado ANTES da versão
 *   (DefaultUpdateProjectUseCase); um arquivamento julga a versão primeiro e depois não faz nada em
 *   um projeto já arquivado (DefaultArchiveProjectUseCase);
 * - uma criação é recusada com `409 entitlements.quota_exceeded` quando o plano não tem vaga, e o
 *   consumo é sempre contado a partir dos projetos, nunca guardado à parte;
 * - nomes e descrições são guardados como o backend os normaliza (BoundedText): um nome com as
 *   sequências de espaços reduzidas e as pontas aparadas, uma descrição em branco como nenhuma;
 * - uma tarefa também tem versão. Uma mudança é julgada na ordem do backend
 *   (DefaultUpdateTaskUseCase): o projeto está arquivado, a situação não pode ser alcançada a
 *   partir da atual, o responsável não pode ter a tarefa, e só então a versão;
 * - quem tem uma tarefa participa do projeto e não é leitor. Reabrir uma tarefa concluída julga de
 *   novo quem a tem; remover um participante deixa as tarefas abertas dele sem ninguém;
 * - o que muda um projeto entra no histórico dele, na ordem em que aconteceu, e só o que mudou de
 *   fato: repetir a adição de quem já participa não registra nada. Quem cria participa sem um
 *   registro de entrada. Os nomes são os que a organização tem na hora da leitura: quem saiu dela
 *   volta sem nome.
 *
 * Ele não decide nada sobre permissões nem sobre quais projetos um papel lê: um teste dá os
 * projetos que aquela pessoa receberia, e pede uma recusa com `refuseNext`, com o código que o
 * backend usaria. Uma resposta perdida é pedida com `loseNext`, dizendo se a alteração foi gravada
 * antes: do lado do navegador os dois casos são iguais.
 */
import { SESSION, problem } from './backend.js';
import { ANA, BRUNO, CARLA, DAVI, REMOVED, UNNAMED, members } from './people.js';

const DAY = 24 * 60 * 60 * 1000;

/**
 * Um "agora" fixo para as datas dos dados de teste: nenhuma verificação depende do dia da execução.
 */
const NOW = Date.parse('2027-01-20T12:00:00Z');

const at = (days) => new Date(NOW + days * DAY).toISOString();

/** Os identificadores dos projetos dos dados de teste, pelo uso de cada um. */
export const PORTAL_ID = 'd1000000-0000-4000-8000-000000000001';
export const CAMPAIGN_ID = 'd1000000-0000-4000-8000-000000000002';
export const ARCHIVE_ID = 'd1000000-0000-4000-8000-000000000003';
/** O identificador que o backend simulado dá ao próximo projeto que cria. */
export const CREATED_ID = 'd1000000-0000-4000-8000-000000000099';
/** Um identificador com a forma de um, que não nomeia projeto nenhum. */
export const UNKNOWN_PROJECT_ID = 'd1000000-0000-4000-8000-0000000000ff';

/**
 * Os projetos da organização dos testes, do mais novo ao mais antigo: dois ativos e um arquivado,
 * com e sem descrição.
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
 * Quem participa de cada projeto dos dados de teste. Quem está com a sessão aberta participa do
 * primeiro.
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
 * As pessoas que podem ser adicionadas a um projeto: os membros ativos da organização, sem os
 * papéis, como `GET /collaborators` os responde.
 *
 * @returns {Array<{ identityId: string, displayName: string | null }>}
 */
export function collaborators() {
  return [BRUNO, ANA, CARLA, DAVI, UNNAMED].map(({ identityId, displayName }) => ({
    identityId,
    displayName,
  }));
}

/** Os identificadores das tarefas dos dados de teste, pelo uso de cada uma. */
export const KICKOFF_ID = 'e2000000-0000-4000-8000-000000000001';
export const LOGIN_ID = 'e2000000-0000-4000-8000-000000000002';
export const REPORT_ID = 'e2000000-0000-4000-8000-000000000003';
export const CONTRACT_ID = 'e2000000-0000-4000-8000-000000000004';
export const SURVEY_ID = 'e2000000-0000-4000-8000-000000000005';
export const PROTOTYPE_ID = 'e2000000-0000-4000-8000-000000000006';
export const OLD_SITE_ID = 'e2000000-0000-4000-8000-000000000007';
/** O identificador que o backend simulado dá à próxima tarefa que cria. */
export const CREATED_TASK_ID = 'e2000000-0000-4000-8000-000000000099';

/**
 * As tarefas de cada projeto dos dados de teste, da mais nova à mais antiga: ao menos uma em cada
 * situação, com e sem pessoa, prazo e descrição. Os prazos estão longe de qualquer dia em que um
 * teste rode; quais estão atrasadas não depende disso.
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

/**
 * O que aconteceu com cada projeto dos dados de teste, do mais antigo ao mais recente. Coerente com
 * os participantes e as datas acima: quem está no projeto entrou por um registro, menos quem o
 * criou, e quem saiu da organização saiu também do projeto.
 *
 * @returns {Record<string, object[]>}
 */
export function history() {
  const event = (suffix, action, actor, days, member = null) => ({
    id: `f3000000-0000-4000-8000-0000000000${suffix}`,
    occurredAt: at(days),
    action,
    actorId: actor.identityId,
    memberId: member?.identityId ?? null,
  });
  return {
    [PORTAL_ID]: [
      event('01', 'project.created', BRUNO, -12),
      event('02', 'project.member_assigned', BRUNO, -10, CARLA),
      event('03', 'project.member_assigned', BRUNO, -9, REMOVED),
      event('04', 'project.updated', CARLA, -8),
      event('05', 'project.member_assigned', CARLA, -4, DAVI),
      event('06', 'project.member_unassigned', ANA, -3, REMOVED),
      event('07', 'project.updated', ANA, -2),
    ],
    [CAMPAIGN_ID]: [event('11', 'project.created', ANA, -20)],
    [ARCHIVE_ID]: [
      event('21', 'project.created', BRUNO, -90),
      event('22', 'project.member_assigned', BRUNO, -60, UNNAMED),
      event('23', 'project.archived', ANA, -30),
    ],
  };
}

/** As situações para onde uma tarefa pode ir a partir de cada uma (docs/architecture/TASKS.md). */
const TASK_TRANSITIONS = {
  TODO: ['IN_PROGRESS', 'CANCELED'],
  IN_PROGRESS: ['TODO', 'BLOCKED', 'DONE', 'CANCELED'],
  BLOCKED: ['IN_PROGRESS', 'DONE', 'CANCELED'],
  DONE: ['IN_PROGRESS'],
  CANCELED: [],
};

/** Uma linha de texto como o backend a guarda, e um texto maior, em branco como nenhum. */
const lineOf = (text) => text.replace(/\s+/g, ' ').trim();
const textOf = (text) => (typeof text === 'string' && text.trim() !== '' ? text.trim() : null);

/**
 * A etiqueta de entidade de uma versão, na forma em que o backend a escreve: opaca e entre aspas.
 */
const tagOf = (version) => `"${version}.e2e"`;

/** Os campos de um projeto que o contrato responde; a versão viaja como a etiqueta de entidade. */
function bodyOf({ id, name, description, status, createdAt, updatedAt }) {
  return { id, name, description, status, createdAt, updatedAt };
}

/** Os campos de uma tarefa que o contrato responde. */
function taskBodyOf(projectId, task) {
  const body = { ...task, projectId };
  delete body.version;
  return body;
}

/**
 * Inicia os projetos simulados de uma organização.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} tenantId a organização das rotas
 * @param {object} [state]
 * @param {object[]} [state.projects] os projetos que esta pessoa recebe, do mais novo ao mais
 *   antigo
 * @param {Record<string, object[]>} [state.participants] os participantes de cada projeto
 * @param {object[]} [state.collaborators] as pessoas que podem ser adicionadas a um projeto
 * @param {Record<string, object[]>} [state.tasks] as tarefas de cada projeto, da mais nova à mais
 *   antiga
 * @param {Record<string, object[]>} [state.history] o que aconteceu com cada projeto, do mais
 *   antigo ao mais recente
 * @param {object[]} [state.members] os membros da organização, com os papéis
 * @param {'FREE' | 'PRO'} [state.plan] o plano em vigor
 * @param {number} [state.limit] quantos projetos ativos o plano permite
 * @param {number} [state.otherActiveProjects] projetos ativos da organização que esta pessoa não
 *   recebe: contam no consumo e nunca aparecem na lista
 * @returns {Promise<{ projects: object[], participants: Record<string, object[]>, collaborators:
 *   object[], tasks: Record<string, object[]>, history: Record<string, object[]>, members:
 *   object[], requests: Array<{ method: string, resource: string, body: unknown, csrf: string |
 *   null, ifMatch: string | null }>, changes: () => Array<{ method: string, resource: string, body:
 *   unknown, csrf: string | null, ifMatch: string | null }>, refuseNext: (method: string, resource:
 *   string | RegExp, answer: object) => void, loseNext: (method: string, resource: string | RegExp,
 *   options: { applied: boolean }) => void, hold: (method: string, resource: string | RegExp,
 *   answer?: object) => { release: () => void }, changedElsewhere: (projectId: string, changes:
 *   object) => void, taskChangedElsewhere: (projectId: string, taskId: string, changes: object) =>
 *   void, task: (projectId: string, taskId: string) => object, tagOf: (projectId: string) =>
 *   string, taskTagOf: (projectId: string, taskId: string) => string, }>} o estado, tudo o que foi
 *   pedido, três jeitos de moldar a próxima resposta (uma recusa; uma resposta que se perde, com a
 *   alteração gravada, `applied`, ou não; uma que espera até o teste liberá-la) e
 *   `changedElsewhere` e `taskChangedElsewhere`, que mudam um projeto ou uma tarefa como outra
 *   pessoa mudaria: a versão se move e nada avisa a página
 */
export async function simulateWorkspace(page, tenantId, state = {}) {
  const workspace = {
    projects: state.projects ?? projects(),
    participants: state.participants ?? participants(),
    collaborators: state.collaborators ?? collaborators(),
    tasks: state.tasks ?? tasks(),
    history: state.history ?? history(),
    members: state.members ?? members(),
    requests: [],
    changes: () => workspace.requests.filter(({ method }) => method !== 'GET'),
    refuseNext(method, resource, answer) {
      overrides.push({ method, resource, answer });
    },
    loseNext(method, resource, { applied }) {
      overrides.push({ method, resource, lost: true, applied });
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
      const archived = changes.status === 'ARCHIVED';
      record(projectId, archived ? 'project.archived' : 'project.updated', ANA.identityId);
    },
    taskChangedElsewhere(projectId, taskId, changes) {
      const found = workspace.task(projectId, taskId);
      Object.assign(found, changes, { version: found.version + 1, updatedAt: at(0) });
    },
    task: (projectId, taskId) => (workspace.tasks[projectId] ?? []).find(({ id }) => id === taskId),
    tagOf: (projectId) => tagOf(workspace.projects.find(({ id }) => id === projectId).version),
    taskTagOf: (projectId, taskId) => tagOf(workspace.task(projectId, taskId).version),
  };
  /** @type {Array<{ method: string, resource: string | RegExp, answer?: object, wait?: Promise<void>, lost?: boolean, applied?: boolean }>} */
  const overrides = [];
  const base = `/app/api/v1/organizations/${tenantId}`;
  const plan = state.plan ?? 'FREE';
  const limit = state.limit ?? 5;
  const otherActiveProjects = state.otherActiveProjects ?? 0;

  const activeProjects = () =>
    workspace.projects.filter(({ status }) => status === 'ACTIVE').length + otherActiveProjects;

  /** Acrescenta ao histórico de um projeto o que alguém acabou de fazer nele. */
  function record(projectId, action, actorId, memberId = null) {
    const events = (workspace.history[projectId] ??= []);
    const id = `f4000000-0000-4000-8000-${String(events.length).padStart(12, '0')}`;
    events.push({ id, occurredAt: at(0), action, actorId, memberId });
  }

  /** Um registro do histórico como o contrato o responde, com os nomes de agora. */
  function historyEventBody({ id, occurredAt, action, actorId, memberId }) {
    const person = (identityId) => ({
      identityId,
      currentDisplayName:
        workspace.members.find(
          (member) => member.identityId === identityId && member.status === 'ACTIVE',
        )?.displayName ?? null,
    });
    return {
      id,
      occurredAt,
      action,
      actor: { kind: 'IDENTITY', ...person(actorId) },
      member: memberId === null ? null : person(memberId),
    };
  }

  /** Uma página de uma lista, com um cursor opaco que é o índice do primeiro item dela. */
  function pageOf(items, url) {
    const pageLimit = Number(url.searchParams.get('limit') ?? 50);
    const start = Number((url.searchParams.get('cursor') ?? 'c0').slice(1));
    const end = start + pageLimit;
    return {
      json: { items: items.slice(start, end), nextCursor: end < items.length ? `c${end}` : null },
    };
  }

  /** Um projeto com a sua etiqueta de entidade, como uma leitura ou uma alteração o responde. */
  const projectAnswer = (project, status = 200, headers = {}) => ({
    status,
    headers: { ETag: tagOf(project.version), ...headers },
    json: bodyOf(project),
  });

  /** A recusa de uma precondição, ou null quando a etiqueta nomeia a versão atual. */
  function preconditionRefusal({ version }, ifMatch, mismatch = 'project.version_mismatch') {
    if (ifMatch === null) {
      return problem(428, 'request.precondition_required');
    }
    return ifMatch === tagOf(version) ? null : problem(412, mismatch);
  }

  /** Uma tarefa com a sua etiqueta de entidade, como uma leitura ou uma alteração a responde. */
  const taskAnswer = (projectId, task, status = 200, headers = {}) => ({
    status,
    headers: { ETag: tagOf(task.version), ...headers },
    json: taskBodyOf(projectId, task),
  });

  /** A recusa de uma pessoa que não pode ter uma tarefa do projeto, ou null. */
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

  /** A resposta de uma rota das tarefas de um projeto. */
  function taskRouteAnswer(method, project, taskId, url, body, ifMatch) {
    const list = (workspace.tasks[project.id] ??= []);
    if (!taskId) {
      if (method === 'GET') {
        const status = url.searchParams.get('status');
        const assigneeId = url.searchParams.get('assigneeId');
        // O identificador de uma pessoa é um UUID versão 4, também para o backend real
        // (IdentityId).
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

  /** A resposta do contrato para uma requisição, alterando o estado como o backend alteraria. */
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
      // Quem cria um projeto participa dele (PRJ-01).
      workspace.participants[created.id] = [{ identityId: SESSION.identityId, assignedAt: at(0) }];
      record(created.id, 'project.created', SESSION.identityId);
      return projectAnswer(created, 201, { Location: `${base}/projects/${created.id}` });
    }
    const taskRoute = resource.match(/^\/projects\/([^/]+)\/tasks(?:\/([^/]+))?$/);
    if (taskRoute && ['GET', 'POST', 'PATCH'].includes(method)) {
      const project = workspace.projects.find(({ id }) => id === taskRoute[1]);
      return project
        ? taskRouteAnswer(method, project, taskRoute[2], url, body, ifMatch)
        : problem(404, 'project.not_found');
    }
    const historyRoute = resource.match(/^\/projects\/([^/]+)\/history$/);
    if (historyRoute && method === 'GET') {
      const [, projectId] = historyRoute;
      return workspace.projects.some(({ id }) => id === projectId)
        ? pageOf((workspace.history[projectId] ?? []).map(historyEventBody), url)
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
            record(projectId, 'project.updated', SESSION.identityId);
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
            record(projectId, 'project.archived', SESSION.identityId);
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
          record(projectId, 'project.member_assigned', SESSION.identityId, identityId);
        }
        return { status: 204 };
      }
      if (method === 'DELETE' && identityId) {
        if (list.some((participant) => participant.identityId === identityId)) {
          record(projectId, 'project.member_unassigned', SESSION.identityId, identityId);
        }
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
    // Registrada antes de qualquer espera: o registro existe assim que a requisição existe.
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
    if (override.lost) {
      if (override.applied) {
        answer(method, resource, url, body, ifMatch);
      }
      return route.abort('connectionreset');
    }
    if (override.wait) {
      await override.wait;
      return route.fulfill(override.answer ?? answer(method, resource, url, body, ifMatch));
    }
    return route.fulfill(override.answer);
  });
  return workspace;
}
