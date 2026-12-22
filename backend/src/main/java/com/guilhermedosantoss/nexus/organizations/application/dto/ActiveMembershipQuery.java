package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Asks whether one authenticated principal holds an active membership in one organization.
 *
 * <p>The principal is named by issuer and subject because those are the arguments of the restricted
 * lookup (ADR-013). The caller must take them from a token the application validated, never from
 * client input: the database cannot tell who is asking, so this precondition is the caller's (see
 * {@code TenantAccessResolver}).
 *
 * <p>{@link #toString()} omits the subject, which identifies a person at the identity provider.
 *
 * @param issuer issuer of the validated token
 * @param subject subject of the validated token
 * @param tenantId organization the request names
 */
public record ActiveMembershipQuery(String issuer, String subject, TenantId tenantId) {

  /**
   * Rejects an incomplete query.
   *
   * @throws NullPointerException if any component is null
   */
  public ActiveMembershipQuery {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    Objects.requireNonNull(tenantId, "tenantId");
  }

  @Override
  public String toString() {
    return "ActiveMembershipQuery[issuer=" + issuer + ", tenantId=" + tenantId + "]";
  }
}
