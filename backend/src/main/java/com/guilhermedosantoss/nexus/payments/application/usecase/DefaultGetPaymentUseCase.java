package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link GetPaymentUseCase}: the permission first, before any connection is taken, then one
 * statement in a read-only tenant transaction.
 */
public final class DefaultGetPaymentUseCase implements GetPaymentUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final PaymentStore store;

  public DefaultGetPaymentUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, PaymentStore store) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.store = Objects.requireNonNull(store, "store");
  }

  @Override
  public PaymentDetails execute(GetPaymentQuery query) {
    Objects.requireNonNull(query, "query");
    guard.require(query.access(), Permission.PAYMENT_READ, ResourceFacts.none());
    TenantContext context = query.access().context();
    return transactions
        .read(context, () -> store.find(context.tenantId(), query.paymentId()))
        .map(StoredPaymentDetails::of)
        .orElseThrow(PaymentNotFoundException::new);
  }
}
