/**
 * Como toda página interna começa: quem entrou, quais organizações tem, o cabeçalho, e o que
 * acontece quando não há sessão.
 *
 * Uma página interna é um documento público e vazio (o backend o entrega a qualquer um); o que ela
 * mostra vem da API do navegador, que exige o cookie de sessão. A ordem abaixo é a mesma em toda
 * página, e está aqui para nenhuma esquecer um passo:
 *
 *   1. ler a sessão. Sem sessão: ir para a página de entrada, que diz o motivo quando a sessão
 *      terminou pelos seus prazos. Nada mais é pedido para um visitante;
 *   2. passar a acompanhar a sessão (session-recovery.js), para um `401` posterior virar um único
 *      aviso, que preserva o que a pessoa digitou, e para uma página deixada aberta não ser
 *      aproveitada por quem entrar em seguida no mesmo navegador;
 *   3. ler as organizações da pessoa, de que o cabeçalho precisa em toda página: a organização na
 *      tela tem de ser nomeada, e as outras têm de estar a um passo;
 *   4. desenhar o cabeçalho e, em uma página de organização, a navegação entre as páginas dela
 *      (organization-nav.js), e entregar à página o que foi lido.
 *
 * Uma falha em qualquer passo é mostrada com o estado de erro comum e um jeito de tentar de novo.
 * Quando as organizações não podem ser lidas, o cabeçalho é desenhado mesmo assim, com o menu da
 * conta: a pessoa consegue ao menos sair.
 *
 * Depende de `GET /app/api/v1/session`, `GET /app/api/v1/organizations` e `POST /app/logout`. Não
 * decide nada sobre acesso: toda lista e todo identificador vêm do backend, que julga cada
 * requisição de novo.
 */
import { listMyOrganizations } from '../api/organizations-api.js';
import { ENTRY_PATH, providerSignOutTarget, readSession, signOut } from '../api/session-api.js';
import { ORGANIZATIONS_PATH } from '../utils/app-routes.js';
import { el, render } from '../utils/dom.js';
import { reloadWhenRestoredFromHistory } from '../utils/page-restore.js';
import { renderAppHeader } from './app-header.js';
import { setButtonBusy } from './busy-button.js';
import { errorState } from './error-state.js';
import { renderOrganizationNav } from './organization-nav.js';
import { watchSession } from './session-recovery.js';
import { showToast } from './toast.js';

/**
 * O que uma página recebe quando já pode desenhar.
 *
 * @typedef {object} AppPage
 * @property {import('../api/session-api.js').Session} session a sessão de quem entrou
 * @property {Array<import('../api/organizations-api.js').MyOrganization>} organizations as
 *   organizações de quem entrou, como o backend as listou
 */

/**
 * True desde o acionamento de "Sair" até a saída falhar. O estado ocupado do botão bastaria para um
 * controle; a variável mantém a regra verdadeira se uma página oferecer uma segunda saída.
 */
let signingOut = false;

/**
 * Encerra a sessão: a local pela API, depois a do provedor de identidade por navegação.
 *
 * A requisição é enviada uma vez: um segundo acionamento é ignorado com a primeira em andamento, e
 * o botão continua ocupado até o navegador deixar a página. Se ela falhar, a sessão pode ter sido
 * encerrada ou não, porque a resposta pode ser só o que se perdeu. A pessoa é avisada de que talvez
 * continue conectada, nunca de que saiu, e pode tentar de novo: sair duas vezes não tem efeito a
 * mais.
 *
 * @param {import('../api/session-api.js').Session} session a sessão que está sendo encerrada
 * @param {HTMLButtonElement} button o controle que foi acionado
 * @returns {Promise<void>}
 */
async function endSession(session, button) {
  if (signingOut) {
    return;
  }
  signingOut = true;
  setButtonBusy(button, true);
  try {
    await signOut();
  } catch {
    signingOut = false;
    setButtonBusy(button, false);
    // "Sair" é um item do menu da conta, e o menu fechou quando ele foi acionado: o botão não pode
    // receber o foco de volta escondido. Quem recebe é o controle que abre o menu, e quem usa o
    // teclado fica a uma tecla de tentar de novo.
    const held = document.activeElement;
    if (held === null || held === document.body) {
      /** @type {HTMLElement | null | undefined} */ (
        button.closest('.dropdown')?.querySelector('[data-bs-toggle="dropdown"]')
      )?.focus();
    }
    showToast({
      variant: 'danger',
      title: 'Não foi possível sair',
      message:
        'Sua sessão pode continuar ativa neste navegador. Verifique a conexão e tente sair de novo.',
    });
    return;
  }
  window.location.assign(providerSignOutTarget(session));
}

