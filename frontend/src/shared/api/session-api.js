/**
 * Sessão do navegador: quem está conectado, como entrar e como sair.
 *
 * Entrar é uma navegação, e não uma chamada: o navegador vai ao backend, que redireciona ao
 * provedor de identidade (OpenID Connect, authorization code com PKCE) e estabelece a sessão quando
 * a pessoa volta. A interface nunca vê uma senha, um código ou um token. Essa navegação é um link
 * simples na página de entrada (index.html), e por isso funciona antes de qualquer script rodar; o
 * único script que precisa do endereço é o que oferece um novo login a uma pessoa cuja sessão
 * terminou no meio do trabalho (session-recovery.js).
 *
 * Contrato do backend: `GET /app/api/v1/session`, `POST /app/logout` e a navegação `GET
 * /oauth2/authorization/keycloak` (openapi/nexus-api.yaml, docs/security/BROWSER_SESSION.md).
 */
import { request, send } from './http-client.js';
import { ApiError } from './problem.js';

/** A página a que uma pessoa conectada chega (o backend redireciona para cá depois de um login). */
export const HOME_PATH = '/home';

/** A página pública de entrada, mostrada a quem não tem sessão. */
export const ENTRY_PATH = '/';

/** A navegação que inicia um login no backend; o mesmo endereço do link da página de entrada. */
export const SIGN_IN_PATH = '/oauth2/authorization/keycloak';

const SIGN_OUT_PATH = '/app/logout';

/**
 * @typedef {object} Session
 * @property {string} identityId a identidade na plataforma da pessoa conectada
 * @property {string | null} displayName o nome da pessoa como a plataforma o registrou neste login,
 *   ou null quando o provedor de identidade não informou nenhum; é um dado, sempre escrito como
 *   texto
 * @property {boolean} firstAccess true quando este login registrou a identidade
 * @property {string} identityProviderLogoutUrl o endereço que também encerra a sessão do provedor
 */

/**
 * @typedef {{ signedIn: true, session: Session } | { signedIn: false, expired: boolean }} SessionState
 */

/**
 * O código que o backend responde quando uma sessão existiu e atingiu o limite de inatividade ou o
 * absoluto.
 */
const SESSION_EXPIRED_CODE = 'auth.session_expired';

/**
 * Lê a sessão atual.
 *
 * "Não conectado" é um estado esperado desta chamada, e não uma falha. Por isso o `401` é devolvido
 * como estado, e quem chama decide o que um visitante sem sessão vê. `expired` distingue uma sessão
 * que terminou (a pessoa estava trabalhando e precisa saber por que tem de entrar de novo) de um
 * visitante que nunca entrou. Qualquer outro erro é lançado.
 *
 * @param {object} [options]
 * @param {AbortSignal} [options.signal] cancela a requisição quando abortado
 * @returns {Promise<SessionState>} a sessão, ou o motivo de não haver uma
 * @throws {ApiError} em qualquer falha que não seja `401`
 */
export async function readSession({ signal } = {}) {
  try {
    const session = /** @type {Session} */ (
      // O `401` é uma das duas respostas que esta chamada existe para dar, e não uma sessão perdida
      // no meio do trabalho.
      await request('/session', { signal, announceSessionLoss: false })
    );
    return { signedIn: true, session };
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return { signedIn: false, expired: error.code === SESSION_EXPIRED_CODE };
    }
    throw error;
  }
}

/**
 * Encerra a sessão local.
 *
 * O backend invalida a sessão e apaga o cookie dela. O provedor de identidade mantém a própria
 * sessão (single sign-on); encerrar essa é uma navegação até o `identityProviderLogoutUrl` de
 * {@link Session}, que quem chama faz depois que esta termina.
 *
 * Uma sessão que já expirou conta como encerrada: o objetivo da chamada foi atingido, então o `401`
 * não é informado como erro.
 *
 * @returns {Promise<void>}
 * @throws {ApiError} quando o backend recusa ou não pode ser alcançado
 */
export async function signOut() {
  try {
    await send(SIGN_OUT_PATH, { method: 'POST', announceSessionLoss: false });
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return;
    }
    throw error;
  }
}

/**
 * O endereço a que o navegador pode ser mandado para encerrar a sessão do provedor de identidade.
 *
 * O valor vem do backend, mas o destino de uma navegação ainda é conferido antes do uso: só um
 * endereço `http(s)` é aceito, para uma resposta adulterada no caminho não poder transformar o
 * botão de sair em uma navegação `javascript:` ou `data:`. Qualquer outra coisa volta à página de
 * entrada.
 *
 * @param {Session | null} session a sessão lida antes de sair
 * @returns {string} um endereço `http(s)` absoluto, ou o caminho da página de entrada
 */
export function providerSignOutTarget(session) {
  try {
    const target = new URL(session?.identityProviderLogoutUrl ?? '');
    return target.protocol === 'https:' || target.protocol === 'http:' ? target.href : ENTRY_PATH;
  } catch {
    return ENTRY_PATH;
  }
}
