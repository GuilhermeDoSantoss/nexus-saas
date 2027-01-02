package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.ProvisioningRequestRegistry;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link ProvisioningRequestRegistry} sobre {@code provisioning_requests} e {@code
 * lookup.provisioning_result} (ADR-014).
 *
 * <p>O registro é {@code INSERT ... ON CONFLICT DO NOTHING}: com uma linha simultânea da mesma
 * chave ainda não confirmada, o PostgreSQL faz este comando esperar por ela e então inserir (a
 * outra foi desfeita) ou não informar linha nenhuma (a outra foi confirmada). Nenhum alvo de
 * conflito é nomeado, de propósito: nomear as colunas da chave exige {@code SELECT} nelas, que a
 * role de runtime não pode ter (ADR-014). Sem alvo, todo índice único arbitra; além da chave
 * primária só há o de {@code organization_id}, sempre um identificador novo gerado pelo servidor,
 * então na prática só a chave pode conflitar. A role de runtime não tem {@code SELECT} na tabela; o
 * resultado anterior é lido pela função de consulta restrita, um comando novo que vê a linha
 * confirmada nesse meio-tempo (read committed).
 */
@Component
final class JdbcProvisioningRequestRegistry implements ProvisioningRequestRegistry {

  /** A única operação registrada até agora; a coluna e a CHECK dela admitem outras no futuro. */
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
      TenantContext context, IdempotencyKey key, RequestFingerprint fingerprint) {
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
                new RequestFingerprint(row.getString("payload_hash")),
                new TenantId(row.getObject("organization_id", UUID.class))))
        .optional();
  }
}
