package com.guilhermedosantoss.nexus.testsupport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Um relógio que os testes movem à mão, para os limites de tempo serem exercitados na fronteira
 * exata, sem espera ({@code IAM-06}).
 *
 * <p>Ele segue o relógio real até um teste movê-lo, e volta a segui-lo em {@link #reset()}. O teste
 * que o move tem de restaurá-lo (num {@code finally} ou num {@code @AfterEach}), porque o contexto
 * dos testes de integração, e portanto este relógio, é dividido por todas as classes de teste de
 * integração. Sempre em UTC: decisão nenhuma pode depender do fuso da máquina.
 */
public final class MutableClock extends Clock {

  private final AtomicReference<Duration> offset = new AtomicReference<>(Duration.ZERO);

  /** Adianta o relógio em {@code amount}, somado aos movimentos anteriores. */
  public void advance(Duration amount) {
    offset.accumulateAndGet(amount, Duration::plus);
  }

  /** De volta à hora real. */
  public void reset() {
    offset.set(Duration.ZERO);
  }

  @Override
  public Instant instant() {
    return Instant.now().plus(offset.get());
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    throw new UnsupportedOperationException("The test clock is always UTC");
  }
}
