/**
 * Chaves de idempotência: uma por intenção da pessoa, e não uma por requisição.
 *
 * Uma criação que a API protege com `Idempotency-Key` (uma organização, um pagamento) é feita uma
 * vez, não importa quantas vezes a mesma requisição chegue. É a chave que faz duas requisições
 * serem "a mesma": a pessoa aperta o botão, a resposta se perde no caminho, ela aperta de novo, e a
 * segunda precisa levar a chave da primeira, ou a API criaria uma segunda organização.
 *
 * Por isso a chave pertence ao que a pessoa pediu, e vive enquanto isso durar:
 *
 *   mesmo conteúdo, de novo   mesma chave: a API responde o que respondeu na primeira vez;
 *   conteúdo editado          chave nova: é outro pedido, e a API recusa uma chave conhecida com
 *                             outro corpo (`409 provisioning.idempotency_key_reused`);
 *   confirmado                a intenção acabou; o próximo envio começa uma nova.
 *
 * As chaves ficam só na memória. Uma recarga da página esquece a intenção, que é a direção segura:
 * uma chave esquecida pode, no pior caso, criar algo duas vezes depois de a pessoa pedir duas
 * vezes, e uma guardada no armazenamento poderia engolir em silêncio um pedido que ela queria mesmo
 * repetir.
 */

/** Dezesseis bytes aleatórios como texto: 32 caracteres, dentro dos 16 a 128 que a API aceita. */
const KEY_BYTES = 16;

/**
 * Uma chave nova, imprevisível e, para fins práticos, única.
 *
 * `crypto.getRandomValues` é usado em vez de `crypto.randomUUID` porque este só existe em contextos
 * seguros, e a interface também precisa rodar por HTTP simples em um ambiente local.
 *
 * @returns {string} 32 caracteres hexadecimais
 */
export function newIdempotencyKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(KEY_BYTES));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

/**
 * Acompanha uma intenção da pessoa pelas requisições que a levam.
 *
 * @returns {{ keyFor: (body: unknown) => string, complete: () => void }} `keyFor` dá a chave a
 *   enviar com `body`: a mesma enquanto o corpo for o mesmo, uma nova quando ele mudou. `complete`
 *   encerra a intenção depois que a API a confirmou, para que enviar o mesmo conteúdo mais tarde
 *   seja um pedido novo, e não uma repetição.
 */
export function createIdempotentIntent() {
  /** @type {string | null} */
  let key = null;
  /** @type {string | null} */
  let sentBody = null;

  return {
    keyFor(body) {
      // Comparado como o texto que vai pela rede: o que precisa coincidir é o que a API vê.
      const serialized = JSON.stringify(body);
      if (key === null || serialized !== sentBody) {
        key = newIdempotencyKey();
        sentBody = serialized;
      }
      return key;
    },
    complete() {
      key = null;
      sentBody = null;
    },
  };
}
