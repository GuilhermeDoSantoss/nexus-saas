/**
 * Aceitação de um convite (`/invitation#token=<token>`): a página que o link de um convite abre.
 *
 * Depende de `GET /app/api/v1/session`, `GET /app/api/v1/organizations` (para o cabeçalho) e `POST
 * /app/api/v1/invitations/accept`. Estados:
 *
 *   carregando   o esqueleto que já está no documento;
 *   sem token    o link veio cortado ou não é de um convite: o que pedir;
 *   sem sessão   o convite é explicado e a entrada é oferecida em outra aba; quando a pessoa volta
 *                a esta aba com a sessão aberta, a página segue sozinha;
 *   com sessão   quem entrou, o que aceitar significa, e o botão que aceita;
 *   recusado     o motivo, pelo código da recusa, e a saída que serve para ele. Uma recusa que
 *                tentar de novo não muda leva o botão embora;
 *   em dúvida    a resposta da aceitação se perdeu. A página lê a lista de organizações e diz o que
 *                encontrou: uma nova, com o link para abri-la, ou nenhuma, com o link para a lista.
 *                O botão continua, porque aceitar de novo é seguro;
 *   aceito       o navegador vai para a página da organização em que a pessoa entrou;
 *   erro         o estado de erro comum, quando a sessão não pôde ser lida.
 *
 * Abrir o link não aceita nada. A requisição é enviada quando a pessoa aciona o botão, uma vez (o
 * botão fica ocupado enquanto ela corre e enquanto o navegador sai), e nunca é repetida pela
 * página.
 *
 * O fragmento do endereço é do token, e a página o mantém assim (`keepTokenInAddress`): o link
 * "pular para o conteúdo" move o foco sem reescrever o fragmento, e um endereço cujo fragmento
 * mudou com a página aberta (outro link colado na mesma aba, ou um passo no histórico) carrega a
 * página de novo. O convite que a página aceitaria é sempre o que o endereço mostra.
 *
 * Por que a entrada abre em outra aba: uma entrada sempre volta ao endereço fixo de início (o
 * backend não segue destino que uma requisição pudesse informar), e o token só existe no endereço
 * desta aba (invitation-token.js). Sair desta aba para entrar perderia o convite; levar o token
 * pela entrada exigiria guardá-lo, o que a interface não faz. O cookie de sessão é compartilhado
 * pelas abas do navegador: entrar lá é entrar aqui.
 *
 * A página não decide nada sobre o convite: se ele existe, se ainda vale e se foi emitido para esta
 * pessoa é o backend que responde.
 */
import { MailOpen, Unlink } from 'lucide';
import { OUTCOME_UNKNOWN_TITLE } from '../../shared/api/error-messages.js';
import { listMyOrganizations } from '../../shared/api/organizations-api.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { HOME_PATH, SIGN_IN_PATH, readSession } from '../../shared/api/session-api.js';
import { isOutcomeUnknown, readRealState } from '../../shared/api/unknown-outcome.js';
import {
  organizationsLink,
  showAppHeader,
  showContent,
  showPageError,
} from '../../shared/components/app-page.js';
import { runWhileBusy, setButtonBusy } from '../../shared/components/busy-button.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { errorState } from '../../shared/components/error-state.js';
import { icon } from '../../shared/components/icon.js';
import { watchSession } from '../../shared/components/session-recovery.js';
import { ORGANIZATIONS_PATH, overviewAddress } from '../../shared/utils/app-routes.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el } from '../../shared/utils/dom.js';
import { isOrganizationId } from '../../shared/utils/identifiers.js';
import { reloadWhenRestoredFromHistory } from '../../shared/utils/page-restore.js';
import { acceptInvitation } from './invitation-api.js';
import { invitationTokenIn } from './invitation-token.js';

