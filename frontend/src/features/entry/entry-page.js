/**
 * Página de entrada (`/`): adapta as chamadas à ação à sessão de quem visita e dá movimento aos
 * blocos que entram na tela.
 *
 * Depende só de `GET /app/api/v1/session`, e só a chama em um navegador que já usou a aplicação. A
 * página é completa sem este script; o que ele acrescenta é:
 *
 *   sem sessão (padrão)  "Entrar" inicia o login no backend;
 *   com sessão           os mesmos botões viram "Ir para o início";
 *   sessão encerrada     um aviso explica por que a pessoa voltou para cá (`?session=expired`).
 *
 * Uma falha ao ler a sessão não é mostrada: esta é uma página pública, e "Entrar" continua
 * funcionando. Nada aqui decide acesso; a página de início e a API conferem a sessão de novo.
 */
import { CircleAlert } from 'lucide';
import { icon } from '../../shared/components/icon.js';
import { readCsrfToken } from '../../shared/api/csrf.js';
import { HOME_PATH, readSession } from '../../shared/api/session-api.js';
import { el, render } from '../../shared/utils/dom.js';

/**
 * O valor do parâmetro `session` que a página de início usa quando manda uma sessão encerrada de
 * volta para cá. O parâmetro só é comparado com esta constante; ele nunca é escrito na página, e
 * por isso não pode trazer marcação nem escolher um destino.
 */
const EXPIRED = 'expired';

/** Diz a quem foi mandado de volta de uma página interna por que isso aconteceu. */
function showSessionNotice() {
  const notice = document.getElementById('entry-notice');
  if (!notice || new URLSearchParams(window.location.search).get('session') !== EXPIRED) {
    return;
  }
  render(
    notice,
    el('div', { className: 'alert alert-info nx-alert', attrs: { role: 'status' } }, [
      icon(CircleAlert, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el('p', { text: 'Sua sessão terminou. Entre novamente para continuar de onde parou.' }),
      ]),
    ]),
  );
}

/**
 * Aponta os botões de entrar para a página de início quando quem visita já tem uma sessão.
 *
 * A sessão só é perguntada quando o navegador tem o cookie de CSRF, que o backend emite na primeira
 * resposta da API do navegador: a ausência dele quer dizer que este navegador não usou a aplicação,
 * e então não há sessão a encontrar. Por isso um primeiro visitante não causa nenhuma requisição à
 * API, o que mantém a página pública fora da cota de requisições anônimas e o console sem um `401`
 * esperado. O cookie é uma pista para poupar uma requisição, nunca a prova de uma sessão: com ele
 * presente, quem responde ainda é o backend.
 */
async function reflectSession() {
  if (readCsrfToken() === null) {
    return;
  }
  let state;
  try {
    state = await readSession();
  } catch {
    return;
  }
  if (!state.signedIn) {
    return;
  }
  for (const action of document.querySelectorAll('[data-nx-session-action]')) {
    action.setAttribute('href', HOME_PATH);
    const label = action.querySelector('[data-nx-session-label]') ?? action;
    label.textContent = 'Ir para o início';
  }
}

/**
 * Faz cada bloco marcado com `data-nx-reveal` subir um pouco ao entrar na tela pela primeira vez.
 *
 * Nada começa escondido: sem este script, ou em um navegador sem `IntersectionObserver`, os blocos só
 * aparecem parados. Os que já estão na tela quando a página abre ficam como estão, porque um bloco
 * que a pessoa já vê não deve pular. O movimento some para quem pediu menos ao sistema (motion.css).
 */
function revealOnScroll() {
  if (!('IntersectionObserver' in window)) {
    return;
  }
  const settled = new Set();
  const observer = new IntersectionObserver((entries) => {
    for (const { target, isIntersecting } of entries) {
      const first = !settled.has(target);
      settled.add(target);
      if (isIntersecting) {
        observer.unobserve(target);
        // A primeira resposta do observador descreve a página como ela abriu.
        target.classList.toggle('nx-entry__revealed', !first);
      }
    }
  });
  for (const block of document.querySelectorAll('[data-nx-reveal]')) {
    observer.observe(block);
  }
}

showSessionNotice();
revealOnScroll();
await reflectSession();
