/**
 * O que uma página faz quando a sessão termina enquanto a pessoa trabalha: ela mantém a página,
 * oferece um login em outra aba e só aceita a sessão de volta para a mesma identidade.
 */
import Modal from 'bootstrap/js/src/modal.js';
import Offcanvas from 'bootstrap/js/src/offcanvas.js';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { request } from '../../src/shared/api/http-client.js';
import { watchSession } from '../../src/shared/components/session-recovery.js';

const ANA = '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a';
const BRUNO = '9d1f3c7a-5b2e-4a86-9c40-7e6d5f4a3b2c';

const json = (body) =>
  new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json' } });

const problem = (status, code) =>
  new Response(JSON.stringify({ status, code, type: `/problems/${code}`, title: 'Problem' }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  });

const sessionOf = (identityId) =>
  json({ identityId, firstAccess: false, identityProviderLogoutUrl: 'https://idp.example/logout' });

/** O que o backend simulado responde para a sessão; cada teste o define. */
let sessionAnswer;
let watcher;
let navigate;

/** Uma requisição da página que não encontra a sessão, como faria uma tela do produto. */
async function loseSession() {
  await request('/organizations').catch(() => {});
  vi.runAllTimers();
}

/** A pessoa volta a esta aba. */
async function returnToTab() {
  window.dispatchEvent(new Event('focus'));
  // A sessão é lida de novo e a resposta dela tratada.
  await vi.advanceTimersByTimeAsync(0);
  // Tempo suficiente para o diálogo fechar, e curto o bastante para a confirmação ainda estar na
  // tela.
  vi.advanceTimersByTime(1000);
}

const dialog = () => document.querySelector('.modal');

/** O diálogo do aviso, distinguido de um diálogo da página. */
const sessionDialog = () => document.querySelector('.modal[data-nx-session-notice]');

/** O aviso desenhado dentro de uma sobreposição da página, em vez de em um diálogo próprio. */
const noticeInside = (overlay) => overlay.querySelector('.alert[role="alert"]');

/**
 * Um diálogo ou uma gaveta da página que está aberta, como o Bootstrap a deixa: na tela, com o
 * campo em que a pessoa estava digitando.
 *
 * @param {'modal' | 'offcanvas'} kind
 */
function openOverlay(kind) {
  const field = document.createElement('input');
  const body = document.createElement('div');
  body.className = `${kind}-body`;
  body.append(field);
  const overlay = document.createElement('div');
  overlay.className = `${kind} show`;
  overlay.id = 'page-overlay';
  overlay.append(body);
  document.body.append(overlay);
  field.focus();
  return { overlay, body, field };
}

/** A sobreposição terminou de fechar, como o Bootstrap o informa. */
function closeOverlay(overlay, kind) {
  overlay.classList.remove('show');
  overlay.dispatchEvent(new Event(`hidden.bs.${kind}`, { bubbles: true }));
}

/** Os componentes reais do Bootstrap criados por um teste, liberados quando ele termina. */
let instances = [];

/**
 * Um diálogo ou uma gaveta da página conduzido pelo próprio Bootstrap, com um controle da página
 * atrás dele: a abertura e o fechamento passam pelas transições e pelos eventos que uma tela do
 * produto vê. Nada é mostrado até o teste pedir (`instance.show()`).
 *
 * @param {'modal' | 'offcanvas'} kind
 */
function realOverlay(kind) {
  const behind = document.createElement('button');
  behind.textContent = 'Behind';
  const header = document.createElement('div');
  header.className = `${kind}-header`;
  const body = document.createElement('div');
  body.className = `${kind}-body`;
  // Um controle da própria sobreposição, que é para onde a retenção de foco dela manda um foco que
  // saiu.
  const inner = document.createElement('button');
  inner.textContent = 'Inside';
  body.append(inner);
  const overlay = document.createElement('div');
  overlay.tabIndex = -1;
  if (kind === 'modal') {
    overlay.className = 'modal fade';
    const content = document.createElement('div');
    content.className = 'modal-content';
    content.append(header, body);
    const frame = document.createElement('div');
    frame.className = 'modal-dialog';
    frame.append(content);
    overlay.append(frame);
  } else {
    overlay.className = 'offcanvas offcanvas-end';
    overlay.append(header, body);
  }
  document.body.append(behind, overlay);
  const instance = kind === 'modal' ? new Modal(overlay) : new Offcanvas(overlay);
  instances.push(instance);
  return { overlay, header, body, behind, instance };
}

