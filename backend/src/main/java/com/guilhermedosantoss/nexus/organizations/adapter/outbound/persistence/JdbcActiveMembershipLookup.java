package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link ActiveMembershipLookup} sobre as duas funções de consulta restrita da ADR-013, com a
 * role de runtime ({@code ISO-06}).
 *
 * <p><b>Um comando, uma fotografia.</b> A identidade ({@code lookup.identity_of_principal}) e as
 * memberships ativas ({@code lookup.memberships_of_principal}) são lidas por um comando só, então
 * as duas vêm da mesma fotografia do banco: uma revogação ou uma suspensão confirmada antes do
 * comando é vista por ele, e nenhum estado entre duas leituras pode se misturar. É uma ida ao banco
 * por resolução, seja qual for o número de organizações da pessoa; o filtro da organização é
 * aplicado ao resultado da função, com no máximo uma linha por organização, pela chave primária de
 * {@code memberships}.
 *
 * <p><b>Sem contexto de tenant e sem transação.</b> As duas funções são {@code SECURITY DEFINER},
 * da {@code nexus_lookup}, e só devolvem linhas do principal nomeado nos argumentos; é por isso que
 * podem rodar antes de uma organização ser escolhida. A role de runtime continua sem poder ler
 * diretamente {@code identities}, {@code memberships} ou {@code tenants} de várias organizações.
 * Fora de uma transação, o comando se confirma sozinho, como qualquer leitura.
 *
 * <p><b>Falhas.</b> Uma falha do banco segue sem mudança (a borda responde {@code 503} para um
 * banco inalcançável). Um resultado que as constraints deveriam tornar impossível (um papel ou uma
 * situação desconhecida, uma membership sem identidade, duas linhas para uma organização) falha com
 * {@link IllegalStateException}: os dados estão inconsistentes, e nenhum acesso é concedido.
 *
 * <p>Nada é registrado em log: o subject identifica uma pessoa.
 */
@Component
final class JdbcActiveMembershipLookup implements ActiveMembershipLookup {

  // A função da identidade roda uma vez por linha devolvida, e no máximo uma linha é devolvida.
  private static final String FIND =
      """
      select lookup.identity_of_principal(:issuer, :subject) as identity_id,
             m.tenant_id,
             m.role,
             m.tenant_status
        from lookup.memberships_of_principal(:issuer, :subject) as m
       where m.tenant_id = :tenantId
      """;

  private final JdbcClient jdbc;

  JdbcActiveMembershipLookup(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<ActiveMembership> find(ActiveMembershipQuery query) {
    List<ActiveMembership> rows =
        jdbc.sql(FIND)
            .param("issuer", query.issuer())
            .param("subject", query.subject())
            .param("tenantId", query.tenantId().value())
            .query(JdbcActiveMembershipLookup::toMembership)
            .list();
    if (rows.size() > 1) {
      throw new IllegalStateException("More than one membership for one organization");
    }
    return rows.stream().findFirst();
  }

  private static ActiveMembership toMembership(ResultSet row, int rowNumber) throws SQLException {
    UUID identity = row.getObject("identity_id", UUID.class);
    if (identity == null) {
      throw new IllegalStateException("Membership found for a principal without an identity");
    }
    return new ActiveMembership(
        new IdentityId(identity),
        new TenantId(row.getObject("tenant_id", UUID.class)),
        role(row.getString("role")),
        suspended(row.getString("tenant_status")));
  }

  // Nomes explícitos, para a renomeação de uma constante nunca mudar o que é lido. Os casos padrão
  // são inalcançáveis enquanto as CHECK de memberships e tenants valerem; falhar é a resposta
  // segura se um dia não valerem.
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

  private static boolean suspended(String stored) {
    return switch (stored) {
      case "ACTIVE" -> false;
      case "SUSPENDED" -> true;
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }
}
