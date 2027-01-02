package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Quanto pode viver uma sessão autenticada do navegador ({@code IAM-06}).
 *
 * <p>São dois limites independentes. O de inatividade encerra uma sessão que ninguém usa, e toda
 * requisição o renova. O absoluto encerra uma sessão um tempo fixo depois da entrada, por mais
 * ativa que esteja, para a atividade não manter viva para sempre uma sessão roubada ou esquecida;
 * nada o renova. Um limite é atingido no instante exato: uma requisição feita em {@code início +
 * limite} já é recusada.
 *
 * <p>Estes limites valem só para a sessão da própria aplicação. Eles não encerram a sessão única do
 * provedor de identidade e não têm relação com a duração dos tokens que ele emitiu na entrada (a
 * superfície do navegador nunca os apresenta de novo).
 *
 * @param idle quanto tempo uma sessão pode ficar sem requisição
 * @param absolute quanto tempo uma sessão pode existir depois da entrada; no mínimo {@code idle}
 */
record BrowserSessionLifetime(Duration idle, Duration absolute) {

  BrowserSessionLifetime {
    Objects.requireNonNull(idle, "idle");
    Objects.requireNonNull(absolute, "absolute");
    if (idle.isNegative() || idle.isZero()) {
      throw new IllegalArgumentException("The idle session limit must be positive");
    }
    if (absolute.compareTo(idle) < 0) {
      throw new IllegalArgumentException(
          "The absolute session limit cannot be shorter than the idle limit");
    }
  }

  /**
   * Recusa um tempo de sessão do contêiner menor do que o limite absoluto. O contêiner descarta uma
   * sessão quando o tempo dele passa sem requisição. Se isso viesse antes dos limites desta classe,
   * a requisição seguinte não teria sessão nenhuma, responderia {@code
   * auth.authentication_required} em vez de {@code auth.session_expired} e deixaria o cookie velho
   * no navegador. Com o contêiner guardando toda sessão ao menos até o limite absoluto, quem a
   * encerra é sempre a cadeia do navegador.
   *
   * @throws IllegalStateException se {@code containerTimeout} for menor do que {@link #absolute()}
   */
  void requireContainerTimeoutCovers(Duration containerTimeout) {
    Objects.requireNonNull(containerTimeout, "containerTimeout");
    if (containerTimeout.compareTo(absolute) < 0) {
      throw new IllegalStateException(
          "The container session timeout must be at least the absolute session limit");
    }
  }

  /**
   * Se uma sessão autenticada em {@code start} e usada pela última vez em {@code lastUsed} acabou
   * em {@code now}.
   */
  boolean isOver(Instant start, Instant lastUsed, Instant now) {
    return !now.isBefore(start.plus(absolute)) || !now.isBefore(lastUsed.plus(idle));
  }
}
