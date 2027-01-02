package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ServicePrincipalLinkLookup;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link ServicePrincipalLinkLookup} sobre a função restrita {@code
 * lookup.service_principal_link} (ADR-013, ADR-016), com a role de runtime.
 *
 * <p><b>Sem contexto de tenant e sem transação.</b> A função é {@code SECURITY DEFINER}, da {@code
 * nexus_lookup}, e só responde sobre a organização dos argumentos; é por isso que pode rodar antes
 * de uma organização ser escolhida. A role de runtime não tem privilégio nenhum em {@code
 * service_principal_links}. É um comando e uma ida ao banco por requisição.
 *
 * <p><b>Falhas.</b> Uma falha do banco segue sem mudança. Uma situação de organização que as
 * constraints deveriam tornar impossível, ou mais de uma linha, falha com {@link
 * IllegalStateException}: os dados estão inconsistentes, e nenhum acesso é concedido. Nada é
 * registrado em log.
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

  // Nomes explícitos: casos padrão inalcançáveis enquanto a CHECK de tenants valer.
  private static boolean suspended(String stored) {
    return switch (stored) {
      case "ACTIVE" -> false;
      case "SUSPENDED" -> true;
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }
}
