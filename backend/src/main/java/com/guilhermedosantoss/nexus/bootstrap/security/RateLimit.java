package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.util.Objects;

/**
 * Um limite de frequência (SEC-02, ADR-019): quem chama pode enviar {@code burst} requisições de
 * uma vez e, depois disso, {@code requests} requisições a cada {@code per}, em média.
 *
 * <p>É expresso como ritmo sustentado mais rajada porque é nisso que os dois tipos de tráfego
 * legítimo diferem: uma página que carrega dispara várias requisições juntas e depois a pessoa lê;
 * um job de integração envia um fluxo constante. Os valores e a justificativa deles estão em {@code
 * application.yaml} e em {@code docs/security/RATE_LIMITING.md}.
 *
 * @param burst requisições aceitas em sequência de quem estava parado; no mínimo uma
 * @param requests requisições aceitas a cada {@code per} depois de gasta a rajada; no mínimo uma
 * @param per período do ritmo sustentado; positivo
 */
record RateLimit(int burst, int requests, Duration per) {

  RateLimit {
    Objects.requireNonNull(per, "per");
    if (burst < 1 || requests < 1) {
      throw new IllegalArgumentException("burst and requests must be at least 1");
    }
    if (per.isNegative() || per.isZero()) {
      throw new IllegalArgumentException("per must be positive");
    }
  }

  /** Ritmo sustentado em fichas por nanossegundo, a unidade em que {@link TokenBucket} trabalha. */
  double tokensPerNanosecond() {
    return requests / (double) per.toNanos();
  }
}
