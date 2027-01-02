package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O tamanho de uma rodada da reconciliação (PAY-06). É uma regra, e não um detalhe: os pagamentos
 * são consultados um depois do outro, então ele limita quanto uma rodada dura com um provedor
 * lento, e o alerta de reconciliação parada conta com uma rodada terminar em até dez minutos.
 */
class DefaultFindDuePaymentsUseCaseTest {

  @Test
  void aRoundTreatsAtMostTwentyPayments() {
    List<DuePayment> due =
        List.of(new DuePayment(new TenantId(UUID.randomUUID()), PaymentId.generate()));
    PaymentCheckQueue queue =
        (PaymentCheckQueue)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {PaymentCheckQueue.class},
                (self, method, arguments) -> {
                  assertThat(method.getName()).isEqualTo("due");
                  assertThat(arguments).containsExactly(20);
                  return due;
                });

    assertThat(new DefaultFindDuePaymentsUseCase(queue).execute()).isEqualTo(due);
  }
}
