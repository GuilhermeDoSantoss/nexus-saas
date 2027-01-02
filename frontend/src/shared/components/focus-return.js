/**
 * Para onde vai o foco do teclado quando um diálogo fecha.
 *
 * Ele volta ao controle que abriu o diálogo, para a pessoa continuar de onde estava. Esse controle
 * nem sempre está lá: enquanto o diálogo estava aberto, uma leitura da página pode tê-lo removido,
 * escondido ou desabilitado (alguém arquivou o projeto cuja pergunta "Arquivar" estava na tela). O
 * navegador então deixaria o foco no documento, e quem usa teclado ou leitor de tela recomeçaria do
 * topo sem ser avisado.
 */

/**
 * Devolve o foco ao controle que abriu um diálogo, ou ao conteúdo principal da página quando esse
 * controle não pode mais recebê-lo.
 *
 * @param {Element | null} opener o que tinha o foco quando o diálogo foi aberto
 * @returns {void}
 */
export function returnFocus(opener) {
  if (opener instanceof HTMLElement && opener.isConnected) {
    opener.focus();
  }
  // Perguntado ao documento, e não presumido: um controle que está na página mas escondido ou
  // desabilitado não aceita o foco, e a chamada acima não faz nada.
  if (document.activeElement !== opener) {
    // Toda página tem o conteúdo principal como destino de foco (o link de pular também o usa).
    document.querySelector('main')?.focus({ preventScroll: true });
  }
}
