package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Record of the money that the provider received and that does not fit its payment ({@code
 * payment_divergences}, {@code GOV-39}). Append-only: a divergence is never changed nor removed.
 *
 * <p>Runs inside a tenant transaction of the payment's organization, the one that looked at the
 * payment, and fails outside one.
 */
public interface PaymentDivergenceLog {

  /**
   * Records the divergence, unless this money is already recorded for this payment. The provider
   * shows the same money every time it is asked; the first record and its reason stay.
   *
   * @return whether it is new. Only a new one is audited and raises an alert
   */
  boolean register(TenantId tenantId, Settlement.Divergent divergence);
}
