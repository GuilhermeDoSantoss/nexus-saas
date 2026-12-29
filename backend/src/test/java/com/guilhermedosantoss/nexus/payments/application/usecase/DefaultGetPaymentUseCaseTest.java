package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Reading a payment (PAY-03): only an OWNER, decided before any connection is taken, and in a
 * read-only transaction. What is read is proven over HTTP and PostgreSQL.
 */
class DefaultGetPaymentUseCaseTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));

  private final List<String> events = new ArrayList<>();
  private final GetPaymentUseCase get =
      new DefaultGetPaymentUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new ReadOnlyRunner(),
          emptyStore());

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
    assertThat(events).containsExactly("read-only", "find");
  }

  private static GetPaymentQuery query(TenantRole role) {
    return new GetPaymentQuery(new TenantAccess(CONTEXT, role), PaymentId.generate());
  }

  /** Answers empty to {@code find} and fails on every other method. */
  private PaymentStore emptyStore() {
    return (PaymentStore)
        Proxy.newProxyInstance(
            PaymentStore.class.getClassLoader(),
            new Class<?>[] {PaymentStore.class},
            (proxy, method, arguments) -> {
              if (!method.getName().equals("find")) {
                throw new AssertionError("Reading never calls " + method.getName());
              }
              events.add("find");
              return Optional.empty();
            });
  }

  private final class ReadOnlyRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      throw new AssertionError("Reading never opens a read-write transaction");
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      events.add("read-only");
      return work.get();
    }
  }
}
