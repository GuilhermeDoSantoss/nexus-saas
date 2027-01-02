package com.guilhermedosantoss.architecturefixture.violating.billing.adapter.outbound.persistence;

/** Violação: uma segunda classe que nomeia a configuração do banco que leva o tenant. */
public final class TenantRebindingRepository {

  public String rebindingStatement() {
    return "select set_config('app.tenant_id', ?, true)";
  }
}
