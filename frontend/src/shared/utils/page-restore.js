/**
 * Páginas que mostram dados de uma sessão não podem voltar do histórico do navegador como estavam.
 *
 * Ao voltar ou avançar, um navegador pode restaurar uma página do cache dele de histórico: o
 * documento reaparece exatamente como foi deixado, com os scripts congelados, e nenhuma requisição
 * é feita. Para uma página que exige sessão, isso significa mostrar os dados de uma sessão que pode
 * ter terminado desde então (a pessoa saiu e apertou Voltar), com os controles ainda no estado que
 * tinham quando a página foi deixada. A página não consegue descobrir sozinha, porque nada roda de
 * novo e nada é buscado.
 *
 * O evento `pageshow` é o que roda, com `persisted` verdadeiro em uma página restaurada. A página
 * então é carregada de novo, e pergunta a sessão ao backend como em qualquer primeira visita, e
 * fica escondida nesse meio-tempo para o conteúdo velho nem chegar a piscar na tela.
 */

/**
 * Recarrega a página sempre que o navegador a restaura do cache de histórico.
 *
 * Chame uma vez, a partir do script de toda página que desenha dados da sessão.
 *
 * @param {object} [options]
 * @param {() => void} [options.reload] carrega a página de novo; substituível para a regra poder
 *   ser testada
 * @returns {void}
 */
export function reloadWhenRestoredFromHistory({ reload = () => window.location.reload() } = {}) {
  window.addEventListener('pageshow', (event) => {
    if (event.persisted) {
      document.documentElement.hidden = true;
      reload();
    }
  });
}
