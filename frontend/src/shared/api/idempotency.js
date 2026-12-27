/**
 * Idempotency keys: one key per intent of the person, not one per request.
 *
 * A creation that the API protects with `Idempotency-Key` (an organization, later a payment) is
 * carried out once however many times the same request arrives. The key is what makes two
 * requests "the same": the person presses the button, the answer is lost on the way, they press
 * again, and the second request must carry the key of the first, or the API would create a second
 * organization.
 *
 * The key therefore belongs to what the person asked for, and lives as long as that does:
 *
 *   same content, sent again   same key: the API answers what it answered the first time;
 *   content edited             new key: it is another request, and the API refuses a known key
 *                              with another body (`409 provisioning.idempotency_key_reused`);
 *   confirmed                  the intent is over; the next submission starts a new one.
 *
 * Keys are kept in memory only. A page reload forgets the intent, which is the safe direction:
 * a forgotten key can at worst create something twice after the person asked twice, while a key
 * kept in storage could silently swallow a request they really meant to repeat.
 */

/** Sixteen random bytes as text: 32 characters, within the 16 to 128 the API accepts. */
const KEY_BYTES = 16;

/**
 * A new key, unpredictable and unique for practical purposes.
 *
 * `crypto.getRandomValues` is used instead of `crypto.randomUUID` because the latter only exists
 * in secure contexts, and the interface must also run over plain HTTP in a local environment.
 *
 * @returns {string} 32 hexadecimal characters
 */
export function newIdempotencyKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(KEY_BYTES));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

/**
 * Follows one intent of the person across the requests that carry it.
 *
 * @returns {{ keyFor: (body: unknown) => string, complete: () => void }} `keyFor` gives the key
 *   to send with `body`: the same key while the body is the same, a new one when it changed.
 *   `complete` ends the intent once the API confirmed it, so that submitting the same content
 *   again later is a new request and not a replay.
 */
export function createIdempotentIntent() {
  /** @type {string | null} */
  let key = null;
  /** @type {string | null} */
  let sentBody = null;

  return {
    keyFor(body) {
      // Compared as the text that goes on the wire: what the API sees is what must match.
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
