package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The payment history (PAY-10): only an OWNER, decided before any connection is taken, and one
 * read-only transaction for the page. What is read is proven over HTTP and PostgreSQL.
 */
class DefaultListPaymentsUseCaseTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

  private final List<String> events = new ArrayList<>();
  private List<PaymentHistoryEntry> stored = List.of();
  private final ListPaymentsUseCase list =
      new DefaultListPaymentsUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new RecordingRunner(),
          (tenant, page) -> {
            events.add("page " + tenant + " " + page.size());
            return stored;
          });

  @ParameterizedTest
  @EnumSource(value = TenantRole.class, mode = EnumSource.Mode.EXCLUDE, names = "OWNER")
  void onlyAnOwnerLists(TenantRole role) {
    assertThatThrownBy(() -> list.execute(query(role, PageRequest.first(10))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void aPageIsReadInOneReadOnlyTransactionOfTheOrganization() {
    stored = payments(2);

    KeysetSlice<PaymentHistoryEntry> page =
        list.execute(query(TenantRole.OWNER, PageRequest.first(2)));

    assertThat(page.items()).isEqualTo(stored);
    assertThat(page.hasNext()).isFalse();
    assertThat(events).containsExactly("read-only", "page " + CONTEXT.tenantId() + " 2");
  }

  /** The row read beyond the page only says that there is another one. */
  @Test
  void anotherPageStartsAfterTheLastPaymentShown() {
    stored = payments(3);

    KeysetSlice<PaymentHistoryEntry> page =
        list.execute(query(TenantRole.OWNER, PageRequest.first(2)));

    assertThat(page.items()).isEqualTo(stored.subList(0, 2));
    assertThat(page.continueAfter(PaymentHistoryEntry::position))
        .contains(new PaymentCursor(stored.get(1).createdAt(), stored.get(1).id()));
  }

  private static ListPaymentsQuery query(TenantRole role, PageRequest<PaymentCursor> page) {
    return new ListPaymentsQuery(new TenantAccess(CONTEXT, role), page);
  }

  private static List<PaymentHistoryEntry> payments(int count) {
    return IntStream.range(0, count)
        .mapToObj(minutes ->
            new PaymentHistoryEntry(
                PaymentId.generate(),
                PaidPlan.PRO,
                PaymentMethod.CREDIT_CARD,
                PaymentStatus.DECLINED,
                Money.brl(4990),
                30,
                Optional.empty(),
                Optional.empty(),
                NOW.minusSeconds(60L * minutes),
                List.of(),
                List.of()))
        .toList();
  }

  /** Says which kind of transaction was asked for, and runs the work. */
  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      assertThat(context).isEqualTo(CONTEXT);
      events.add("read-write");
      return work.get();
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      assertThat(context).isEqualTo(CONTEXT);
      events.add("read-only");
      return work.get();
    }
  }
}
