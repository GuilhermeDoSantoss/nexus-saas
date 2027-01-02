/**
 * Por onde uma pessoa conectada começa, dadas as organizações a que pertence.
 *
 * Separado da página que faz a navegação para a regra poder ser testada sem um navegador, e para
 * ela ter um lugar só: é a decisão de produto da jornada do primeiro acesso
 * (docs/product/USER_JOURNEYS.md, J1).
 *
 *   nenhuma organização      o formulário que cria uma: ainda não há outra coisa a mostrar;
 *   exatamente uma, ativa    essa organização, sem parar em uma lista de uma linha só;
 *   qualquer outro caso      a lista, onde a pessoa escolhe. Uma organização só, mas suspensa,
 *                            também vai para a lista, que diz que ela está suspensa e o que isso
 *                            significa, em vez de abrir uma página que só recusa.
 */
import {
  NEW_ORGANIZATION_PATH,
  ORGANIZATIONS_PATH,
  overviewAddress,
} from '../../shared/utils/app-routes.js';

/**
 * Escolhe a primeira página de uma pessoa conectada.
 *
 * @param {Array<import('../../shared/api/organizations-api.js').MyOrganization>} organizations as
 *   organizações da pessoa, como o backend as listou
 * @returns {string} um endereço da mesma origem, para onde navegar
 */
export function startDestination(organizations) {
  if (organizations.length === 0) {
    return NEW_ORGANIZATION_PATH;
  }
  const [only] = organizations;
  if (organizations.length === 1 && only.status === 'ACTIVE') {
    return overviewAddress(only.id);
  }
  return ORGANIZATIONS_PATH;
}
