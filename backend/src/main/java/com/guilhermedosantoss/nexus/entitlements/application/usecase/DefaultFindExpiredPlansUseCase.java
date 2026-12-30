package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Objects;

/** Default {@link FindExpiredPlansUseCase}, on the restricted lookup of the expirations. */
public final class DefaultFindExpiredPlansUseCase implements FindExpiredPlansUseCase {

  /**
   * How many ends one round records. Each one is a short transaction, and whatever is left is still
   * there in the next round.
   */
  static final int ROUND = 100;

  private final PlanExpirationRecords expirations;

  public DefaultFindExpiredPlansUseCase(PlanExpirationRecords expirations) {
    this.expirations = Objects.requireNonNull(expirations, "expirations");
  }

  @Override
  public List<TenantId> execute() {
    return expirations.organizationsToRecord(ROUND);
  }
}
