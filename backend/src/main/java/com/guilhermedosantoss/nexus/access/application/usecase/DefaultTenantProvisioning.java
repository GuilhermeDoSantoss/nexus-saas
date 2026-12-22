package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * Default {@link TenantProvisioning}: the only way a tenant context comes into existence without a
 * membership.
 *
 * <p>The identifier is a fresh random UUID v4 from {@link UUID#randomUUID()}, generated here and
 * never received. Nested use is refused by the transaction runner: joining a transaction bound to
 * another organization fails, and a fresh identifier is always another organization.
 */
public final class DefaultTenantProvisioning implements TenantProvisioning {

  private final TenantTransactionRunner transactions;

  public DefaultTenantProvisioning(TenantTransactionRunner transactions) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
  }

  @Override
  public <T> T inNewTenant(AuthenticatedIdentity creator, Function<TenantContext, T> work) {
    Objects.requireNonNull(creator, "creator");
    Objects.requireNonNull(work, "work");
    TenantContext context =
        new TenantContext(new TenantId(UUID.randomUUID()), creator.identityId());
    return transactions.execute(context, () -> work.apply(context));
  }
}
