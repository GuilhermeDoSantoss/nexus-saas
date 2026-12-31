/**
 * Um backend simulado para os membros e os convites de uma organização.
 *
 * Ao contrário das respostas avulsas de backend.js, este guarda estado: um teste remove um membro e
 * a próxima leitura da lista não o tem mais, que é do que a tela depende depois de cada alteração.
 * As rotas, os corpos e os códigos de status são os do contrato (openapi/nexus-api.yaml); nada
 * existe aqui que o backend não responda.
 *
 * Duas coisas que o backend faz com os dados são feitas aqui também, porque a tela as mostra:
 *
 * - um endereço convidado é guardado, e respondido, sem os espaços em volta e em minúsculas
 *   (docs/architecture/INVITATIONS.md);
 * - um membro que perde a autoridade de convidar tem os convites pendentes que emitiu revogados na
 *   mesma alteração: todos, em uma remoção ou em um papel abaixo de administrador; os para o papel
 *   de proprietário, quando um proprietário passa a administrador (o mesmo documento, sobre a perda
 *   de autoridade). Sem isto um teste não distinguiria "as duas listas foram lidas de novo" de "as
 *   duas requisições foram enviadas".
 *
 * Ele não decide nada sobre permissões. Um teste que precisa de uma recusa diz isso com
 * `refuseNext`, com o código que o backend usaria. Um que precisa de uma resposta perdida usa
 * `loseNext`, e diz se a alteração foi gravada antes: do lado do navegador os dois casos são
 * iguais.
 */
import { AURORA, INVITATION_TOKEN, SESSION } from './backend.js';

const DAY = 24 * 60 * 60 * 1000;

/**
 * Um "agora" fixo para as datas dos dados de teste: nenhuma verificação depende do dia da execução.
 */
const NOW = Date.parse('2027-01-20T12:00:00Z');

const at = (days) => new Date(NOW + days * DAY).toISOString();

/** Pessoas fictícias; a primeira é quem está com a sessão aberta nos testes. */
export const BRUNO = { identityId: SESSION.identityId, displayName: SESSION.displayName };
export const ANA = { identityId: '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60', displayName: 'Ana Souza' };
export const CARLA = {
  identityId: '6b2e1d3f-8c4e-4d9b-8f70-2e3d4c5b6a71',
  displayName: 'Carla Mendes',
};
export const DAVI = {
  identityId: '7c3f2e40-9d5f-4eac-9081-3f4e5d6c7b82',
  displayName: 'Davi Rocha',
};
export const ELISA = {
  identityId: '8d403f51-ae60-4fbd-a192-405f6e7d8c93',
  displayName: 'Elisa Prado',
};
/** Alguém que nunca entrou com um nome. */
export const UNNAMED = { identityId: '9e514062-bf71-40ce-b2a3-51607f8e9da4', displayName: null };
/**
 * Alguém que foi removido. A aplicação só responde nomes de quem participa da organização naquele
 * momento, então um membro removido nunca tem um (MEMBER_ADMINISTRATION.md).
 */
export const REMOVED = { identityId: 'af625173-c082-41df-83b4-6271809fae05', displayName: null };

/**
 * Os membros da organização dos testes, como a lista administrativa os responde.
 *
 * @param {string} [actorRole] o papel de quem está com a sessão aberta na organização
 * @returns {object[]}
 */
export function members(actorRole = AURORA.role) {
  const member = (person, role, joined, revoked = null) => ({
    ...person,
    role,
    status: revoked === null ? 'ACTIVE' : 'REVOKED',
    joinedAt: at(joined),
    revokedAt: revoked === null ? null : at(revoked),
  });
  return [
    member(BRUNO, actorRole, -40),
    member(ANA, 'ADMIN', -35),
    member(CARLA, 'MANAGER', -30),
    member(DAVI, 'MEMBER', -20),
    member(ELISA, 'VIEWER', -10),
    member(UNNAMED, 'MEMBER', -5),
    member(REMOVED, 'MEMBER', -38, -3),
  ];
}

/** Os convites da organização dos testes, do mais novo ao mais antigo, um em cada situação. */
export function invitations() {
  const invitation = (suffix, email, role, status, invitedBy, created) => ({
    id: `c0a80101-0000-4000-8000-0000000000${suffix}`,
    email,
    role,
    status,
    invitedBy: invitedBy.identityId,
    createdAt: at(created),
    expiresAt: at(created + 7),
  });
  return [
    invitation('01', 'gabriela.nunes@example.com', 'MEMBER', 'PENDING', BRUNO, -1),
    invitation('02', 'heitor.alves@example.com', 'OWNER', 'PENDING', ANA, -2),
    invitation('03', 'iris.campos@example.com', 'MANAGER', 'ACCEPTED', BRUNO, -6),
    invitation('04', 'joao.pires@example.com', 'VIEWER', 'REVOKED', ANA, -8),
    invitation('05', 'karina.dias@example.com', 'MEMBER', 'EXPIRED', BRUNO, -15),
  ];
}

/**
 * Inicia os membros e os convites simulados de uma organização.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} tenantId a organização das rotas
 * @param {object} [state]
 * @param {object[]} [state.members] os membros, ativos e removidos
 * @param {object[]} [state.invitations] os convites, do mais novo ao mais antigo
 * @returns {Promise<{ members: object[], invitations: object[], requests: Array<{ method: string,
 *   resource: string, body: unknown, csrf: string | null }>, changes: () => Array<{ method: string,
 *   resource: string, body: unknown, csrf: string | null }>, refuseNext: (method: string, resource:
 *   string | RegExp, answer: object) => void, loseNext: (method: string, resource: string | RegExp,
 *   options: { applied: boolean }) => void, hold: (method: string, resource: string | RegExp) => {
 *   release: () => void }, }>} o estado, tudo o que foi pedido, e três jeitos de moldar a próxima
 *   resposta: uma recusa; uma resposta que se perde, com a alteração gravada (`applied`) ou não; e
 *   uma que espera até o teste liberá-la
 */
