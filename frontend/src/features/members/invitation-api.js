/**
 * O aceite de um convite pela pessoa conectada.
 *
 * Contrato do backend (openapi/nexus-api.yaml): `POST /app/api/v1/invitations/accept` com `{
 * "token": "..." }`. É um `POST` de propósito, e nunca um `GET`: abrir um link, ou um verificador
 * de e-mail que o siga, não pode consumir um convite. A rota não nomeia nenhuma organização; o
 * backend a encontra pelo token, e responde com a organização a que a pessoa agora pertence.
 *
 * O backend só aceita quando tudo isto vale, e responde um código diferente para cada recusa
 * (docs/architecture/INVITATIONS.md): o e-mail da pessoa foi verificado pelo provedor de identidade
 * e é o endereço convidado; o convite está pendente e dentro da validade; a organização está ativa;
 * quem convidou ainda pode conceder aquele papel; e a pessoa ainda não é membro.
 */
import { request } from '../../shared/api/http-client.js';

/**
 * @typedef {object} AcceptedInvitation
 * @property {string} organizationId a organização a que a pessoa agora pertence
 * @property {import('../../shared/utils/roles.js').RoleCode} role o papel que o convite concedeu
 */

/**
 * Aceita um convite.
 *
 * Só a pessoa o repete, e mais nada: a requisição muda o estado, e um aceite enviado duas vezes é
 * recusado na segunda (`409 invitation.not_pending`), porque um convite é usado uma vez.
 *
 * @param {string} token o token do link do convite
 * @returns {Promise<AcceptedInvitation>} a organização em que a pessoa entrou e o papel concedido
 * @throws {import('../../shared/api/problem.js').ApiError} `403 invitation.recipient_unverified`,
 *   `403 tenant.suspended`, `404 invitation.not_found`, ou `409` com o motivo no código
 */
export function acceptInvitation(token) {
  return /** @type {Promise<AcceptedInvitation>} */ (
    request('/invitations/accept', { method: 'POST', body: { token } })
  );
}
