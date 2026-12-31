/**
 * O que uma tela faz quando não sabe se uma alteração foi gravada.
 *
 * Uma requisição que altera algo pode ser confirmada no servidor e a resposta se perder no caminho
 * (`ApiError.outcomeUnknown`, em problem.js). Nenhuma tela pode então dizer que nada mudou, nem
 * enviar o pedido outra vez por conta própria. O que resta é perguntar ao servidor como as coisas
 * estão agora: uma leitura, que pode ser repetida à vontade porque não altera nada.
 *
 * Aqui ficam as duas partes comuns a todas as telas: reconhecer o caso e ler com prazo. O que ler,
 * e o que a leitura prova, é de cada operação.
 */
import { ApiError } from './problem.js';

/**
 * Quanto se espera pela leitura do estado real. Bem menos que os 30 segundos de uma requisição
 * comum (http-client.js): a pessoa já esperou pela alteração, com a tela presa, e uma leitura que
 * demora mais do que isto não vai esclarecer nada.
 */
export const STATE_READING_LIMIT_MS = 10_000;

/**
 * Se um erro é de uma alteração que pode ter sido gravada ou não.
 *
 * @param {unknown} error o que uma chamada da API lançou
 * @returns {error is ApiError}
 */
export function isOutcomeUnknown(error) {
  return error instanceof ApiError && error.outcomeUnknown;
}

/**
 * Lê o estado real, com prazo próprio.
 *
 * O prazo vencido rejeita com um `TimeoutError`, e não com o `AbortError` de um cancelamento
 * (cancellation.js): quem chama precisa distinguir "não deu para ler" de "a página desistiu".
 *
 * @template T
 * @param {(signal: AbortSignal) => Promise<T>} read a leitura; recebe o sinal que a interrompe
 * @returns {Promise<T>} o que a leitura resolveu
 * @throws {unknown} o que a leitura lançou, ou um `TimeoutError` quando o prazo venceu
 */
export async function readRealState(read) {
  const limit = new AbortController();
  const timer = setTimeout(
    () => limit.abort(new DOMException('The state took too long to be read', 'TimeoutError')),
    STATE_READING_LIMIT_MS,
  );
  try {
    return await read(limit.signal);
  } finally {
    clearTimeout(timer);
  }
}
