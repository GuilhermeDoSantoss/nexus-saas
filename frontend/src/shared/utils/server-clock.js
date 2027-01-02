/**
 * A hora do servidor, para o que a tela conta até um instante que o servidor marcou.
 *
 * O relógio de um aparelho pode estar minutos adiantado ou atrasado. Comparar com ele a validade de
 * um Pix diria a alguém que o código expirou enquanto ele ainda pode ser pago, ou o contrário. Em
 * vez disso guarda-se a diferença entre os dois relógios, medida em uma resposta que traz a hora em
 * que foi escrita.
 *
 * A medida erra pelo tempo que a resposta levou para chegar, no máximo alguns segundos: serve para
 * uma contagem na tela, e nunca para decidir. Quem decide se um pagamento chegou a tempo é o
 * backend.
 */

/**
 * Cria o relógio.
 *
 * @param {unknown} serverInstant a hora do servidor, como a API a enviou (ISO 8601)
 * @param {number} [receivedAt] a hora deste aparelho quando a resposta chegou, em milissegundos; a
 *   atual por padrão
 * @returns {{ now: () => Date }} `now` é a hora do servidor neste momento; com uma hora ilegível, é
 *   a do aparelho, que é o que se tem
 */
export function createServerClock(serverInstant, receivedAt = Date.now()) {
  const answered = typeof serverInstant === 'string' ? Date.parse(serverInstant) : Number.NaN;
  const skew = Number.isNaN(answered) ? 0 : answered - receivedAt;
  return { now: () => new Date(Date.now() + skew) };
}