const content = /** @type {HTMLElement} */ (document.getElementById('invitation-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

const ASK_FOR_ANOTHER = 'Peça um novo convite a quem administra a organização.';

/**
 * As recusas de uma aceitação, na língua da pessoa, por código de erro.
 *
 * `invitation.not_found` cobre um token que o backend não conhece e um convite emitido para outro
 * endereço: o backend não os distingue, e o texto também não.
 */
const MESSAGES = {
  'invitation.not_found': {
    title: 'Não encontramos um convite para a sua conta',
    message:
      'O link pode estar incompleto, ou o convite foi enviado para outro e-mail. Confira se você entrou com a conta do e-mail convidado; se não, saia pelo menu da conta e abra o link do convite de novo.',
  },
  'invitation.not_pending': {
    title: 'Este convite não está mais disponível',
    message: `Ele já foi aceito, foi cancelado ou venceu. Se você já aceitou, a organização está na sua lista. ${ASK_FOR_ANOTHER}`,
  },
  'invitation.already_member': {
    title: 'Você já participa desta organização',
    message: 'A organização já está na sua lista.',
  },
  'invitation.inviter_not_authorized': {
    title: 'Este convite perdeu a validade',
    message: `Quem convidou não pode mais conceder esse papel. ${ASK_FOR_ANOTHER}`,
  },
  // Só acontece quando outra requisição registrou a participação da pessoa no mesmo instante (o
  // backend percebe pela chave primária, e a outra requisição venceu). Não é o caso de uma
  // participação encerrada antes: uma aceitação restaura essa. O texto diz só o que se sabe, e a
  // página leva o botão embora porque a participação agora existe.
  'organization.membership_already_exists': {
    title: 'Este convite não pôde ser aceito agora',
    message:
      'Sua participação nesta organização foi registrada por outro pedido ao mesmo tempo. Ela deve estar na sua lista de organizações; se não estiver, abra o link do convite de novo.',
  },
  'invitation.recipient_unverified': {
    title: 'Confirme seu e-mail para aceitar',
    message:
      'Um convite vale para um e-mail confirmado. Confirme o seu no provedor de identidade, saia pelo menu da conta e abra o link do convite de novo.',
  },
};

/**
 * A resposta da aceitação se perdeu e a lista de organizações não mostrou uma nova, ou não pôde ser
 * lida.
 */
const ACCEPTANCE_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: o convite pode ter sido aceito ou não. Veja se a organização já está na sua lista. Aceitar de novo é seguro: um convite só pode ser usado uma vez.',
};

/**
 * O que dizer quando uma aceitação ficou em dúvida e há uma organização nova na lista.
 *
 * O convite não diz à página de qual organização é, e a pessoa pode ter entrado em outra enquanto
 * esta página estava aberta. O texto conta o que a lista mostra e deixa a conclusão para quem sabe
 * quem o convidou.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} joined a organização nova
 * @param {boolean} canRepeat se o botão de aceitar continua na página
 * @returns {import('../../shared/api/error-messages.js').ErrorText}
 */
const joinedFinding = ({ name }, canRepeat) => ({
  title: `Você já participa de ${name}`,
  message: [
    'Esta organização entrou na sua lista depois que você abriu esta página. Se é a do convite, ele já foi aceito.',
    canRepeat && 'Se não é, aceitar de novo é seguro: um convite só pode ser usado uma vez.',
  ]
    .filter(Boolean)
    .join(' '),
});

/** O link para uma organização da lista, sem a marca que faz a página dela dizer "convite aceito". */
const openLink = ({ id, name }) =>
  el('a', {
    className: 'btn btn-secondary',
    text: `Abrir ${name}`,
    attrs: { href: overviewAddress(id) },
  });

/** Recusas que tentar de novo não muda: o botão que aceita vai embora. */
const FINAL_REFUSALS = new Set([
  'invitation.not_found',
  'invitation.not_pending',
  'invitation.already_member',
  'invitation.inviter_not_authorized',
  'organization.membership_already_exists',
]);

/**
 * Mantém o fragmento do endereço para o token enquanto a página estiver aberta.
 *
 * Duas coisas tirariam o token do endereço, ou o trocariam, sem carregar a página de novo (uma
 * navegação que só muda o fragmento não carrega nada):
 *
 * - o link "pular para o conteúdo" é `href="#main"`. Seguido como link, ele trocaria o token por
 *   `#main` e acrescentaria uma entrada ao histórico: uma recarga posterior não acharia convite, e
 *   "voltar" da organização voltaria ao endereço com o token usado. Aqui ele leva o foco ao
 *   conteúdo, que é tudo para o que serve, e não mexe no endereço;
 * - outro link de convite colado na mesma aba, ou alcançado pelo histórico, muda o fragmento
 *   embaixo de uma página que já leu o primeiro token. A página mostraria um endereço e aceitaria
 *   outro convite. Em vez disso ela é carregada de novo, e lê o que o endereço diz agora.
 *
 * @returns {void}
 */
function keepTokenInAddress() {
  const main = document.getElementById('main');
  document.querySelector('.nx-skip-link')?.addEventListener('click', (event) => {
    event.preventDefault();
    main?.focus();
  });
  window.addEventListener('hashchange', () => window.location.reload());
}

/**
 * Leva o foco ao título do estado que acabou de ser desenhado.
 *
 * Para quando o controle que tinha o foco foi substituído junto com o estado dele: sem isto o foco
 * volta ao documento, e o próximo Tab de quem usa o teclado começa no topo da página.
 *
 * @returns {void}
 */
function focusTitle() {
  /** @type {HTMLElement | null} */ (content.querySelector('h1'))?.focus();
}

/** Desenha o estado de um endereço sem token utilizável. */
function showNoToken() {
  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: Unlink,
          title: 'Este link de convite está incompleto',
          description:
            'Abra o link exatamente como você o recebeu. Se ele foi cortado ao ser copiado, peça a quem convidou que envie de novo.',
          headingLevel: 1,
        }),
      ]),
    ]),
  );
}

