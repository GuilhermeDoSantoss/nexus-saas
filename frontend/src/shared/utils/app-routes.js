/**
 * Endereços das páginas internas, e a organização que um endereço nomeia.
 *
 * A interface é um conjunto de documentos de verdade (ADR-010), então "qual organização está na
 * tela" não pode viver em uma variável que sobreviva à navegação, nem no armazenamento do
 * navegador: ele é dividido por todas as abas, e uma pessoa que trabalha em duas organizações em
 * duas abas teria uma escrevendo por cima da outra. A organização, por isso, faz parte do endereço
 * da página, `?organization=<id>`. Cada aba tem a sua, um recarregamento a mantém, um link pode ser
 * compartilhado, e nada do que uma aba faz muda o que outra mostra.
 *
 * O endereço é uma entrada como qualquer outra. É lido aqui, tem a forma conferida e é entregue a
 * `createOrganizationScope`, que monta com ele os caminhos das requisições; o backend decide, a
 * cada uma, se a pessoa autenticada pode ver aquela organização.
 *
 * Os endereços abaixo são os que o backend serve (o catálogo StaticPage). A página de entrada e a
 * página em que um login chega estão em session-api.js, junto da navegação que inicia um login.
 */
import { isOrganizationId, isResourceId } from './identifiers.js';

/** As organizações da pessoa autenticada: onde uma é escolhida. */
export const ORGANIZATIONS_PATH = '/organizations';

/** Formulário que cria uma organização. */
export const NEW_ORGANIZATION_PATH = '/new-organization';

/** Uma organização; qual delas é dito por {@link ORGANIZATION_PARAMETER}. */
export const OVERVIEW_PATH = '/overview';

/** Os projetos de uma organização, nomeada por {@link ORGANIZATION_PARAMETER}. */
export const PROJECTS_PATH = '/projects';

/** Um projeto, nomeado por {@link PROJECT_PARAMETER} ao lado da organização dele. */
export const PROJECT_PATH = '/project';

/** Membros e convites de uma organização, nomeada por {@link ORGANIZATION_PARAMETER}. */
export const MEMBERS_PATH = '/members';

/**
 * O plano em vigor de uma organização e o consumo dele, nomeada por {@link ORGANIZATION_PARAMETER}.
 */
export const PLAN_PATH = '/plan';

/** A contratação do PRO de uma organização, nomeada por {@link ORGANIZATION_PARAMETER}. */
export const CHECKOUT_PATH = '/checkout';

/** A trilha de auditoria de uma organização, nomeada por {@link ORGANIZATION_PARAMETER}. */
export const AUDIT_PATH = '/audit';

/** Os dados de uma organização e o que os muda, nomeada por {@link ORGANIZATION_PARAMETER}. */
export const SETTINGS_PATH = '/settings';

/** Aceite de um convite; o token viaja no fragmento (invitation-token.js). */
export const INVITATION_PATH = '/invitation';

/** Parâmetro da consulta que nomeia a organização de uma página. */
export const ORGANIZATION_PARAMETER = 'organization';

/** Parâmetro da consulta que nomeia o projeto de uma página, dentro da organização dela. */
export const PROJECT_PARAMETER = 'project';

/**
 * Marca que pede a uma página para começar oferecendo o que ela cria: um projeto novo na página de
 * projetos, um convite na de membros. Um atalho em outra página a leva.
 *
 * Qualquer um pode digitá-la em um endereço ou enviá-la em um link, então tudo o que ela faz é
 * abrir um diálogo que a pessoa poderia abrir com um botão; nada é criado até que ela o preencha e
 * confirme.
 */
export const NEW_MARK = 'new';

