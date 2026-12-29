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
 * The size of a round of the reconciliation (PAY-06). It is a rule, and not a detail: payments are
 * asked about one after the other, so it bounds how long a round lasts with a slow provider, and
 * the alert of a stopped reconciliation counts on a round ending within ten minutes.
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
