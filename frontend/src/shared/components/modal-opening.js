/**
 * Mantém o teclado fora da página que está atrás de um modal enquanto ele ainda abre.
 *
 * O Bootstrap só retém o foco dentro de um modal quando a transição de abertura termina (cerca de
 * 450 ms: o fundo, depois o diálogo). Até lá o fundo já mantém o mouse longe da página, e nada faz
 * o mesmo pelo teclado: o Tab percorre os controles atrás do diálogo, e um Enter em um deles abre
 * um segundo diálogo por cima do primeiro. Medido no Chromium, na página de um projeto: Enter em
 * "Adicionar participantes", Tab, Enter, e a pergunta "Sair do projeto?" estava na tela por cima do
 * primeiro diálogo. Dois diálogos ao mesmo tempo quebram a retenção de foco dos dois, e o segundo
 * pode ser uma pergunta destrutiva que ninguém quis fazer.
 *
 * Reter o Tab basta, e nada mais é retido. Os diálogos que uma pessoa abre (dialog.js,
 * confirm-dialog.js) tiram o foco do controle que os abriu, então durante a abertura nenhum
 * controle da página tem o foco, e o Tab é a única tecla que pode dá-lo a um. O aviso de uma sessão
 * que terminou (session-recovery.js) deixa o foco onde estava, porque volta para lá; uma tecla
 * naquele controle só pode enviar uma requisição que não encontra sessão, e isso não anuncia nada
 * novo. Os atalhos do navegador e da tecnologia assistiva ficam de fora de propósito.
 *
 * A retenção termina quando o modal é mostrado, que é quando começa a do próprio Bootstrap, e
 * também quando o modal some, e assim um modal fechado antes de terminar de abrir não deixa nenhum
 * ouvinte para trás.
 */

/**
 * Retém o Tab de agora até o modal estar na tela ou ter sumido.
 *
 * Precisa ser chamada antes do `show()` do modal, na mesma tarefa: uma tecla apertada entre os dois
 * passaria.
 *
 * @param {HTMLElement} modal o elemento de um modal do Bootstrap que está prestes a ser mostrado
 * @returns {void}
 */
export function holdTabWhileOpening(modal) {
  /** @param {KeyboardEvent} event */
  const hold = (event) => {
    if (event.key === 'Tab') {
      event.preventDefault();
    }
  };
  const release = () => document.removeEventListener('keydown', hold, true);

  // Fase de captura no documento: a retenção não pode ser desfeita por um tratador da página, e vê
  // a tecla onde quer que o foco esteja.
  document.addEventListener('keydown', hold, true);
  modal.addEventListener('shown.bs.modal', release, { once: true });
  modal.addEventListener('hidden.bs.modal', release, { once: true });
}
