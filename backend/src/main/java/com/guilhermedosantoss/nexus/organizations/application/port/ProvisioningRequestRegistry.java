package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.provisioning.IdempotencyKey;
import com.guilhermedosantoss.nexus.organizations.domain.provisioning.ProvisioningFingerprint;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * The idempotency record of organization provisioning (ADR-014).
 *
 * <p>Both operations run inside the provisioning transaction, bound to the new organization of
 * {@code context}. The identity is always the context's: a caller cannot register or look up a
 * request in another person's name.
 */
public interface ProvisioningRequestRegistry {

  /**
   * Registers this attempt for the context's identity and organization, as the first write of the
   * transaction.
   *
   * <p>Concurrency: if another transaction holds an uncommitted registration with the same identity
   * and key, this call waits for it. Returns {@code true} if this attempt is now the registered
   * one, {@code false} if a committed registration with the same identity and key already exists.
   */
  boolean register(TenantContext context, IdempotencyKey key, ProvisioningFingerprint fingerprint);

  /**
   * The previous registration of the context's identity with this key, read through the restricted
   * lookup function: the runtime role cannot select the table itself.
   */
  Optional<PreviousProvisioning> previous(TenantContext context, IdempotencyKey key);

  /** What an earlier attempt asked for and which organization it created. */
  record PreviousProvisioning(ProvisioningFingerprint fingerprint, TenantId organization) {}
}
