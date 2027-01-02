/**
 * Requisições de uma organização, e só dessa organização.
 *
 * Todo recurso de negócio fica sob `/organizations/{tenantId}`. Uma tela nunca escreve esse
 * prefixo: ela recebe um escopo, criado a partir de um identificador que o backend listou para a
 * pessoa conectada, e pede ao escopo `/projects`, `/members` e assim por diante. Duas coisas
 * decorrem disso.
 *
 * - A organização de uma requisição fica fixada quando o escopo é criado. Nada que uma tela faça
 *   depois (um seletor que mudou, um valor digitado em um formulário) pode apontar um escopo
 *   existente para outro lugar.
 * - Sair de uma organização fecha o escopo dela: toda requisição ainda em andamento é cancelada e
 *   nenhuma resposta é entregue depois, nem mesmo uma que já tinha chegado. Por isso os dados da
 *   organização de que a pessoa saiu nunca são desenhados na que ela está vendo agora.
 *
 * Nada disso é controle de acesso. O backend resolve a organização da rota contra a membership
 * ativa da pessoa a cada requisição (docs/architecture/TENANT_ACCESS_RESOLUTION.md); o escopo só
 * impede a interface de misturar o que recebeu corretamente.
 */
import { API_BASE_PATH, request, requestVersioned } from './http-client.js';
import { anySignal, cancellation } from '../utils/cancellation.js';
import { isOrganizationId } from '../utils/identifiers.js';

/**
 * Diz se um recurso, depois de resolvido pelo navegador, ainda é um caminho da organização.
 *
 * Julgado pelo endereço resolvido, e não pela escrita, como o cliente HTTP faz com a origem:
 * `/../<outra organização>/projects` começa com uma barra e seria enviado ao caminho da outra
 * organização, e o mesmo vale para as variantes com codificação percentual e com barra invertida.
 * Um identificador da API nunca contém um segmento assim; recusá-los impede que um defeito em outro
 * lugar vire uma requisição à organização errada.
 *
 * @param {string} base o caminho da organização sob a base da API
 * @param {unknown} resource o que a tela pediu
 * @returns {boolean} true para a própria organização (vazio) ou um caminho sob ela
 */
function staysInside(base, resource) {
  if (typeof resource !== 'string' || !(resource === '' || resource.startsWith('/'))) {
    return false;
  }
  const root = `${API_BASE_PATH}${base}`;
  try {
    const { pathname } = new URL(`${root}${resource}`, window.location.origin);
    return pathname === root || pathname.startsWith(`${root}/`);
  } catch {
    return false;
  }
}

/**
 * @typedef {object} OrganizationScope
 * @property {string} tenantId a organização a que toda requisição deste escopo se dirige
 * @property {AbortSignal} signal abortado quando o escopo é fechado; para trabalhos que não são
 *   requisições e precisam parar com ele
 * @property {(resource: string, options?: import('./http-client.js').RequestOptions) =>
 *   Promise<unknown>} request como o `request` do cliente HTTP, sob o caminho da organização;
 *   `resource` é vazio para a própria organização, ou um caminho que começa com `/` para o que
 *   pertence a ela
 * @property {(resource: string, options?: import('./http-client.js').RequestOptions) => Promise<{
 *   value: unknown, etag: string }>} requestVersioned como o `requestVersioned` do cliente HTTP,
 *   sob o caminho da organização
 * @property {() => void} close cancela o que está em andamento e recusa tudo depois disso
 */

/**
 * Abre o escopo de uma organização.
 *
 * @param {string} tenantId o identificador da organização, como o backend o listou
 * @returns {OrganizationScope}
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 canônico
 */
export function createOrganizationScope(tenantId) {
  // O que não for um identificador é recusado aqui, antes de virar parte de um caminho.
  if (!isOrganizationId(tenantId)) {
    throw new TypeError('An organization scope needs the identifier the backend listed');
  }
  const closing = new AbortController();
  const base = `/organizations/${tenantId}`;

  /**
   * Roda uma chamada do cliente HTTP dentro do escopo.
   *
   * A conferência depois da resposta é o que faz a garantia valer para uma que chegou logo antes de
   * o escopo ser fechado: cancelar a requisição não pode devolver um corpo já lido.
   */
  async function within(call, resource, options = {}) {
    closing.signal.throwIfAborted();
    if (!staysInside(base, resource)) {
      throw new TypeError('A resource of an organization is a path under that organization');
    }
    const linked = anySignal([options.signal, closing.signal]);
    try {
      const result = await call(`${base}${resource}`, { ...options, signal: linked.signal });
      closing.signal.throwIfAborted();
      return result;
    } finally {
      linked.release();
    }
  }

  return {
    tenantId,
    signal: closing.signal,
    request: (resource, options) => within(request, resource, options),
    requestVersioned: (resource, options) => within(requestVersioned, resource, options),
    close() {
      closing.abort(cancellation('The organization of this request is no longer on screen'));
    },
  };
}
