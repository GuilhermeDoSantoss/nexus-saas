/**
 * Estado de erro de uma página ou de uma região que não pôde ser carregada.
 *
 * Toda tela que carrega dados tem quatro estados (carregando, vazio, erro, conteúdo). Este é o
 * terceiro, igual em toda parte: o que aconteceu, o que a pessoa pode fazer, um jeito de tentar de
 * novo quando isso pode funcionar, e o código para o suporte quando a falha é das que o suporte
 * investigaria.
 *
 * - O texto vem de error-messages.js, escolhido pelo status e pelo código do erro. Nada do que o
 *   servidor escreveu é mostrado.
 * - Anunciado na hora à tecnologia assistiva (`role="alert"`): o conteúdo que a pessoa esperava não
 *   vem. A exceção é uma sessão que terminou em uma página que acompanha a sessão
 *   (session-recovery.js): a página já está anunciando, e a mesma notícia lida duas vezes é ruído.
 *   O estado é desenhado mesmo assim, para a região não ficar vazia.
 * - "Tentar novamente" só aparece quando tentar pode funcionar sem sair da página: a falha pode
 *   terminar sozinha (falta de conexão, servidor ocupado), ou foi a sessão que terminou, e ela
 *   volta quando a pessoa entra de novo. Depois de uma recusa, tentar de novo só repetiria a
 *   recusa.
 */
import { CircleAlert, RefreshCw } from 'lucide';
import { describeError } from '../api/error-messages.js';
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * O botão que carrega de novo o que não pôde ser lido, igual onde quer que seja oferecido.
 *
 * @param {() => void} onRetry carrega de novo
 * @returns {HTMLElement}
 */
export function retryButton(onRetry) {
  const retry = el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
    icon(RefreshCw),
    el('span', { text: 'Tentar novamente' }),
  ]);
  retry.addEventListener('click', onRetry);
  return retry;
}

/**
 * Monta o estado de erro de uma requisição que falhou.
 *
 * @param {unknown} error o que a requisição lançou
 * @param {object} [options]
 * @param {() => void} [options.onRetry] carrega de novo; o botão só é oferecido quando tentar de
 *   novo pode funcionar
 * @param {Record<string, { title: string, message: string }>} [options.messages] os textos da
 *   própria tela, por código de erro
 * @param {import('../api/error-messages.js').ErrorText | null} [options.unknownOutcome] o texto da
 *   tela para uma alteração sem veredito (error-messages.js)
 * @param {1 | 2 | 3} [options.headingLevel] nível do título na estrutura da página: 1 quando o erro
 *   é tudo o que ela mostra, 2 ou 3 dentro de uma seção; 2 por padrão
 * @param {Array<Node>} [options.actions] outras saídas, mostradas ao lado do botão de tentar de
 *   novo
 * @returns {HTMLElement} o estado, pronto para substituir o conteúdo da região
 */
export function errorState(
  error,
  { onRetry, messages, unknownOutcome = null, headingLevel = 2, actions = [] } = {},
) {
  const description = describeError(error, { messages, unknownOutcome });

  const buttons = [...actions];
  if (onRetry && description.retryable) {
    buttons.unshift(retryButton(onRetry));
  }

  // Não é anunciado pela segunda vez quando a página já está dizendo que a sessão terminou.
  const attrs = isAnnouncedSessionLoss(error) ? {} : { role: 'alert' };

  return el('div', { className: 'nx-error-state' }, [
    el('div', { className: 'alert alert-danger nx-alert', attrs }, [
      icon(CircleAlert, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el(`h${headingLevel}`, { className: 'alert-heading', text: description.title }),
        el('p', { text: description.message }),
        description.supportCode &&
          el('p', { className: 'small' }, [
            'Código de suporte: ',
            // Escrito como texto: o identificador vem da resposta.
            el('span', { className: 'nx-code', text: description.supportCode }),
          ]),
      ]),
    ]),
    buttons.length > 0 && el('div', { className: 'nx-error-state__actions' }, buttons),
  ]);
}
