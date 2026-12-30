package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentHistoryQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link ListPaymentsUseCase}: the permission first, before any connection is taken, then
 * the page in one read-only tenant transaction.
 *
 * <p><b>Listing asks nothing of the provider.</b> Reading one open payment brings its next check
 * forward, because somebody is waiting for that one ({@link DefaultGetPaymentUseCase}). Opening the
 * history does not say so, and a list that did would write on every page that is read.
 */
public final class DefaultListPaymentsUseCase implements ListPaymentsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final PaymentHistoryQueries history;

  public DefaultListPaymentsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, PaymentHistoryQueries history) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.history = Objects.requireNonNull(history, "history");
  }

  @Override
  public KeysetSlice<PaymentHistoryEntry> execute(ListPaymentsQuery query) {
    Objects.requireNonNull(query, "query");
    guard.require(query.access(), Permission.PAYMENT_READ, ResourceFacts.none());
    TenantContext context = query.access().context();
    return KeysetSlice.of(
        transactions.read(context, () -> history.page(context.tenantId(), query.page())),
        query.page());
  }
}
