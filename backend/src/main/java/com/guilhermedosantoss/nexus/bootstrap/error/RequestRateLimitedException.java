package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;
import java.time.Duration;
import java.util.Objects;

/**
 * Quem chama esgotou um dos seus limites de frequência (SEC-02, ADR-019). Responde-se {@code 429
 * request.rate_limited}, com {@code Retry-After}.
 *
 * <p>Nem o limite nem a chave esgotada são publicados: quem chama só descobre quanto esperar, que é
 * tudo de que um cliente bem-comportado precisa e nada que um atacante possa usar para mapear os
 * limites de cada rota. A mensagem é fixa.
 */
public final class RequestRateLimitedException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  /** Segundos inteiros de espera, como {@code Retry-After} os leva (RFC 9110, seção 10.2.3). */
  private final long retryAfterSeconds;

  /**
   * Cria a exceção.
   *
   * @param wait tempo até o limite esgotado voltar a aceitar uma requisição; é arredondado para
   *     cima, em segundos inteiros, e nunca fica abaixo de um, então o cliente que espera
   *     exatamente isso é aceito
   */
  public RequestRateLimitedException(Duration wait) {
    super("Request rate limited", null, false, false);
    Objects.requireNonNull(wait, "wait");
    long seconds = wait.toSeconds() + (wait.toNanosPart() > 0 ? 1 : 0);
    this.retryAfterSeconds = Math.max(1L, seconds);
  }

  long retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
