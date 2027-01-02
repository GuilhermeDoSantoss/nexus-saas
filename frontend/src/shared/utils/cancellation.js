/**
 * Cancelamento de um trabalho cuja resposta ninguém mais quer.
 *
 * Uma tela inicia uma requisição e, antes de a resposta chegar, a pessoa digita outra busca, pede
 * outra página ou sai da organização. A primeira resposta não pode ser desenhada: ela responde a
 * uma pergunta que ninguém mais faz e, desenhada tarde, cobriria a certa. As funções daqui tornam
 * essa regra mecânica, em vez de algo que cada tela precise lembrar.
 *
 * Um trabalho cancelado termina lançando o motivo do `AbortSignal` dele, por padrão um
 * `AbortError`. Isso não é uma falha a informar: quem chama testa com {@link isCancellation} e
 * simplesmente para.
 */

/**
 * Diz se um valor lançado é um cancelamento, e não uma falha.
 *
 * Reconhecido pelo nome, e não por `instanceof`: o erro de um sinal abortado pode ser criado em
 * outro contexto (um frame, ou o ambiente por baixo dos testes), onde `DOMException` é outro
 * construtor.
 *
 * @param {unknown} cause o que uma requisição ou tarefa cancelada lançou
 * @returns {boolean} true para um `AbortError`
 */
export function isCancellation(cause) {
  return (
    typeof cause === 'object' &&
    cause !== null &&
    /** @type {{ name?: unknown }} */ (cause).name === 'AbortError'
  );
}

/**
 * O erro com que uma tarefa cancelada termina.
 *
 * @param {string} message por que o trabalho foi cancelado; para quem depura, nunca exibido
 * @returns {DOMException} um `AbortError`
 */
export function cancellation(message) {
  return new DOMException(message, 'AbortError');
}

/**
 * Um controlador que aborta assim que qualquer um dos sinais dados aborta, com o motivo desse
 * sinal.
 *
 * Escrito à mão, em vez de `AbortSignal.any`, porque esse método é mais novo do que os navegadores
 * que o build atende. Os listeners em todas as origens são removidos assim que uma delas aborta,
 * então um sinal de vida longa (o de um escopo de organização) não acumula um listener por
 * requisição; quem termina normalmente chama `release()` pelo mesmo motivo.
 *
 * @param {Array<AbortSignal | null | undefined>} signals os sinais a acompanhar; os ausentes são
 *   ignorados
 * @returns {{ signal: AbortSignal, release: () => void }} o sinal combinado, e uma função que para
 *   de acompanhar as origens quando o trabalho termina
 */
export function anySignal(signals) {
  const controller = new AbortController();
  const detach = new AbortController();
  for (const source of signals) {
    if (!source) {
      continue;
    }
    if (source.aborted) {
      controller.abort(source.reason);
      detach.abort();
      break;
    }
    source.addEventListener(
      'abort',
      () => {
        controller.abort(source.reason);
        // O primeiro a abortar decide; as outras origens deixam de ser acompanhadas.
        detach.abort();
      },
      { signal: detach.signal },
    );
  }
  return { signal: controller.signal, release: () => detach.abort() };
}

/**
 * Espera um trabalho que várias partes dividem, sem deixar uma delas cancelá-lo para as outras.
 *
 * Quem não quer mais a resposta para de esperar; o trabalho continua para quem ainda a quer.
 *
 * @template T
 * @param {Promise<T>} work o trabalho que se espera
 * @param {AbortSignal} [signal] encerra esta espera, e só ela, quando abortado
 * @returns {Promise<T>} o que o trabalho devolveu, ou uma rejeição com o motivo do sinal
 */
export async function unlessAborted(work, signal) {
  if (!signal) {
    return work;
  }
  signal.throwIfAborted();
  /** @type {() => void} */
  let stop = () => {};
  const aborted = new Promise((_resolve, reject) => {
    stop = () => reject(signal.reason);
    signal.addEventListener('abort', stop, { once: true });
  });
  try {
    return await Promise.race([work, aborted]);
  } finally {
    signal.removeEventListener('abort', stop);
  }
}

/**
 * Roda tarefas das quais só a mais recente importa.
 *
 * Cada chamada a `run` cancela a tarefa iniciada pela anterior e garante que a mais antiga nunca
 * entregue um resultado, mesmo quando a resposta já tinha chegado e só esperava ser entregue. Usado
 * onde uma pergunta mais nova substitui outra: campos de busca, filtros e trocas de página de uma
 * lista.
 *
 * @returns {{
 *   run: <T>(task: (signal: AbortSignal) => Promise<T>) => Promise<T>,
 *   cancel: () => void,
 * }} `run` termina com o resultado da tarefa, ou lança um cancelamento quando uma tarefa mais nova
 *   a substituiu; `cancel` cancela a tarefa em andamento sem iniciar outra
 */
export function createLatestOnly() {
  /** @type {AbortController | null} */
  let current = null;

  function cancel() {
    current?.abort(cancellation('A newer request replaced this one'));
    current = null;
  }

  async function run(task) {
    cancel();
    const controller = new AbortController();
    current = controller;
    // Encerra a espera assim que a tarefa é substituída, mesmo quando ela ignora o próprio sinal.
    const replaced = new Promise((_resolve, reject) => {
      controller.signal.addEventListener('abort', () => reject(controller.signal.reason), {
        once: true,
      });
    });
    try {
      const result = await Promise.race([task(controller.signal), replaced]);
      // A tarefa pode ter terminado logo antes de ser substituída: uma tarefa substituída não tem
      // resultado a dar.
      controller.signal.throwIfAborted();
      return result;
    } catch (cause) {
      // Uma tarefa substituída que falhou por outro motivo ainda é uma tarefa substituída.
      if (controller.signal.aborted) {
        throw controller.signal.reason;
      }
      throw cause;
    } finally {
      if (current === controller) {
        current = null;
      }
    }
  }

  return { run, cancel };
}
