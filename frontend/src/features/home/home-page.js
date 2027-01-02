/**
 * O início de uma pessoa conectada (`/home`): a página em que um login chega, e para onde leva o
 * link da marca em toda página interna.
 *
 * O backend sempre manda um login bem-sucedido para este endereço fixo: ele não segue nenhum
 * destino que uma requisição possa fornecer, e assim um login nunca vira um redirecionamento para
 * outro lugar. Esta página então põe a pessoa onde está o trabalho dela (start-destination.js): o
 * formulário de criação para quem não tem organização, a organização de quem tem exatamente uma, a
 * lista nos demais casos.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations`, pelo início comum das
 * páginas internas (app-page.js). Estados:
 *
 *   carregando  o esqueleto que já está no documento, até as duas respostas chegarem;
 *   sem sessão  o navegador vai para a página de entrada, que diz isso quando a sessão terminou;
 *   com sessão  o navegador segue para a primeira página, que toma o lugar desta no histórico para
 *               o botão de voltar não cair em uma página que logo sai de novo;
 *   erro        o estado de erro compartilhado, com o menu da conta ainda disponível.
 *
 * Ela não mostra dados próprios e não decide nada sobre acesso.
 */
import { openAppPage } from '../../shared/components/app-page.js';
import { startDestination } from './start-destination.js';

const content = /** @type {HTMLElement} */ (document.getElementById('home-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

const page = await openAppPage({ header, content });
if (page) {
  window.location.replace(startDestination(page.organizations));
}
