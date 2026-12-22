package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.ProvisioningRequestRegistry;
import com.guilhermedosantoss.nexus.organizations.domain.provisioning.IdempotencyKey;
import com.guilhermedosantoss.nexus.organizations.domain.provisioning.ProvisioningFingerprint;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ProvisioningRequestRegistry} over {@code provisioning_requests} and {@code
 * lookup.provisioning_result} (ADR-014).
 *
 * <p>Registration is {@code INSERT ... ON CONFLICT DO NOTHING}: with a concurrent uncommitted row
 * for the same key, PostgreSQL makes this statement wait for it, then inserts (the other rolled
 * back) or reports no row (the other committed). No conflict target is named on purpose: naming the
 * key columns requires {@code SELECT} on them, which the runtime role must not have (ADR-014).
 * Without a target every unique index arbitrates; besides the primary key there is only the one on
 * {@code organization_id}, always a fresh server-generated identifier, so in practice only the key
 * can conflict. The runtime role has no {@code SELECT} on the table; the previous result is read
 * through the restricted lookup function, a new statement that sees the row committed meanwhile
 * (read committed).
 */
@Component
final class JdbcProvisioningRequestRegistry implements ProvisioningRequestRegistry {

  /** The only operation recorded so far; the column and its check allow future ones. */
  static final String CREATE_ORGANIZATION = "organization.create";

  private static final String REGISTER =
      """
      insert into public.provisioning_requests
        (identity_id, operation, idempotency_key, payload_hash, organization_id)
      values (:identity, :operation, :key, :fingerprint, :tenant)
      on conflict do nothing
      """;

  private static final String PREVIOUS =
      "select payload_hash, organization_id"
          + " from lookup.provisioning_result(:identity, :operation, :key)";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProvisioningRequestRegistry(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public boolean register(
      TenantContext context, IdempotencyKey key, ProvisioningFingerprint fingerprint) {
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(fingerprint, "fingerprint");
    guard.requireActive(context.tenantId());
    int inserted =
        jdbc.sql(REGISTER)
            .param("identity", context.identityId().value())
            .param("operation", CREATE_ORGANIZATION)
            .param("key", key.value())
            .param("fingerprint", fingerprint.value())
            .param("tenant", context.tenantId().value())
            .update();
    return inserted == 1;
  }

  @Override
  public Optional<PreviousProvisioning> previous(TenantContext context, IdempotencyKey key) {
    Objects.requireNonNull(key, "key");
    guard.requireActive(context.tenantId());
    return jdbc.sql(PREVIOUS)
        .param("identity", context.identityId().value())
        .param("operation", CREATE_ORGANIZATION)
        .param("key", key.value())
        .query((row, rowNumber) ->
            new PreviousProvisioning(
                new ProvisioningFingerprint(row.getString("payload_hash")),
                new TenantId(row.getObject("organization_id", UUID.class))))
        .optional();
  }
}
