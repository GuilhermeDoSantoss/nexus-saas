/**
 * Uma organização, e a mudança do nome dela.
 *
 * Contrato do backend (openapi/nexus-api.yaml), sob `/app/api/v1/organizations/{tenantId}`:
 *
 *   GET    a organização como a pessoa a vê, para todos os papéis, com a `ETag` da versão.
 *   PATCH  `{ name }` com `If-Match`, para um proprietário. `412 organization.version_mismatch`
 *          quando a versão não é mais a nomeada; um nome igual ao atual não muda nada e é um
 *          sucesso.
 *
 * A etiqueta nomeia a versão da organização e o papel a quem ela foi respondida. É devolvida
 * exatamente como foi recebida. Quem pode mudar o nome é julgado antes da versão: uma pessoa que
 * perdeu o papel recebe `403`, e nunca descobre se a versão era a atual.
 *
 * Mais nada de uma organização pode ser mudado: o nome curto e o identificador são definitivos, e a
 * situação cabe aos operadores da plataforma.
 */

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */
/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */

/**
 * Lê a organização de um escopo.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {object} [options]
 * @param {AbortSignal} [options.signal] cancela a requisição quando abortado
 * @returns {Promise<{ value: MyOrganization, etag: string }>} `role` é o que a pessoa tem agora
 * @throws {import('../../shared/api/problem.js').ApiError} `403 tenant.suspended`, `404
 *   tenant.not_found`, ou uma falha do serviço
 */
export async function readOrganization(scope, { signal } = {}) {
  return /** @type {{ value: MyOrganization, etag: string }} */ (
    await scope.requestVersioned('', { signal })
  );
}

/**
 * Muda o nome da organização.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} name o novo nome, de 1 a 150 caracteres
 * @param {string} etag a etiqueta da versão que a pessoa viu
 * @returns {Promise<{ value: MyOrganization, etag: string }>} a organização como foi guardada
 * @throws {import('../../shared/api/problem.js').ApiError} `400 organization.invalid_name`, `403`
 *   para um papel que não o muda, `409 organization.membership_changed_concurrently`, `412
 *   organization.version_mismatch`
 */
export async function renameOrganization(scope, name, etag) {
  return /** @type {{ value: MyOrganization, etag: string }} */ (
    await scope.requestVersioned('', { method: 'PATCH', body: { name }, ifMatch: etag })
  );
}
