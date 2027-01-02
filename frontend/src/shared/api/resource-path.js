/**
 * O caminho de um recurso de uma organização, a partir de um identificador recebido em uma
 * resposta.
 *
 * Uma lista responde identificadores, e a requisição seguinte põe um deles no caminho
 * (`/projects/<id>`, `/members/<id>`). O valor tem a forma conferida primeiro, aqui, uma vez para
 * todas as telas: o que não for um identificador nunca vira um segmento de um caminho, e assim uma
 * resposta errada, ou um endereço que alguém editou, não pode apontar uma requisição para outro
 * lugar. O escopo da organização (organization-scope.js) recusa um caminho que sai da organização;
 * isto recusa o segmento malformado antes de chegar tão longe.
 */
import { isResourceId } from '../utils/identifiers.js';

/**
 * O caminho de um recurso sob a coleção dele.
 *
 * @param {string} collection o caminho da coleção, por exemplo `/members`
 * @param {unknown} id o identificador do recurso
 * @returns {string} o caminho do recurso sob a organização
 * @throws {TypeError} quando `id` não tem a forma de um identificador
 */
export function resourcePath(collection, id) {
  if (!isResourceId(id)) {
    throw new TypeError('A resource path needs the identifier the backend listed');
  }
  return `${collection}/${id}`;
}