/**
 * Leva um visitante sem sessão à página de entrada.
 *
 * `replace`: o botão de voltar não pode trazer de volta uma página que sai na mesma hora. Só uma
 * sessão que terminou é anunciada lá; a quem nunca entrou não se diz que uma sessão expirou.
 *
 * @param {boolean} expired se havia uma sessão e ela chegou aos seus prazos
 * @returns {void}
 */
export function leaveForEntryPage(expired) {
  window.location.replace(expired ? `${ENTRY_PATH}?session=expired` : ENTRY_PATH);
}

/**
 * Desenha o cabeçalho de uma página de quem entrou, com a saída ligada.
 *
 * @param {HTMLElement} header o elemento `<header>` da página
 * @param {object} options
 * @param {import('../api/session-api.js').Session} options.session a sessão de quem entrou
 * @param {Array<import('../api/organizations-api.js').MyOrganization> | null} options.organizations
 *   as organizações da pessoa, ou null quando a lista não está disponível
 * @param {string | null} [options.organizationId] a organização que a página mostra, se houver
 * @returns {void}
 */
export function showAppHeader(header, { session, organizations, organizationId = null }) {
  renderAppHeader(header, {
    session,
    organizations,
    currentOrganizationId: organizationId,
    onSignOut: (button) => endSession(session, button),
  });
}

/**
 * O link para as organizações da pessoa: a saída que todo estado que não é o conteúdo de uma página
 * oferece (uma organização não encontrada ou suspensa, um convite recusado). Uma única definição,
 * para o destino e as palavras não se afastarem entre as páginas.
 *
 * @returns {HTMLAnchorElement}
 */
export function organizationsLink() {
  return /** @type {HTMLAnchorElement} */ (
    el('a', {
      className: 'btn btn-secondary',
      text: 'Ver suas organizações',
      attrs: { href: ORGANIZATIONS_PATH },
    })
  );
}

/**
 * Troca o esqueleto de carregamento de uma página pelo conteúdo dela. A classe é a que faz as partes
 * do conteúdo chegarem com movimento, o que o esqueleto não faz (motion.css).
 *
 * @param {HTMLElement} content a região em que a página desenha (`aria-busy` enquanto carrega)
 * @param {...(Node | string)} nodes o que a página mostra
 * @returns {void}
 */
export function showContent(content, ...nodes) {
  render(content, ...nodes);
  content.classList.add('nx-page-content');
  content.removeAttribute('aria-busy');
}

/**
 * Mostra que a página não pôde ser carregada.
 *
 * O erro é tudo o que a página mostra neste estado, então o título dele é o título principal.
 * Tentar de novo recarrega o documento: a página recomeça pela sessão.
 *
 * @param {HTMLElement} content a região em que a página desenha
 * @param {unknown} error o que a requisição lançou
 * @returns {void}
 */
export function showPageError(content, error) {
  showContent(
    content,
    errorState(error, { headingLevel: 1, onRetry: () => window.location.reload() }),
  );
}

/**
 * Inicia uma página interna.
 *
 * @param {object} options
 * @param {HTMLElement} options.header o elemento `<header>` da página
 * @param {HTMLElement} options.content a região em que a página desenha
 * @param {string | null} [options.organizationId] a organização que o endereço nomeia, nas páginas
 *   que mostram uma
 * @param {HTMLElement | null} [options.navigation] o elemento `<nav>` de uma página de organização,
 *   onde é desenhada a navegação entre as páginas dela
 * @param {import('./organization-nav.js').OrganizationSection} [options.section] qual dessas
 *   páginas é esta; obrigatória com `navigation`
 * @returns {Promise<AppPage | null>} o que a página precisa para desenhar, ou null quando não resta
 *   nada a fazer: o navegador está indo para a página de entrada, ou a falha está na tela
 */
export async function openAppPage({
  header,
  content,
  organizationId = null,
  navigation = null,
  section,
}) {
  // Uma página restaurada do histórico do navegador carrega de novo em vez de mostrar o que
  // mostrava.
  reloadWhenRestoredFromHistory();

  let state;
  try {
    state = await readSession();
  } catch (error) {
    showPageError(content, error);
    return null;
  }
  if (!state.signedIn) {
    leaveForEntryPage(state.expired);
    return null;
  }
  const { session } = state;
  watchSession({ identityId: session.identityId });

  let organizations;
  try {
    organizations = await listMyOrganizations();
  } catch (error) {
    showAppHeader(header, { session, organizations: null });
    showPageError(content, error);
    return null;
  }
  showAppHeader(header, { session, organizations, organizationId });
  if (navigation && section) {
    renderOrganizationNav(navigation, {
      organization: organizations.find((listed) => listed.id === organizationId),
      current: section,
    });
  }
  return { session, organizations };
}
