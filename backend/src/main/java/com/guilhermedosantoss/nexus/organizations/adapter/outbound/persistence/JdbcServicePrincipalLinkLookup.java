package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ServicePrincipalLinkLookup;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ServicePrincipalLinkLookup} on the restricted function {@code
 * lookup.service_principal_link} (ADR-013, ADR-016), as the runtime role.
 *
 * <p><b>No tenant context, no transaction.</b> The function is {@code SECURITY DEFINER}, owned by
 * {@code nexus_lookup}, and answers only about the organization in its arguments, which is why it
 * can run before a tenant is chosen. The runtime role has no privilege on {@code
 * service_principal_links} itself. One statement, one round trip per request.
 *
 * <p><b>Failures.</b> A database failure propagates unchanged. An organization status the
 * constraints should make impossible, or more than one row, fails with {@link
 * IllegalStateException}: the store is inconsistent and no access is granted. Nothing is logged.
 */
@Component
final class JdbcServicePrincipalLinkLookup implements ServicePrincipalLinkLookup {

  private static final String FIND =
      "select tenant_status from lookup.service_principal_link(:issuer, :subject, :tenantId)";

  private final JdbcClient jdbc;

  JdbcServicePrincipalLinkLookup(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<ServicePrincipalLink> find(ServicePrincipalLinkQuery query) {
    List<String> statuses =
        jdbc.sql(FIND)
            .param("issuer", query.principal().issuer())
            .param("subject", query.principal().subject())
            .param("tenantId", query.tenantId().value())
            .query(String.class)
            .list();
    if (statuses.size() > 1) {
      throw new IllegalStateException("More than one link for one organization");
    }
    return statuses.stream()
        .findFirst()
        .map(status -> new ServicePrincipalLink(query.tenantId(), suspended(status)));
  }

  // Explicit names: unreachable defaults while the CHECK constraint of tenants holds.
  private static boolean suspended(String stored) {
    return switch (stored) {
      case "ACTIVE" -> false;
      case "SUSPENDED" -> true;
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }
}