export async function simulatePeople(page, tenantId, state = {}) {
  const people = {
    members: state.members ?? members(),
    invitations: state.invitations ?? invitations(),
    requests: [],
    changes: () => people.requests.filter(({ method }) => method !== 'GET'),
    refuseNext(method, resource, answer) {
      overrides.push({ method, resource, answer });
    },
    loseNext(method, resource, { applied }) {
      overrides.push({ method, resource, lost: true, applied });
    },
    hold(method, resource) {
      let release;
      const released = new Promise((resolve) => {
        release = resolve;
      });
      overrides.push({ method, resource, wait: released });
      return { release };
    },
  };
  /** @type {Array<{ method: string, resource: string | RegExp, answer?: object, wait?: Promise<void>, lost?: boolean, applied?: boolean }>} */
  const overrides = [];
  const base = `/app/api/v1/organizations/${tenantId}`;

  /** Revoga os convites pendentes que um membro emitiu, como o backend faz na mesma alteração. */
  function revokeInvitationsOf(identityId, onlyRole = null) {
    for (const invitation of people.invitations) {
      if (
        invitation.invitedBy === identityId &&
        invitation.status === 'PENDING' &&
        (onlyRole === null || invitation.role === onlyRole)
      ) {
        invitation.status = 'REVOKED';
      }
    }
  }

  /** Uma página de uma lista, com um cursor opaco que é o índice do primeiro item dela. */
  function pageOf(items, url) {
    const limit = Number(url.searchParams.get('limit') ?? 50);
    const start = Number((url.searchParams.get('cursor') ?? 'c0').slice(1));
    const end = start + limit;
    return {
      json: { items: items.slice(start, end), nextCursor: end < items.length ? `c${end}` : null },
    };
  }

  /** A resposta do contrato para uma requisição, alterando o estado como o backend alteraria. */
  function answer(method, resource, url, body) {
    if (method === 'GET' && resource === '/members') {
      const status = url.searchParams.get('status') ?? 'ACTIVE';
      return pageOf(
        people.members.filter((member) => member.status === status),
        url,
      );
    }
    if (method === 'GET' && resource === '/invitations') {
      return pageOf(people.invitations, url);
    }
    const member = resource.match(/^\/members\/([^/]+)$/);
    if (member) {
      const found = people.members.find(({ identityId }) => identityId === member[1]);
      if (method === 'PATCH') {
        const from = found.role;
        found.role = body.role;
        if (!['OWNER', 'ADMIN'].includes(found.role)) {
          revokeInvitationsOf(found.identityId);
        } else if (from === 'OWNER' && found.role === 'ADMIN') {
          revokeInvitationsOf(found.identityId, 'OWNER');
        }
        return { json: { identityId: found.identityId, role: found.role } };
      }
      if (method === 'DELETE') {
        found.status = 'REVOKED';
        found.revokedAt = at(0);
        // Daqui em diante a aplicação não responde mais o nome desta pessoa.
        found.displayName = null;
        revokeInvitationsOf(found.identityId);
        return { status: 204 };
      }
    }
    if (method === 'POST' && resource === '/invitations') {
      const created = {
        id: 'c0a80101-0000-4000-8000-000000000099',
        email: body.email.trim().toLowerCase(),
        role: body.role,
        status: 'PENDING',
        invitedBy: SESSION.identityId,
        createdAt: at(0),
        expiresAt: at(7),
      };
      people.invitations.unshift(created);
      // Os campos do contrato para uma criação: os da listagem, sem quem o emitiu, mais o token,
      // que nenhuma outra resposta traz.
      const { id, email, role, status, createdAt, expiresAt } = created;
      return {
        status: 201,
        headers: { Location: `${base}/invitations/${id}` },
        json: { id, email, role, status, createdAt, expiresAt, token: INVITATION_TOKEN },
      };
    }
    const invitation = resource.match(/^\/invitations\/([^/]+)$/);
    if (invitation && method === 'DELETE') {
      people.invitations.find(({ id }) => id === invitation[1]).status = 'REVOKED';
      return { status: 204 };
    }
    throw new Error(`The simulated backend has no answer for ${method} ${resource}`);
  }

  await page.route(`**${base}/**`, async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const resource = url.pathname.slice(base.length);
    const method = request.method();
    const body = request.postDataJSON();
    // Registrada antes de qualquer espera: o registro existe assim que a requisição existe.
    people.requests.push({
      method,
      resource: `${resource}${url.search}`,
      body,
      csrf: request.headers()['x-xsrf-token'] ?? null,
    });
    const index = overrides.findIndex(
      (override) =>
        override.method === method &&
        (override.resource instanceof RegExp
          ? override.resource.test(resource)
          : override.resource === resource),
    );
    if (index === -1) {
      return route.fulfill(answer(method, resource, url, body));
    }
    const [override] = overrides.splice(index, 1);
    if (override.lost) {
      if (override.applied) {
        answer(method, resource, url, body);
      }
      return route.abort('connectionreset');
    }
    if (override.wait) {
      await override.wait;
      return route.fulfill(answer(method, resource, url, body));
    }
    return route.fulfill(override.answer);
  });
  return people;
}
