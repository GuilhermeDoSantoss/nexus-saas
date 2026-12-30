package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Reads the payment history ({@code PAY-10}), apart from {@link PaymentStore}: the store loads one
 * payment to decide about it, with its version and what identifies the charge, and none of that
 * belongs in a list. Runs inside the tenant transaction of {@code tenantId}; Row-Level Security
 * keeps every payment, divergence and treatment of another organization out of reach.
 */
public interface PaymentHistoryQueries {

  /**
   * At most {@code page.rowsToRead()} payments of the organization, newest first, ties by
   * identifier descending, strictly after {@code page.after()} when present, each with its
   * divergences and reversals. The number of statements does not depend on the size of the page.
   */
  List<PaymentHistoryEntry> page(TenantId tenantId, PageRequest<PaymentCursor> page);
}
