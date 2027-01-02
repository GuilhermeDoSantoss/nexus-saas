/**
 * O estado de ocupado de um botão cuja ação é uma requisição em andamento.
 *
 * Impede o envio em dobro: enquanto está ocupado, o botão fica desabilitado, e um segundo clique ou
 * um segundo Enter não pode enviar a mesma mudança duas vezes. Quem chama o liga antes da
 * requisição e o desliga quando ela termina, e por isso uma requisição que falha nunca deixa o
 * botão travado. Quem sai da página quando dá certo (o encerramento da sessão) só o desliga na
 * falha: o botão fica ocupado até o navegador ir embora.
 */

/**
 * Botões que tinham o foco quando ficaram ocupados.
 *
 * Um navegador tira o foco de um controle que é desabilitado e o deixa no documento, sem um evento
 * (medido no Chromium). Para quem usa o teclado, isso é perder o lugar: o próximo Tab começa no
 * topo da página.
 *
 * @type {WeakSet<HTMLButtonElement>}
 */
const focusedWhenBusy = new WeakSet();

/**
 * Marca um botão como ocupado ou livre.
 *
 * `aria-busy` diz à tecnologia assistiva que o controle está trabalhando; `disabled` é o que de
 * fato bloqueia o segundo acionamento; a classe desenha o indicador de progresso sobre o texto, que
 * mantém o lugar para o botão não mudar de largura.
 *
 * Um botão que tinha o foco o recebe de volta quando é liberado, a menos que o foco tenha ido para
 * outro lugar nesse meio-tempo: uma pessoa que seguiu adiante, ou um componente que o tomou de
 * propósito (o primeiro campo com erro, um diálogo), fica com ele.
 *
 * @param {HTMLButtonElement} button o botão que iniciou a ação
 * @param {boolean} busy true enquanto a requisição está em andamento
 * @returns {void}
 */
export function setButtonBusy(button, busy) {
  if (busy && document.activeElement === button) {
    focusedWhenBusy.add(button);
  }
  button.disabled = busy;
  button.classList.toggle('nx-btn--loading', busy);
  if (busy) {
    button.setAttribute('aria-busy', 'true');
    return;
  }
  button.removeAttribute('aria-busy');
  const focused = document.activeElement;
  if (focusedWhenBusy.delete(button) && (focused === null || focused === document.body)) {
    button.focus();
  }
}

/**
 * Impede que um botão cuja ação terminou seja usado de novo até aquilo a que ele pertence ser
 * redesenhado.
 *
 * O botão de um item de uma lista sobrevive à própria ação: o item continua na tela, como estava,
 * até a lista ser lida de novo. Usado mais uma vez nesse momento, ele pediria o que acabou de ser
 * feito.
 *
 * Ele parece ocupado e não fica desabilitado, de propósito. A pessoa mantém o foco nele, e assim a
 * lista que o redesenha encontra o foco dentro dela e o mantém ali (paged-list.js); um botão
 * desabilitado o teria perdido. O acionamento é ignorado por quem confere `aria-busy`, como faz o
 * runWhileBusy.
 *
 * @param {HTMLButtonElement} button o botão cuja ação deu certo
 * @param {Promise<unknown>} redrawn termina quando o item foi desenhado de novo, ou não pôde ser
 * @returns {Promise<void>}
 */
export async function holdUntilRedrawn(button, redrawn) {
  button.setAttribute('aria-busy', 'true');
  button.classList.add('nx-btn--loading');
  try {
    await redrawn;
  } finally {
    button.removeAttribute('aria-busy');
    button.classList.remove('nx-btn--loading');
  }
}

/**
 * Roda a ação de um botão uma vez, não importa quantas vezes ele seja acionado nesse meio-tempo.
 *
 * O botão fica ocupado do acionamento até a ação terminar e é liberado em todo desfecho. Um
 * acionamento que chega enquanto a ação roda não faz nada: a conferência é no estado do próprio
 * botão, e por isso também vale para um segundo evento disparado antes de o navegador pintar o
 * estado desabilitado. Para um formulário, use bindForm (form.js), que aplica a mesma regra ao
 * Enter.
 *
 * @template T
 * @param {HTMLButtonElement} button o botão acionado
 * @param {() => Promise<T>} action a requisição, ou o que quer que o botão inicie
 * @returns {Promise<T | undefined>} o que a ação devolveu, ou undefined para um acionamento
 *   ignorado porque a ação já estava rodando
 */
export async function runWhileBusy(button, action) {
  if (button.getAttribute('aria-busy') === 'true') {
    return undefined;
  }
  setButtonBusy(button, true);
  try {
    return await action();
  } finally {
    setButtonBusy(button, false);
  }
}