beforeEach(() => {
  vi.useFakeTimers();
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  sessionAnswer = () => problem(401, 'auth.session_expired');
  vi.stubGlobal(
    'fetch',
    vi.fn(async (path) =>
      path === '/app/api/v1/session' ? sessionAnswer() : problem(401, 'auth.session_expired'),
    ),
  );
  navigate = vi.fn();
  watcher = watchSession({ identityId: ANA, navigate });
});

afterEach(() => {
  watcher.stop();
  vi.runAllTimers();
  // Libera as retenções de foco e o bloqueio de rolagem que uma sobreposição real deixou no
  // documento.
  for (const instance of instances) {
    instance.dispose();
  }
  instances = [];
  vi.useRealTimers();
  document.body.replaceChildren();
  document.body.removeAttribute('style');
  document.body.removeAttribute('class');
});

describe('watchSession', () => {
  it('shows nothing while the session is alive', async () => {
    fetch.mockImplementation(async () => json({ items: [] }));

    await request('/organizations');
    vi.runAllTimers();

    expect(dialog()).toBeNull();
  });

  it('says the session ended, as a dialog, and keeps the page where it is', async () => {
    await loseSession();

    expect(dialog().getAttribute('role')).toBe('dialog');
    expect(dialog().getAttribute('aria-modal')).toBe('true');
    const title = document.getElementById(dialog().getAttribute('aria-labelledby'));
    const message = document.getElementById(dialog().getAttribute('aria-describedby'));
    expect(title.textContent).toBe('Sua sessão terminou');
    expect(message.textContent).toContain('entre novamente em uma nova aba');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('offers the sign-in in another tab, which gets no handle on this page', async () => {
    await loseSession();

    const signIn = dialog().querySelector('a');
    expect(signIn.textContent).toBe('Entrar em nova aba');
    expect(signIn.getAttribute('href')).toBe('/oauth2/authorization/keycloak');
    expect(signIn.getAttribute('target')).toBe('_blank');
    expect(signIn.getAttribute('rel')).toBe('noopener');
    expect(document.activeElement).toBe(signIn);
  });

  it('opens one dialog however many requests find the session gone', async () => {
    await Promise.all([
      request('/organizations').catch(() => {}),
      request('/organizations').catch(() => {}),
      request('/organizations').catch(() => {}),
    ]);
    vi.runAllTimers();

    expect(document.querySelectorAll('.modal')).toHaveLength(1);
  });

  it('holds Tab while its dialog is still opening, and lets it go once the dialog is on screen', async () => {
    // O Bootstrap só mantém o foco dentro de um diálogo depois que ele terminou de abrir. Este
    // aviso deixa o foco onde a pessoa estava, então até lá o Tab percorreria a página atrás dele.
    await request('/organizations').catch(() => {});
    expect(dialog()).not.toBeNull();
    const whileOpening = new KeyboardEvent('keydown', {
      key: 'Tab',
      bubbles: true,
      cancelable: true,
    });
    document.body.dispatchEvent(whileOpening);
    expect(whileOpening.defaultPrevented).toBe(true);

    vi.runAllTimers();

    const onScreen = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
    document.body.dispatchEvent(onScreen);
    expect(onScreen.defaultPrevented).toBe(false);
  });

  it('lets the person leave for the entry page, which explains the ended session', async () => {
    await loseSession();

    [...dialog().querySelectorAll('button')]
      .find((button) => button.textContent === 'Ir para a página de entrada')
      .click();

    expect(navigate).toHaveBeenCalledWith('/?session=expired');
  });
});

describe('coming back to the tab', () => {
  it('closes the dialog when the same person signed in again', async () => {
    await loseSession();
    sessionAnswer = () => sessionOf(ANA);

    await returnToTab();

    expect(dialog()).toBeNull();
    expect(navigate).not.toHaveBeenCalled();
    expect(document.querySelector('.toast').textContent).toContain('Sessão restabelecida');
  });

  it('closes the dialog even when the person is back before it finished opening', async () => {
    // O Bootstrap ignora um pedido de fechar um diálogo que ainda está abrindo.
    await request('/organizations').catch(() => {});
    expect(dialog()).not.toBeNull();
    sessionAnswer = () => sessionOf(ANA);

    window.dispatchEvent(new Event('focus'));
    await vi.advanceTimersByTimeAsync(0);
    expect(dialog()).not.toBeNull();
    vi.advanceTimersByTime(1000);

    expect(dialog()).toBeNull();
  });

  it('announces the session once when the tab reports the return again while closing', async () => {
    await loseSession();
    sessionAnswer = () => sessionOf(ANA);

    window.dispatchEvent(new Event('focus'));
    await vi.advanceTimersByTimeAsync(0);
    window.dispatchEvent(new Event('focus'));
    await vi.advanceTimersByTimeAsync(0);

    expect(document.querySelectorAll('.toast')).toHaveLength(1);
  });

  it('leaves for the start page when somebody else signed in', async () => {
    // A página ainda mostra o que a primeira pessoa viu: isso não pode continuar na tela.
    await loseSession();
    sessionAnswer = () => sessionOf(BRUNO);

    await returnToTab();

    expect(navigate).toHaveBeenCalledWith('/home');
    expect(dialog()).not.toBeNull();
  });

  it('keeps the dialog while nobody signed in', async () => {
    await loseSession();

    await returnToTab();

    expect(dialog()).not.toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('keeps the dialog when the session could not be read, and asks again next time', async () => {
    await loseSession();
    sessionAnswer = () => problem(503, 'platform.dependency_unavailable');
    await returnToTab();
    expect(dialog()).not.toBeNull();

    sessionAnswer = () => sessionOf(ANA);
    await returnToTab();

    expect(dialog()).toBeNull();
  });

  it('reads the session once when the tab reports its return twice', async () => {
    await loseSession();
    fetch.mockClear();

    // Como acontece: a pessoa tinha saído, e um navegador informa a volta duas vezes (a janela
    // recebeu o foco, a aba ficou visível).
    window.dispatchEvent(new Event('blur'));
    window.dispatchEvent(new Event('focus'));
    document.dispatchEvent(new Event('visibilitychange'));
    await vi.advanceTimersByTimeAsync(0);

    expect(fetch).toHaveBeenCalledTimes(1);
  });

  /**
   * Uma leitura da sessão que é respondida quando o teste diz, e o que respondem as leituras depois
   * dela.
   */
  function slowFirstRead(later) {
    let answerFirst;
    const first = new Promise((resolve) => {
      answerFirst = resolve;
    });
    let reads = 0;
    sessionAnswer = () => {
      reads += 1;
      return reads === 1 ? first : later();
    };
    return { answerFirst, reads: () => reads };
  }

  /** Deixa toda resposta já dada ser tratada, e as requisições a que ela leva serem respondidas. */
  async function settle() {
    for (let round = 0; round < 5; round += 1) {
      await vi.advanceTimersByTimeAsync(0);
    }
  }

  it('reads the session again when the person left and came back during the read', async () => {
    // A leitura em andamento é respondida com o que era verdade antes de outra pessoa entrar na
    // outra aba: ela não pode ser a última palavra sobre quem usa esta página.
    const { answerFirst, reads } = slowFirstRead(() => sessionOf(BRUNO));
    window.dispatchEvent(new Event('focus'));

    window.dispatchEvent(new Event('blur'));
    window.dispatchEvent(new Event('focus'));
    answerFirst(sessionOf(ANA));
    await settle();

    expect(reads()).toBe(2);
    expect(navigate).toHaveBeenCalledWith('/home');
  });

  it('counts the tab going to the background as leaving', async () => {
    const { answerFirst, reads } = slowFirstRead(() => sessionOf(BRUNO));
    window.dispatchEvent(new Event('focus'));

    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    document.dispatchEvent(new Event('visibilitychange'));
    visibility.mockReturnValue('visible');
    document.dispatchEvent(new Event('visibilitychange'));
    answerFirst(sessionOf(ANA));
    await settle();

    expect(reads()).toBe(2);
    expect(navigate).toHaveBeenCalledWith('/home');
  });

  it('reads again after a read that failed, when the person had left and come back', async () => {
    const { answerFirst, reads } = slowFirstRead(() => sessionOf(BRUNO));
    window.dispatchEvent(new Event('focus'));

    window.dispatchEvent(new Event('blur'));
    window.dispatchEvent(new Event('focus'));
    answerFirst(problem(503, 'platform.dependency_unavailable'));
    await settle();

    expect(reads()).toBe(2);
    expect(navigate).toHaveBeenCalledWith('/home');
  });

  it('does not read again when the person only left: the next return will ask', async () => {
    const { answerFirst, reads } = slowFirstRead(() => sessionOf(BRUNO));
    window.dispatchEvent(new Event('focus'));

    window.dispatchEvent(new Event('blur'));
    answerFirst(sessionOf(ANA));
    await settle();

    expect(reads()).toBe(1);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not read again once the page left for somebody else', async () => {
    const { answerFirst, reads } = slowFirstRead(() => sessionOf(ANA));
    window.dispatchEvent(new Event('focus'));

    window.dispatchEvent(new Event('blur'));
    window.dispatchEvent(new Event('focus'));
    answerFirst(sessionOf(BRUNO));
    await settle();

    expect(reads()).toBe(1);
    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('leaves for the start page when somebody else signed in, with no dialog on screen', async () => {
    // Nenhuma requisição desta página falhou: a outra pessoa entrou em outra aba, e daí em diante
    // tudo o que esta página enviasse seria enviado como ela.
    sessionAnswer = () => sessionOf(BRUNO);

    await returnToTab();

    expect(navigate).toHaveBeenCalledWith('/home');
  });

  it('leaves for the start page when somebody else signed in after the dialog was closed', async () => {
    await loseSession();
    dialog().querySelector('.btn-close').click();
    vi.runAllTimers();
    expect(dialog()).toBeNull();
    sessionAnswer = () => sessionOf(BRUNO);

    await returnToTab();

    expect(navigate).toHaveBeenCalledWith('/home');
  });

  it('changes nothing when the same person comes back to a page whose session is fine', async () => {
    sessionAnswer = () => sessionOf(ANA);

    await returnToTab();

    expect(navigate).not.toHaveBeenCalled();
    expect(dialog()).toBeNull();
    expect(document.querySelector('.toast')).toBeNull();
  });

  it('shows nothing by itself when the tab comes back without a session', async () => {
    // O aviso pertence a uma requisição da página que falhou, o que mantém o motivo na tela.
    await returnToTab();

    expect(dialog()).toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not read the session after it stopped watching', async () => {
    watcher.stop();
    fetch.mockClear();

    await returnToTab();

    expect(fetch).not.toHaveBeenCalled();
  });

  it('does not act on an answer that arrives after it stopped watching', async () => {
    sessionAnswer = () => sessionOf(BRUNO);

    window.dispatchEvent(new Event('focus'));
    watcher.stop();
    await vi.advanceTimersByTimeAsync(0);

    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not read the session while the tab is in the background', async () => {
    await loseSession();
    fetch.mockClear();
    vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');

    document.dispatchEvent(new Event('visibilitychange'));
    await vi.advanceTimersByTimeAsync(0);

    expect(fetch).not.toHaveBeenCalled();
  });
});

describe('closing the dialog', () => {
  it('is allowed, and the next request that finds no session opens it again', async () => {
    await loseSession();

    dialog().querySelector('.btn-close').click();
    vi.runAllTimers();
    expect(dialog()).toBeNull();

    await loseSession();
    expect(dialog()).not.toBeNull();
  });

  it('gives the focus back to the control the person was using', async () => {
    const save = document.createElement('button');
    document.body.append(save);
    save.focus();
    await loseSession();

    dialog().querySelector('.btn-close').click();
    vi.runAllTimers();

    expect(document.activeElement).toBe(save);
  });

  it('gives the focus back to the button of the request, which the browser left without it', async () => {
    const save = document.createElement('button');
    document.body.append(save);
    save.focus();
    // O que um navegador faz quando o botão em foco é desabilitado enquanto a requisição dele roda:
    // o foco está no documento quando o `401` chega (medido no Chromium; o jsdom o mantém).
    save.blur();
    expect(document.activeElement).toBe(document.body);
    await loseSession();

    dialog().querySelector('.btn-close').click();
    vi.runAllTimers();

    expect(document.activeElement).toBe(save);
  });

  it('never takes a control of the notice for the control the person was using', async () => {
    const { overlay, field } = openOverlay('offcanvas');
    field.blur();
    await loseSession();
    // O aviso tomou o foco para o link de login dele, e saiu junto com a sobreposição.
    closeOverlay(overlay, 'offcanvas');
    expect(document.activeElement).toBe(document.body);
    await loseSession();

    sessionDialog().querySelector('.btn-close').click();
    vi.runAllTimers();

    expect(document.activeElement).toBe(field);
  });
});

describe.each([['modal'], ['offcanvas']])('with a %s of the page already open', (kind) => {
  it('draws the notice inside it instead of opening a dialog over it', async () => {
    // O Bootstrap não suporta um modal sobre outro: o segundo toma a retenção de foco do primeiro e
    // não a devolve.
    const { overlay, body, field } = openOverlay(kind);
    field.value = 'Atlas';

    await loseSession();

    expect(document.querySelectorAll('.modal, .offcanvas')).toHaveLength(1);
    const notice = noticeInside(overlay);
    expect(notice.textContent).toContain('Sua sessão terminou');
    expect(field.value).toBe('Atlas');
    // Logo antes do corpo, e não dentro dele: o corpo é o que a tela redesenha.
    expect(body.previousElementSibling).toBe(notice);
    expect(body.contains(notice)).toBe(false);
  });

  it('keeps the notice when the screen redraws the body of the overlay', async () => {
    // O que uma gaveta faz quando a carga dela falhou: desenha o próprio estado de erro no corpo.
    const { overlay, body } = openOverlay(kind);
    await loseSession();

    body.replaceChildren(document.createElement('p'));

    expect(noticeInside(overlay)).not.toBeNull();
    expect(noticeInside(overlay).querySelector('a').getAttribute('href')).toBe(
      '/oauth2/authorization/keycloak',
    );
  });

  it('draws the notice at the top of an overlay that has no body', async () => {
    const { overlay, body } = openOverlay(kind);
    body.className = '';

    await loseSession();

    expect(overlay.firstElementChild).toBe(noticeInside(overlay));
  });

  it('announces again when the screen took the notice off the page', async () => {
    // Um redesenho da sobreposição inteira: nenhum evento do Bootstrap diz que o aviso sumiu.
    const { overlay } = openOverlay(kind);
    await loseSession();
    noticeInside(overlay).remove();

    await loseSession();

    expect(overlay.querySelectorAll('.alert[role="alert"]')).toHaveLength(1);
  });

  it('confirms nothing for a notice the screen had already taken off the page', async () => {
    const { overlay } = openOverlay(kind);
    await loseSession();
    noticeInside(overlay).remove();
    sessionAnswer = () => sessionOf(ANA);

    await returnToTab();

    expect(document.querySelector('.toast')).toBeNull();
  });

  it('offers the same two ways out and takes the focus to the sign-in', async () => {
    const { overlay } = openOverlay(kind);

    await loseSession();

    const signIn = noticeInside(overlay).querySelector('a');
    expect(signIn.getAttribute('href')).toBe('/oauth2/authorization/keycloak');
    expect(signIn.getAttribute('target')).toBe('_blank');
    expect(signIn.getAttribute('rel')).toBe('noopener');
    expect(document.activeElement).toBe(signIn);
    noticeInside(overlay).querySelector('button').click();
    expect(navigate).toHaveBeenCalledWith('/?session=expired');
  });

  it('draws one notice however many requests find the session gone', async () => {
    const { overlay } = openOverlay(kind);

    await Promise.all([loseSession(), loseSession(), loseSession()]);

    expect(overlay.querySelectorAll('.alert[role="alert"]')).toHaveLength(1);
    expect(dialog() === null || dialog() === overlay).toBe(true);
  });

  it('removes the notice when the same person signed in again, and returns the focus', async () => {
    const { overlay, field } = openOverlay(kind);
    await loseSession();
    sessionAnswer = () => sessionOf(ANA);

    await returnToTab();

    expect(noticeInside(overlay)).toBeNull();
    expect(document.activeElement).toBe(field);
    expect(document.querySelector('.toast').textContent).toContain('Sessão restabelecida');
  });

  it('goes away with the overlay, and the next request announces again', async () => {
    const { overlay } = openOverlay(kind);
    await loseSession();

    closeOverlay(overlay, kind);
    expect(noticeInside(overlay)).toBeNull();

    await loseSession();
    // A página está livre agora: o aviso é um diálogo próprio.
    expect(document.querySelector('.modal[role="dialog"]')).not.toBeNull();
  });

  it('stays when what closed was something inside the overlay', async () => {
    const { overlay, body } = openOverlay(kind);
    await loseSession();

    // Os eventos do Bootstrap sobem pela árvore: este é de um componente aninhado na sobreposição.
    body.dispatchEvent(new Event(`hidden.bs.${kind}`, { bubbles: true }));

    expect(noticeInside(overlay)).not.toBeNull();
  });

  it('leaves the focus alone when what finished opening was something inside the overlay', async () => {
    const { body, field } = openOverlay(kind);
    await loseSession();
    field.focus();

    // Os eventos do Bootstrap sobem pela árvore: este é de um componente aninhado na sobreposição.
    body.dispatchEvent(new Event(`shown.bs.${kind}`, { bubbles: true }));

    expect(document.activeElement).toBe(field);
  });

  it('is removed when the page stops watching', async () => {
    const { overlay } = openOverlay(kind);
    await loseSession();

    watcher.stop();

    expect(noticeInside(overlay)).toBeNull();
  });
});

describe.each([['modal'], ['offcanvas']])('with a real %s of the page', (kind) => {
  it('draws the notice inside it while it is still opening', async () => {
    // O caso comum: uma gaveta carrega o conteúdo quando abre, e o `401` chega muito antes do fim
    // da transição, que é quando o Bootstrap marca a sobreposição como mostrada.
    const { overlay, body, instance } = realOverlay(kind);
    instance.show();
    expect(overlay.classList.contains('show')).toBe(false);

    await request('/tasks/1').catch(() => {});

    expect(sessionDialog()).toBeNull();
    expect(body.previousElementSibling).toBe(noticeInside(overlay));
  });

  it('leaves the overlay with its focus trap, and the focus on the way back in', async () => {
    const { overlay, behind, instance } = realOverlay(kind);
    instance.show();
    await request('/tasks/1').catch(() => {});

    vi.runAllTimers();

    expect(overlay.classList.contains('show')).toBe(true);
    // O Bootstrap toma o foco para a sobreposição quando a abertura termina; o aviso o recebe de
    // volta.
    expect(document.activeElement).toBe(noticeInside(overlay).querySelector('a'));
    behind.focus();
    expect(overlay.contains(document.activeElement)).toBe(true);
  });

  it('keeps the focus inside the overlay when the control the person used is behind it', async () => {
    // A linha que abriu a gaveta tinha o foco quando o `401` da carga dela chegou.
    const { overlay, behind, instance } = realOverlay(kind);
    behind.focus();
    instance.show();
    await request('/tasks/1').catch(() => {});
    vi.runAllTimers();
    sessionAnswer = () => sessionOf(ANA);
    const focusBehind = vi.spyOn(behind, 'focus');

    await returnToTab();

    expect(noticeInside(overlay)).toBeNull();
    expect(document.activeElement).toBe(overlay);
    // Nunca mandado para trás da sobreposição, nem para a retenção de foco dela o trazer de volta.
    expect(focusBehind).not.toHaveBeenCalled();
  });

  it('draws the notice inside it once it is open', async () => {
    const { overlay, instance } = realOverlay(kind);
    instance.show();
    vi.runAllTimers();

    await loseSession();

    expect(sessionDialog()).toBeNull();
    expect(noticeInside(overlay)).not.toBeNull();
  });

  it('opens a dialog of its own when the overlay already started to close', async () => {
    // Um aviso desenhado dentro de uma sobreposição que está saindo sairia com ela.
    const { overlay, instance } = realOverlay(kind);
    instance.show();
    vi.runAllTimers();
    instance.hide();

    await request('/tasks/1').catch(() => {});

    expect(noticeInside(overlay)).toBeNull();
    expect(sessionDialog()).not.toBeNull();
  });

  it('opens a dialog of its own after the overlay closed', async () => {
    const { overlay, instance } = realOverlay(kind);
    instance.show();
    vi.runAllTimers();
    instance.hide();
    vi.runAllTimers();

    await loseSession();

    expect(noticeInside(overlay)).toBeNull();
    expect(sessionDialog()).not.toBeNull();
  });

  it('does not follow an opening that the page cancelled', async () => {
    const { overlay, instance } = realOverlay(kind);
    overlay.addEventListener(`show.bs.${kind}`, (event) => event.preventDefault());
    instance.show();

    await loseSession();

    expect(noticeInside(overlay)).toBeNull();
    expect(sessionDialog()).not.toBeNull();
  });

  it('keeps following an overlay whose closing the page cancelled', async () => {
    const { overlay, instance } = realOverlay(kind);
    instance.show();
    vi.runAllTimers();
    overlay.addEventListener(`hide.bs.${kind}`, (event) => event.preventDefault());
    instance.hide();

    await loseSession();

    expect(sessionDialog()).toBeNull();
    expect(noticeInside(overlay)).not.toBeNull();
  });

  it('still chooses the overlay that opened last after the page cancelled its closing', async () => {
    // A que abriu por último vem primeiro no documento: só a ordem de abertura as distingue.
    const first = realOverlay(kind);
    first.instance.show();
    vi.runAllTimers();
    const second = realOverlay(kind);
    document.body.prepend(second.overlay);
    second.instance.show();
    vi.runAllTimers();
    second.overlay.addEventListener(`hide.bs.${kind}`, (event) => event.preventDefault());
    second.instance.hide();

    await loseSession();

    expect(noticeInside(second.overlay)).not.toBeNull();
    expect(noticeInside(first.overlay)).toBeNull();
  });

  it('forgets an overlay that was taken off the page without closing', async () => {
    const { overlay, instance } = realOverlay(kind);
    instance.show();
    vi.runAllTimers();
    overlay.remove();

    await loseSession();

    expect(sessionDialog()).not.toBeNull();
  });

  it('chooses the overlay that opened last', async () => {
    const first = realOverlay(kind);
    first.instance.show();
    vi.runAllTimers();
    const second = realOverlay(kind);
    second.instance.show();
    vi.runAllTimers();

    await loseSession();

    expect(noticeInside(first.overlay)).toBeNull();
    expect(noticeInside(second.overlay)).not.toBeNull();
  });

  it('does not take its own dialog for an overlay of the page', async () => {
    // O primeiro aviso é um diálogo; fechado pela pessoa, ele não pode ser para onde vai o próximo.
    await loseSession();
    sessionDialog().querySelector('.btn-close').click();
    vi.runAllTimers();

    await loseSession();

    expect(sessionDialog()).not.toBeNull();
    expect(document.querySelectorAll('.alert[role="alert"]')).toHaveLength(0);
  });
});

describe('stopping', () => {
  it('removes the dialog and stops reacting to the session', async () => {
    await loseSession();
    expect(document.body.style.overflow).toBe('hidden');

    watcher.stop();
    vi.runAllTimers();
    expect(dialog()).toBeNull();
    // Fechado como um diálogo é: o bloqueio de rolagem que ele pôs na página é liberado.
    expect(document.body.style.overflow).toBe('');

    await loseSession();
    expect(dialog()).toBeNull();
  });
});

describe('announce', () => {
  it('opens the same dialog without a request, once', () => {
    watcher.announce();
    watcher.announce();
    vi.runAllTimers();

    expect(document.querySelectorAll('.modal')).toHaveLength(1);
    expect(fetch).not.toHaveBeenCalled();
  });
});