/**
 * Desenha o estado sem sessão e segue quando a pessoa volta com ela aberta.
 *
 * A sessão é lida de novo sempre que esta aba fica visível ou recebe o foco, e quando a pessoa diz
 * que entrou. As leituras param assim que uma delas encontra uma sessão.
 *
 * @param {string} token o token do convite
 * @returns {void}
 */
function showSignedOut(token) {
  const watching = new AbortController();
  /** @type {Promise<'signed-in' | 'signed-out' | 'unknown'> | null} */
  let reading = null;

  /**
   * Lê a sessão; com uma, para de acompanhar e passa à aceitação.
   *
   * Só a leitura em si pode falhar em silêncio. Uma falha ao desenhar a aceitação é um defeito da
   * página, e aparece.
   *
   * @returns {Promise<'signed-in' | 'signed-out' | 'unknown'>} o que a leitura encontrou; `unknown`
   *   quando a sessão não pôde ser consultada
   */
  async function read() {
    let state;
    try {
      state = await readSession();
    } catch {
      // Não deu para perguntar. Nada muda, e a próxima volta à aba pergunta de novo.
      return 'unknown';
    }
    if (!state.signedIn) {
      return 'signed-out';
    }
    watching.abort();
    await showSignedIn(state.session, token);
    return 'signed-in';
  }

  /**
   * Lê a sessão, a menos que uma leitura já esteja em andamento; nesse caso espera por ela: voltar
   * à aba e acionar o botão em seguida fazem uma requisição, e os dois esperam a resposta dela.
   *
   * @returns {Promise<'signed-in' | 'signed-out' | 'unknown' | 'stopped'>} o que encontrou a
   *   leitura que atende esta chamada; `stopped` quando uma sessão já tinha sido encontrada e a
   *   página seguiu
   */
  function checkAgain() {
    if (watching.signal.aborted) {
      return Promise.resolve(/** @type {const} */ ('stopped'));
    }
    reading ??= read().finally(() => {
      reading = null;
    });
    return reading;
  }

  const { signal } = watching;
  document.addEventListener(
    'visibilitychange',
    () => document.visibilityState === 'visible' && checkAgain(),
    { signal },
  );
  window.addEventListener('focus', () => checkAgain(), { signal });

  const signIn = el('a', {
    className: 'btn btn-primary',
    text: 'Entrar em nova aba',
    // `noopener`: a aba da entrada não recebe acesso a esta página, que guarda o token.
    attrs: { href: SIGN_IN_PATH, target: '_blank', rel: 'noopener' },
  });
  const signedIn = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', text: 'Já entrei', attrs: { type: 'button' } })
  );
  const stillOut = el('p', { className: 'small text-secondary mb-0', attrs: { role: 'status' } });
  signedIn.addEventListener('click', async () => {
    stillOut.textContent = '';
    const found = await runWhileBusy(signedIn, checkAgain);
    if (found === 'signed-in') {
      // Este botão se foi com o estado a que pertencia: o foco vai para o novo.
      focusTitle();
    } else if (found === 'signed-out') {
      stillOut.textContent =
        'Ainda não encontramos sua sessão. Entre na outra aba e volte para cá.';
    } else if (found === 'unknown') {
      // Não é "não encontramos sessão": a página não conseguiu perguntar, e a pessoa pode muito bem
      // ter entrado.
      stillOut.textContent =
        'Não foi possível verificar sua sessão agora. Confira a conexão e tente de novo.';
    }
  });

  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('div', { className: 'nx-invitation__lead' }, [
          el('span', { className: 'nx-empty-state__icon' }, [
            icon(MailOpen, { className: 'nx-icon--lg' }),
          ]),
          el('h1', {
            className: 'nx-invitation__title',
            text: 'Você recebeu um convite para o Nexus',
          }),
        ]),
        el('p', {
          className: 'mb-0',
          text: 'Para aceitar, entre com a conta do e-mail que recebeu o convite. A entrada abre em outra aba; depois de entrar, volte para esta, que guarda o convite.',
        }),
        el('div', { className: 'nx-form-actions' }, [signIn, signedIn]),
        stillOut,
      ]),
    ]),
  );
}

