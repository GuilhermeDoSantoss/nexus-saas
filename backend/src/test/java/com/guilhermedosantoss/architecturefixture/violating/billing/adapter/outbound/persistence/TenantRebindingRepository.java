package com.guilhermedosantoss.architecturefixture.violating.billing.adapter.outbound.persistence;

/** Violation: a second class that names the database setting carrying the tenant. */
public final class TenantRebindingRepository {

  public String rebindingStatement() {
    return "select set_config('app.tenant_id', ?, true)";
  }
}
