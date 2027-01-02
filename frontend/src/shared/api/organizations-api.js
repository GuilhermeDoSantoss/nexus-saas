/**
 * As organizações da pessoa conectada: a quais ela pertence, e a criação de uma.
 *
 * Contrato do backend (openapi/nexus-api.yaml):
 *
 *   GET  /app/api/v1/organizations  as organizações em que a pessoa tem uma membership ativa, cada
 *                                   uma com o papel dela e a situação. Uma organização suspensa é
 *                                   listada, com `SUSPENDED`; uma cuja membership foi revogada,
 *                                   não. Não pertencer a nenhuma é uma lista vazia, e não um erro.
 *   POST /app/api/v1/organizations  cria uma organização e faz da pessoa a proprietária dela, em
 *                                   uma transação. Exige `Idempotency-Key`.
 *
 * É desta lista que vem todo identificador de organização que a interface usa. O backend resolve de
 * novo a organização de cada requisição contra a membership, então uma lista que ficou
 * desatualizada, ou um identificador digitado no endereço, muda qual requisição é recusada e nada
 * mais.
 */
import { isOrganizationId } from '../utils/identifiers.js';
import { request } from './http-client.js';
import { ApiError, UNEXPECTED_RESPONSE_CODE } from './problem.js';

/**
 * @typedef {object} MyOrganization
 * @property {string} id o identificador da organização (o tenant das rotas dela)
 * @property {string} name o nome dado por quem a criou; um dado, sempre escrito como texto
 * @property {string} slug o nome curto, único na plataforma
 * @property {'ACTIVE' | 'SUSPENDED'} status se ela aceita operações
 * @property {import('../utils/roles.js').RoleCode} role o papel da pessoa nela
 */

/**
 * @typedef {object} CreatedOrganization
 * @property {string} id o identificador da nova organização
 * @property {string} name o nome dela, como foi guardado
 * @property {string} slug o nome curto dela, como foi guardado
 */

/**
 * Diz se um item da lista tem aquilo de que toda tela depende: um identificador que possa virar um
 * endereço e o caminho de uma requisição, e os dois textos que são mostrados.
 *
 * @param {unknown} item um item de `items`, como foi recebido
 * @returns {boolean} true quando o item pode ser mostrado e endereçado
 */
function isListedOrganization(item) {
  const { id, name, slug } = /** @type {Record<string, unknown>} */ (item ?? {});
  return isOrganizationId(id) && typeof name === 'string' && typeof slug === 'string';
}

/**
 * Lista as organizações da pessoa conectada.
 *
 * Uma resposta que não é a do contrato é tratada como falha, nunca como "nenhuma organização" e
 * nunca como uma lista menor: a diferença decide se a pessoa é enviada a criar uma, e um defeito no
 * caminho não pode parecer um primeiro acesso nem esconder em silêncio onde ela trabalha.
 *
 * @param {object} [options]
 * @param {AbortSignal} [options.signal] cancela a requisição quando abortado
 * @returns {Promise<MyOrganization[]>} as organizações, na ordem em que o backend as lista
 * @throws {ApiError} quando a requisição falha ou a resposta não é a do contrato
 */
export async function listMyOrganizations({ signal } = {}) {
  const page = /** @type {{ items?: unknown } | null} */ (
    await request('/organizations', { signal })
  );
  if (!Array.isArray(page?.items) || !page.items.every(isListedOrganization)) {
    throw new ApiError({ status: 200, code: UNEXPECTED_RESPONSE_CODE });
  }
  return /** @type {MyOrganization[]} */ (page.items);
}

/**
 * Cria uma organização cuja proprietária é a pessoa conectada.
 *
 * A chave é a intenção da pessoa (idempotency.js): a mesma chave enviada de novo com o mesmo
 * conteúdo recebe a organização já criada, e por isso repetir depois de uma resposta perdida não
 * cria duas. Quem chama mantém a chave enquanto o conteúdo for o mesmo.
 *
 * @param {object} organization
 * @param {string} organization.name o nome da organização, de 1 a 150 caracteres
 * @param {string} organization.slug o nome curto, de 3 a 63 letras minúsculas, dígitos e hifens
 * @param {object} options
 * @param {string} options.idempotencyKey a chave desta intenção, de `createIdempotentIntent`
 * @returns {Promise<CreatedOrganization>} a organização como foi criada
 * @throws {ApiError} `400` para um nome ou nome curto recusado, `409 organization.slug_unavailable`
 *   para um nome curto em uso, `429` quando a pessoa criou demais em pouco tempo
 */
export function createOrganization({ name, slug }, { idempotencyKey }) {
  return /** @type {Promise<CreatedOrganization>} */ (
    request('/organizations', { method: 'POST', body: { name, slug }, idempotencyKey })
  );
}
