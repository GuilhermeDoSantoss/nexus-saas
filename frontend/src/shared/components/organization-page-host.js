/**
 * O que as partes de uma página de organização pedem à página que as contém.
 *
 * Uma página de organização é feita de partes que mudam umas às outras: remover um membro revoga
 * convites, arquivar um projeto muda o consumo do plano. Por isso uma parte nunca se atualiza
 * sozinha, e nunca decide sozinha o que uma falha significa: a recusa de uma requisição pode ser
 * notícia sobre a página inteira. A organização pode ter sido suspensa, ou a pessoa pode ter
 * deixado de pertencer a ela, com a página aberta. Seja quem for que descubra isso, uma alteração
 * ou uma leitura de qualquer parte, a página tem uma única reação, e ela está aqui, uma vez para
 * todas as páginas:
 *
 * - o conteúdo é substituído pelo estado que diz o que aconteceu, e nada que esteja a caminho é
 *   desenhado por cima dele;
 * - nenhuma seção da organização continua oferecida, e o título do documento deixa de nomeá-la;
 * - nada mais é pedido à organização: uma atualização pedida por uma alteração que ainda estava em
 *   andamento não faz nada;
 * - o foco do teclado, quando estava dentro do que foi substituído, vai para a região principal em
 *   vez de cair no documento.
 *
 * Uma página pode ter também uma saída só dela, para o que mostra dentro da organização: a página
 * de um projeto que não existe mais. A organização continua lá, e a navegação dela também.
 */
import { OUTCOME_UNKNOWN_TITLE, describeError } from '../api/error-messages.js';
import { ApiError, isAnnouncedSessionLoss } from '../api/problem.js';
import { isCancellation } from '../utils/cancellation.js';
import { showContent } from './app-page.js';
import { renderOrganizationNav } from './organization-nav.js';
import {
  SUSPENDED_CODE,
  isOrganizationNotFound,
  organizationNotFound,
  organizationSuspended,
} from './organization-states.js';
import { showToast } from './toast.js';

/**
 * Uma alteração sem veredito pedida por um botão da página. A situação atual é a própria página,
 * que é lida de novo em seguida: o texto manda conferir nela, sem dizer o que ela vai mostrar.
 */
const PAGE_BEING_READ = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: a alteração pode ter sido feita ou não. A página está sendo lida de novo: confira nela a situação atual antes de tentar novamente.',
};

/**
 * @typedef {object} OrganizationPageHost
 * @property {() => void} refresh lê de novo o que a página mostra, depois de uma alteração; não faz
 *   nada depois que a página mostrou que não tem mais o que mostrar
 * @property {(error: unknown, messages?: Record<string, { title: string, message: string }>) =>
 *   void} reportFailure informa a pessoa sobre uma alteração que falhou e põe a página em dia
 * @property {(error: unknown) => boolean} leavesPage se uma recusa, de uma alteração ou de uma
 *   leitura, encerrou o que a página pode mostrar; quando encerrou, a página já desenhou esse
 *   estado
 * @property {() => boolean} hasLeft se a página já mostrou que não tem mais o que mostrar
 */

/**
 * Uma saída que pertence a uma página: a recusa que encerra o que ela mostra com a organização
 * ainda no lugar.
 *
 * @typedef {object} PageExit
 * @property {(error: ApiError) => boolean} matches se a recusa é esta saída
 * @property {() => Node[]} state o que a página mostra dali em diante, com o seu título como título
 *   principal
 */

/**
 * Cria o que as partes de uma página pedem a ela.
 *
 * @param {object} options
 * @param {HTMLElement} options.content a região em que a página desenha
 * @param {HTMLElement} options.navigation onde as seções da organização são listadas
 * @param {import('./organization-nav.js').OrganizationSection} options.section a seção a que esta
 *   página pertence
 * @param {import('../api/organizations-api.js').MyOrganization} options.organization a organização
 *   na tela, como o backend a listou para esta pessoa
 * @param {string} options.pageTitle o título do documento quando ele não nomeia organização
 * @param {() => void} options.refresh lê de novo toda parte que está na tela
 * @param {() => void} options.cancel abandona o que cada parte tem em andamento
 * @param {PageExit} [options.exit] a saída desta página, quando ela tem uma
 * @returns {OrganizationPageHost}
 */
export function createOrganizationPageHost({
  content,
  navigation,
  section,
  organization,
  pageTitle,
  refresh,
  cancel,
  exit,
}) {
  /** True depois que a página mostrou que não tem mais o que mostrar: as partes dela se foram. */
  let left = false;

  /** @type {OrganizationPageHost} */
  const host = {
    refresh() {
      // Uma alteração que estava em andamento quando a página saiu ainda pode pedir isto: a uma
      // organização que não aceita operação, ou que não é mais da pessoa, nada é pedido.
      if (!left) {
        refresh();
      }
    },
    reportFailure(error, messages) {
      if (isCancellation(error) || host.leavesPage(error)) {
        return;
      }
      if (isAnnouncedSessionLoss(error)) {
        // Nada foi alterado e nada pode ser lido: a página fica como está.
        return;
      }
      const { title, message } = describeError(error, {
        messages,
        unknownOutcome: PAGE_BEING_READ,
      });
      showToast({ variant: 'danger', title, message });
      // Seja qual for a recusa, o que está na tela pode ser o que levou a pessoa a pedir.
      host.refresh();
    },
    leavesPage(error) {
      if (!(error instanceof ApiError)) {
        return false;
      }
      const suspended = error.code === SUSPENDED_CODE;
      const organizationGone = suspended || isOrganizationNotFound(error);
      if (!organizationGone && !exit?.matches(error)) {
        return false;
      }
      if (left) {
        // Duas leituras em andamento podem trazer a mesma notícia: o estado é desenhado uma vez.
        return true;
      }
      left = true;
      // Nada que esteja a caminho pode ser desenhado sobre o estado que substitui as partes.
      cancel();
      // O controle que pediu a alteração sai junto com as partes. Sem isto, o foco do teclado
      // cairia no documento, e a pessoa ficaria em lugar nenhum da página.
      const heldFocus = content.contains(document.activeElement);
      if (organizationGone) {
        showContent(
          content,
          ...(suspended ? organizationSuspended(organization) : organizationNotFound()),
        );
        // Como em uma carga nova de qualquer dos dois estados: nenhuma seção desta organização é
        // oferecida, e o título do documento não a nomeia mais.
        renderOrganizationNav(navigation, { organization: undefined, current: section });
        document.title = pageTitle;
      } else {
        showContent(content, .../** @type {PageExit} */ (exit).state());
      }
      if (heldFocus) {
        content.closest('main')?.focus({ preventScroll: true });
      }
      return true;
    },
    hasLeft: () => left,
  };
  return host;
}