/**
 * Procura a organização em que a pessoa pode ter entrado por uma aceitação cuja resposta se perdeu.
 *
 * O que a página sabe é quais organizações a pessoa tinha ao abrir. Uma única a mais é candidata;
 * com nenhuma, ou com mais de uma, nada se diz.
 *
 * @param {Array<import('../../shared/api/organizations-api.js').MyOrganization> | null} known as
 *   organizações lidas quando a página abriu, ou null quando não puderam ser lidas: sem elas não há
 *   com o que comparar
 * @returns {Promise<import('../../shared/api/organizations-api.js').MyOrganization | null>}
 */
async function findJoined(known) {
  if (known === null) {
    return null;
  }
  try {
    const now = await readRealState((signal) => listMyOrganizations({ signal }));
    const joined = now.filter(({ id }) => !known.some((before) => before.id === id));
    return joined.length === 1 ? joined[0] : null;
  } catch {
    return null;
  }
}

/**
 * Desenha a aceitação para quem entrou.
 *
 * @param {import('../../shared/api/session-api.js').Session} session a sessão de quem entrou
 * @param {string} token o token do convite
 * @returns {Promise<void>}
 */
async function showSignedIn(session, token) {
  // Outra conta entrou em outra aba com esta página aberta: a página é desenhada de novo para quem
  // está com a sessão agora, em vez de ir para a página de início como as outras fazem. O convite
  // está no endereço desta aba e sobrevive à recarga; é o motivo de a pessoa ter vindo, e trocar de
  // conta é o que a própria página sugere a quem entrou com a errada. O acompanhamento também
  // navega quando a pessoa escolhe "ir para a página de entrada" no aviso de sessão encerrada: essa
  // escolha é dela, e é seguida.
  watchSession({
    identityId: session.identityId,
    navigate: (path) =>
      path === HOME_PATH ? window.location.reload() : window.location.replace(path),
  });
  // O cabeçalho precisa das organizações da pessoa. Sem elas ele é desenhado mesmo assim, com o
  // menu da conta: quem entrou com a conta errada tem de conseguir sair daqui.
  let organizations;
  try {
    organizations = await listMyOrganizations();
  } catch {
    organizations = null;
  }
  showAppHeader(header, { session, organizations });

  const accept = /** @type {HTMLButtonElement} */ (
    el('button', {
      className: 'btn btn-primary',
      text: 'Aceitar convite',
      attrs: { type: 'button' },
    })
  );
  const later = el('a', {
    className: 'btn btn-secondary',
    text: 'Agora não',
    attrs: { href: HOME_PATH },
  });
  const actions = el('div', { className: 'nx-form-actions' }, [accept, later]);
  const outcome = el('div', { className: 'nx-invitation__outcome' });

  /**
   * Se alguma aceitação desta página ficou sem resposta. A partir daí, uma recusa pode ser só o
   * efeito dela: "convite já usado" é também o que o servidor responde a quem acabou de usá-lo.
   */
  let unconfirmed = false;
  /** O que a lista mostrou depois da última falha, quando há uma aceitação em dúvida. */
  let joined =
    /** @type {import('../../shared/api/organizations-api.js').MyOrganization | null} */ (null);

  /**
   * Envia a aceitação uma vez. Quando ela, ou uma anterior, ficou sem resposta, lê a lista de
   * organizações antes de repassar a falha, com o botão ainda ocupado.
   */
  async function acceptOnce() {
    joined = null;
    try {
      return await acceptInvitation(token);
    } catch (error) {
      unconfirmed ||= isOutcomeUnknown(error);
      if (unconfirmed && !isCancellation(error) && !isAnnouncedSessionLoss(error)) {
        joined = await findJoined(organizations);
      }
      throw error;
    }
  }

  /**
   * Desenha uma aceitação que falhou, ou da qual não se sabe.
   *
   * @param {unknown} error o que a requisição lançou
   * @param {boolean} final se tentar de novo não muda a recusa
   */
  function showOutcome(error, final) {
    const found = joined && joinedFinding(joined, !final);
    const code = error instanceof ApiError ? error.code : '';
    outcome.replaceChildren(
      errorState(error, {
        messages: found ? { [code]: found } : MESSAGES,
        unknownOutcome: found ?? ACCEPTANCE_UNCONFIRMED,
        headingLevel: 2,
        actions: joined ? [openLink(joined)] : isOutcomeUnknown(error) ? [organizationsLink()] : [],
      }),
    );
  }

  accept.addEventListener('click', async () => {
    outcome.replaceChildren();
    try {
      const accepted = await runWhileBusy(accept, acceptOnce);
      if (accepted === undefined) {
        // Um segundo acionamento com a primeira requisição em andamento: ignorado.
        return;
      }
      // Ocupado até o navegador sair: um acionamento nesse intervalo enviaria de novo o token usado
      // e escreveria "não está mais disponível" sobre um convite que acabou de ser aceito.
      setButtonBusy(accept, true);
      // `replace`: o endereço que tem um token usado sai do histórico desta aba.
      window.location.replace(
        isOrganizationId(accepted.organizationId)
          ? overviewAddress(accepted.organizationId, { joined: '1' })
          : ORGANIZATIONS_PATH,
      );
    } catch (error) {
      // Uma sessão que terminou é anunciada pelo aviso de sessão da página, uma vez; dizer aqui
      // também deixaria uma segunda mensagem na página depois de a sessão voltar.
      if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
        return;
      }
      const final = error instanceof ApiError && FINAL_REFUSALS.has(error.code);
      showOutcome(error, final);
      if (final) {
        // O botão vai embora. Quando ele tinha o foco, o foco passa ao que o substitui; quem foi
        // para outro controle nesse meio tempo fica onde está.
        const held = document.activeElement;
        const wayOut = organizationsLink();
        actions.replaceChildren(wayOut);
        if (held === accept || held === document.body || held === null) {
          wayOut.focus();
        }
      }
    }
  });

  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('div', { className: 'nx-invitation__lead' }, [
          el('span', { className: 'nx-empty-state__icon' }, [
            icon(MailOpen, { className: 'nx-icon--lg' }),
          ]),
          // Focável só por código: para onde o foco vai quando este estado substitui o sem sessão a
          // partir do botão dele (`focusTitle`).
          el('h1', {
            className: 'nx-invitation__title',
            text: 'Aceitar convite',
            attrs: { tabindex: '-1' },
          }),
        ]),
        el('p', { className: 'mb-0' }, [
          'Você entrou como ',
          // O nome é um dado registrado do provedor de identidade: escrito como texto.
          el('strong', { text: session.displayName ?? 'a conta desta sessão' }),
          '. Ao aceitar, você passa a participar da organização que enviou o convite, com o papel definido por quem convidou.',
        ]),
        el('p', {
          className: 'small text-secondary mb-0',
          text: 'O convite vale para o e-mail que o recebeu e só pode ser usado uma vez. Não é você? Saia pelo menu da conta e abra o link do convite de novo.',
        }),
        outcome,
        actions,
      ]),
    ]),
  );
}

/** Lê o endereço e a sessão e desenha o estado a que eles levam. */
async function start() {
  reloadWhenRestoredFromHistory();
  keepTokenInAddress();
  const token = invitationTokenIn();
  if (token === null) {
    showNoToken();
    return;
  }
  let state;
  try {
    state = await readSession();
  } catch (error) {
    showPageError(content, error);
    return;
  }
  if (state.signedIn) {
    await showSignedIn(state.session, token);
  } else {
    showSignedOut(token);
  }
}

await start();
