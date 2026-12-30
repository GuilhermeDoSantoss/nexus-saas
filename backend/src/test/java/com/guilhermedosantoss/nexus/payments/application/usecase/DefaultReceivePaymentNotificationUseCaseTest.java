package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultSystemTenantAccess;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Uma notificação do provedor (PAY-05) com dublês que registram o que fazem: como o pagamento é
 * encontrado, e que tudo o que vem depois é um motivo para perguntar, anotado em uma única
 * transação da organização dele.
 */
class DefaultReceivePaymentNotificationUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final PaymentId PAYMENT = PaymentId.generate();
  private static final ProviderReference CHARGE = new ProviderReference("ORDE_1");

  private final List<String> events = new ArrayList<>();
  private Optional<DuePayment> withTheCharge = Optional.empty();
  private Optional<DuePayment> withTheIdentifier = Optional.empty();
  private boolean thereIsRoom = true;

  private final ReceivePaymentNotificationUseCase receive =
      new DefaultReceivePaymentNotificationUseCase(
          PaymentProvider.PAGBANK,
          new RecordingCharges(),
          queueThatOnlyReopens(),
          new DefaultSystemTenantAccess(),
          new RecordingRunner());

  /** O que a mensagem diz sobre o pagamento nem chega a ser olhado. */
  @Test
  void thePaymentIsTheOneThatThePlatformAssociatedToTheCharge() {
    withTheCharge = Optional.of(new DuePayment(TENANT, PAYMENT));

    assertThat(receive.execute(naming(PaymentId.generate())))
        .isEqualTo(NotificationOutcome.RECORDED);

    assertThat(events)
        .containsExactly(
            "whose is ORDE_1 at PAGBANK",
            "begin",
            "announce ORDE_1 with at most 5 waiting",
            "reopen after PT15S",
            "commit");
  }

  /** A resposta da criação se perdeu, e a mensagem traz a cobrança de volta. */
  @Test
  void aChargeThatNobodyKnowsIsOfThePaymentThatTheProviderReturned() {
    withTheIdentifier = Optional.of(new DuePayment(TENANT, PAYMENT));

    assertThat(receive.execute(naming(PAYMENT))).isEqualTo(NotificationOutcome.RECORDED);

    assertThat(events)
        .containsExactly(
            "whose is ORDE_1 at PAGBANK",
            "which is " + PAYMENT + " at PAGBANK",
            "begin",
            "announce ORDE_1 with at most 5 waiting",
            "reopen after PT15S",
            "commit");
  }

  @Test
  void aChargeOfNoPaymentWritesNothing() {
    assertThat(receive.execute(naming(PAYMENT))).isEqualTo(NotificationOutcome.UNKNOWN_CHARGE);
    assertThat(receive.execute(new PaymentNotification(CHARGE, Optional.empty())))
        .isEqualTo(NotificationOutcome.UNKNOWN_CHARGE);

    assertThat(events)
        .containsExactly(
            "whose is ORDE_1 at PAGBANK",
            "which is " + PAYMENT + " at PAGBANK",
            "whose is ORDE_1 at PAGBANK");
  }

  /**
   * Ou um estranho com o identificador de um pagamento decidiria de quanto em quanto tempo se
   * pergunta por ele.
   */
  @Test
  void aChargeThatDoesNotFitDoesNotBringTheCheckForward() {
    withTheCharge = Optional.of(new DuePayment(TENANT, PAYMENT));
    thereIsRoom = false;

    assertThat(receive.execute(naming(PAYMENT))).isEqualTo(NotificationOutcome.TOO_MANY_CHARGES);

    assertThat(events)
        .endsWith("begin", "announce ORDE_1 with at most 5 waiting", "commit")
        .noneMatch(event -> event.startsWith("reopen"));
  }

  private static PaymentNotification naming(PaymentId payment) {
    return new PaymentNotification(CHARGE, Optional.of(payment));
  }

  private final class RecordingCharges implements NotifiedCharges {

    @Override
    public Optional<DuePayment> paymentOf(PaymentProvider provider, ProviderReference charge) {
      events.add("whose is " + charge.value() + " at " + provider);
      return withTheCharge;
    }

    @Override
    public Optional<DuePayment> paymentOf(PaymentProvider provider, PaymentId paymentId) {
      events.add("which is " + paymentId + " at " + provider);
      return withTheIdentifier;
    }

    @Override
    public boolean announce(
        TenantId tenantId, PaymentId paymentId, ProviderReference charge, int most) {
      assertThat(new DuePayment(tenantId, paymentId)).isEqualTo(new DuePayment(TENANT, PAYMENT));
      events.add("announce " + charge.value() + " with at most " + most + " waiting");
      return thereIsRoom;
    }

    @Override
    public List<AnnouncedCharge> unanswered(TenantId tenantId, PaymentId paymentId) {
      throw new AssertionError("The provider is not asked here");
    }

    @Override
    public List<AnnouncedCharge> unsettled(TenantId tenantId) {
      throw new AssertionError("Only a purchase wants to know");
    }

    @Override
    public void answered(
        TenantId tenantId, PaymentId paymentId, ProviderReference charge, Instant askedAt) {
      throw new AssertionError("A notification is not an answer");
    }
  }

  private PaymentCheckQueue queueThatOnlyReopens() {
    return (PaymentCheckQueue)
        Proxy.newProxyInstance(
            PaymentCheckQueue.class.getClassLoader(),
            new Class<?>[] {PaymentCheckQueue.class},
            (proxy, method, arguments) -> {
              if (!method.getName().equals("reopen")) {
                throw new AssertionError("A notification never calls " + method.getName());
              }
              assertThat(arguments).startsWith(TENANT, PAYMENT);
              events.add("reopen after " + (Duration) arguments[2]);
              return null;
            });
  }

  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      assertThat(context).as("nobody is behind it").isEqualTo(contextWithoutAPerson());
      events.add("begin");
      T result = work.get();
      events.add("commit");
      return result;
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      throw new AssertionError("A notification is written down");
    }

    private TenantContext contextWithoutAPerson() {
      return new TenantContext(TENANT, Optional.empty());
    }
  }
}
