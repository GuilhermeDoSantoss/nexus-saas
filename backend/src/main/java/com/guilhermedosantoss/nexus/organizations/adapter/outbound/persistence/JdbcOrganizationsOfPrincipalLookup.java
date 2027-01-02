package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationsOfPrincipalLookup;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link OrganizationsOfPrincipalLookup} sobre a função restrita {@code
 * lookup.organizations_of_principal} (ADR-013), com a role de runtime ({@code ORG-03}).
 *
 * <p><b>Um comando para a lista inteira.</b> A função junta identidade, memberships e organizações
 * dentro do banco e devolve todas as organizações do principal de uma vez, na ordem do slug, de uma
 * fotografia só: não há uma consulta por organização, nem estado misturado de dois momentos.
 *
 * <p><b>Sem contexto de tenant.</b> A função é {@code SECURITY DEFINER}, da {@code nexus_lookup}, e
 * só devolve as linhas do principal nomeado nos argumentos. A role de runtime continua sem poder
 * ler diretamente {@code tenants} ou {@code memberships} de várias organizações.
 *
 * <p><b>Falhas.</b> Uma falha do banco segue sem mudança ({@code 503} na borda). Um valor que as
 * constraints tornam impossível (papel ou situação desconhecida) falha com {@link
 * IllegalStateException}: os dados estão inconsistentes, e nada é devolvido. Nada é registrado em
 * log: o subject identifica uma pessoa.
 */
@Component
final class JdbcOrganizationsOfPrincipalLookup implements OrganizationsOfPrincipalLookup {

  private static final String LIST =
      """
      select tenant_id, name, slug, tenant_status, role
        from lookup.organizations_of_principal(:issuer, :subject)
      """;

  private final JdbcClient jdbc;

  JdbcOrganizationsOfPrincipalLookup(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public List<MyOrganization> organizationsOf(String issuer, String subject) {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    return jdbc.sql(LIST)
        .param("issuer", issuer)
        .param("subject", subject)
        .query(JdbcOrganizationsOfPrincipalLookup::toOrganization)
        .list();
  }

  private static MyOrganization toOrganization(ResultSet row, int rowNumber) throws SQLException {
    return new MyOrganization(
        new TenantId(row.getObject("tenant_id", UUID.class)),
        row.getString("name"),
        row.getString("slug"),
        status(row.getString("tenant_status")),
        role(row.getString("role")));
  }

  // Nomes explícitos, para a renomeação de uma constante nunca mudar o que é lido. Os casos padrão
  // são inalcançáveis enquanto as CHECK de memberships e tenants valerem.
  private static TenantRole role(String stored) {
    return switch (stored) {
      case "OWNER" -> TenantRole.OWNER;
      case "ADMIN" -> TenantRole.ADMIN;
      case "MANAGER" -> TenantRole.MANAGER;
      case "MEMBER" -> TenantRole.MEMBER;
      case "VIEWER" -> TenantRole.VIEWER;
      default -> throw new IllegalStateException("Unknown membership role in the store");
    };
  }

  private static OrganizationStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> OrganizationStatus.ACTIVE;
      case "SUSPENDED" -> OrganizationStatus.SUSPENDED;
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }
}