/**
 * O endereço de uma das páginas de uma organização.
 *
 * Montado com `URLSearchParams`, nunca por concatenação, e só de um identificador bem formado: o
 * valor vem de uma resposta da API e acaba em um `href`.
 *
 * @param {string} path um dos caminhos de página acima
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @param {Record<string, string>} [extra] outros parâmetros do endereço
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
function organizationPageAddress(path, tenantId, extra = {}) {
  if (!isOrganizationId(tenantId)) {
    throw new TypeError('The address of an organization needs the identifier the backend listed');
  }
  const query = new URLSearchParams({ [ORGANIZATION_PARAMETER]: tenantId, ...extra });
  return `${path}?${query}`;
}

/**
 * O endereço da página de uma organização.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @param {Record<string, string>} [extra] outros parâmetros do endereço, como a marca que diz à
 *   página que se chegou a ela logo depois de uma criação
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
export function overviewAddress(tenantId, extra = {}) {
  return organizationPageAddress(OVERVIEW_PATH, tenantId, extra);
}

/**
 * O endereço dos membros e convites de uma organização.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @param {Record<string, string>} [extra] outros parâmetros do endereço, como {@link NEW_MARK}
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
export function membersAddress(tenantId, extra = {}) {
  return organizationPageAddress(MEMBERS_PATH, tenantId, extra);
}

/**
 * O endereço dos projetos de uma organização.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @param {Record<string, string>} [extra] outros parâmetros do endereço, como {@link NEW_MARK}
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
export function projectsAddress(tenantId, extra = {}) {
  return organizationPageAddress(PROJECTS_PATH, tenantId, extra);
}

/**
 * O endereço do plano de uma organização e do consumo dele.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
export function planAddress(tenantId) {
  return organizationPageAddress(PLAN_PATH, tenantId);
}

/**
 * O endereço da contratação do PRO de uma organização.
 *
 * Não leva qual cobrança acompanhar: a página encontra a que está em aberto, e um endereço copiado
 * não diz nada sobre um pagamento.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
export function checkoutAddress(tenantId) {
  return organizationPageAddress(CHECKOUT_PATH, tenantId);
}

/**
 * O endereço da trilha de auditoria de uma organização.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @param {Record<string, string>} [extra] os filtros com que a página abre (audit-filters.js)
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
export function auditAddress(tenantId, extra = {}) {
  return organizationPageAddress(AUDIT_PATH, tenantId, extra);
}

/**
 * O endereço das configurações de uma organização.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando `tenantId` não é um UUID versão 4 na forma canônica
 */
export function settingsAddress(tenantId) {
  return organizationPageAddress(SETTINGS_PATH, tenantId);
}

/**
 * O endereço da página de um projeto.
 *
 * @param {string} tenantId identificador da organização, como o backend a listou
 * @param {string} projectId identificador do projeto, como a API o respondeu
 * @returns {string} um caminho da mesma origem, com a sua consulta
 * @throws {TypeError} quando um dos identificadores não tem a forma de um
 */
export function projectAddress(tenantId, projectId) {
  if (!isResourceId(projectId)) {
    throw new TypeError('The address of a project needs the identifier the API answered');
  }
  return organizationPageAddress(PROJECT_PATH, tenantId, { [PROJECT_PARAMETER]: projectId });
}

/**
 * Lê uma marca que outra página deixou no endereço e a tira dali, para o que ela pede acontecer uma
 * vez: um recarregamento, o botão de voltar e um endereço copiado não o repetem.
 *
 * @param {string} mark o nome do parâmetro; só conta com o valor `1`
 * @returns {boolean} se o endereço trazia a marca
 */
export function takeAddressMark(mark) {
  const address = new URL(window.location.href);
  if (address.searchParams.get(mark) !== '1') {
    return false;
  }
  address.searchParams.delete(mark);
  window.history.replaceState(null, '', `${address.pathname}${address.search}${address.hash}`);
  return true;
}

/**
 * O projeto que o endereço atual nomeia.
 *
 * Lido como a organização: um parâmetro ausente, um repetido e um valor que não é identificador são
 * todos "nenhum projeto", e nada de um valor mal formado entra em uma requisição.
 *
 * @param {string} [search] a consulta do endereço; por padrão, a do atual
 * @returns {string | null} o identificador em minúsculas, ou null quando o endereço não nomeia
 *   nenhum
 */
export function projectInAddress(search = window.location.search) {
  const values = new URLSearchParams(search).getAll(PROJECT_PARAMETER);
  if (values.length !== 1 || !isResourceId(values[0])) {
    return null;
  }
  return values[0].toLowerCase();
}

/**
 * A organização que o endereço atual nomeia.
 *
 * Um parâmetro ausente, um repetido e um valor que não é identificador são todos "nenhuma
 * organização": a página então diz que não encontrou nenhuma, exatamente como faz com um
 * identificador que o backend recusa. Nada de um valor mal formado é usado para montar uma
 * requisição.
 *
 * @param {string} [search] a consulta do endereço; por padrão, a do atual
 * @returns {string | null} o identificador em minúsculas, ou null quando o endereço não nomeia
 *   nenhuma
 */
export function organizationInAddress(search = window.location.search) {
  const values = new URLSearchParams(search).getAll(ORGANIZATION_PARAMETER);
  if (values.length !== 1 || !isOrganizationId(values[0])) {
    return null;
  }
  return values[0].toLowerCase();
}
