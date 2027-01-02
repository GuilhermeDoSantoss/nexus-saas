package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import java.util.List;
import java.util.Objects;

/** Implementação padrão de {@link FindDuePaymentsUseCase}, sobre a consulta restrita da fila. */
public final class DefaultFindDuePaymentsUseCase implements FindDuePaymentsUseCase {

  /**
   * Quantos pagamentos uma rodada trata. Eles são perguntados um depois do outro, e o que foi
   * achado no começo de uma rodada longa estaria velho no fim dela. O que sobra continua na hora na
   * próxima, poucos segundos depois.
   */
  static final int ROUND = 20;

  private final PaymentCheckQueue checks;

  public DefaultFindDuePaymentsUseCase(PaymentCheckQueue checks) {
    this.checks = Objects.requireNonNull(checks, "checks");
  }

  @Override
  public List<DuePayment> execute() {
    return checks.due(ROUND);
  }
}
