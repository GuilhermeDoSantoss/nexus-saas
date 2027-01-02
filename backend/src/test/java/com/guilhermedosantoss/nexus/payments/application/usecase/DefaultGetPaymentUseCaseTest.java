package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A leitura de um pagamento (PAY-03): só um OWNER, decidido antes de qualquer conexão ser obtida e
 * numa transação só de leitura, e o que a leitura de um pagamento sem resultado pede à
 * reconciliação (PAY-06). O que é lido está provado por HTTP e com o PostgreSQL.
 */
class DefaultGetPaymentUseCaseTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private static final PaymentId PAYMENT = PaymentId.generate();
  private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");

  private final List<String> events = new ArrayList<>();
  private Optional<StoredPayment> stored = Optional.empty();
  private Supplier<Object> bringingForward = () -> null;
  private final GetPaymentUseCase get =
      new DefaultGetPaymentUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new RecordingRunner(),
          only(PaymentStore.class, "find", () -> stored),
          only(PaymentCheckQueue.class, "bringForward", () -> bringingForward.get()));

  @ParameterizedTest
  @EnumSource(value = TenantRole.class, mode = EnumSource.Mode.EXCLUDE, names = "OWNER")
  void onlyAnOwnerReads(TenantRole role) {
    assertThatThrownBy(() -> get.execute(query(role)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void aPaymentThatIsNotThereIsNotFoundAfterOneReadOnlyTransaction() {
    assertThatThrownBy(() -> get.execute(query(TenantRole.OWNER)))
        .isInstanceOf(PaymentNotFoundException.class);
    assertThat(events)
        .containsExactly("read-only", "find [" + CONTEXT.tenantId() + ", " + PAYMENT + "]");
  }

  /** Alguém está esperando o resultado, então o provedor é consultado mais cedo. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"CREATED", "AWAITING_PAYMENT", "PROCESSING"})
  void readingAPaymentWithoutOutcomeBringsItsNextCheckForward(PaymentStatus open) {
    stored = Optional.of(payment(open));

    assertThat(get.execute(query(TenantRole.OWNER)).status()).isEqualTo(open);

    assertThat(events)
        .containsExactly(
            "read-only",
            "find [" + CONTEXT.tenantId() + ", " + PAYMENT + "]",
            "read-write",
            "bringForward [" + CONTEXT.tenantId() + ", " + PAYMENT + ", PT15S]");
  }

  /** A fila está travada, ou não há mais conexão: o pagamento já foi lido. */
  @Test
  void whatWasReadIsAnsweredEvenWhenTheNextCheckCannotBeBroughtForward() {
    stored = Optional.of(payment(PaymentStatus.PROCESSING));
    bringingForward =
        () -> {
          throw new IllegalStateException("synthetic failure");
        };

    assertThat(get.execute(query(TenantRole.OWNER)).status()).isEqualTo(PaymentStatus.PROCESSING);

    assertThat(events)
        .last()
        .isEqualTo("bringForward [" + CONTEXT.tenantId() + ", " + PAYMENT + ", PT15S]");
  }

  /** Ninguém está esperando o que já se sabe. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"CONFIRMED", "DECLINED", "EXPIRED", "CANCELED"})
  void readingAPaymentThatIsOverOnlyReads(PaymentStatus over) {
    stored = Optional.of(payment(over));

    assertThat(get.execute(query(TenantRole.OWNER)).status()).isEqualTo(over);

    assertThat(events)
        .containsExactly("read-only", "find [" + CONTEXT.tenantId() + ", " + PAYMENT + "]");
  }

  private static GetPaymentQuery query(TenantRole role) {
    return new GetPaymentQuery(new TenantAccess(CONTEXT, role), PAYMENT);
  }

  private static StoredPayment payment(PaymentStatus status) {
    return new StoredPayment(
        Payment.stored(
            CONTEXT.tenantId(),
            PAYMENT,
            CONTEXT.identityId(),
            new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
            PaymentMethod.PIX,
            status,
            Optional.of(NOW),
            Optional.of(new ProviderReference("CHARGE-1")),
            status == PaymentStatus.CONFIRMED ? Optional.of(NOW) : Optional.empty()),
        PaymentProvider.SIMULATED,
        PurchaseFingerprint.of(PaidPlan.PRO, PaymentMethod.PIX),
        Optional.empty(),
        0,
        NOW,
        NOW);
  }

  /** Responde a um método, registrando os argumentos dele, e falha em todos os outros. */
  private <T> T only(Class<T> type, String name, Supplier<Object> answer) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, arguments) -> {
              if (!method.getName().equals(name)) {
                throw new AssertionError("Reading never calls " + method.getName());
              }
              events.add(name + " " + Arrays.toString(arguments));
              return answer.get();
            }));
  }

  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      assertThat(context).isEqualTo(CONTEXT);
      events.add("read-write");
      return work.get();
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      events.add("read-only");
      return work.get();
    }
  }
}
