package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Prepara organizações e memberships para os testes que dependem do acesso à organização ({@code
 * ISO-06}).
 *
 * <p>Organizações e memberships são gravadas como a aplicação as grava: pelos repositórios de
 * produção, como a role de runtime, dentro de uma transação de tenant. A revogação, a mudança de
 * papel e a suspensão são aplicadas pelo superusuário do contêiner, exatamente com o estado que as
 * operações reais deixam ({@code REVOKED} com o horário da revogação, e {@code SUSPENDED}): o teste
 * precisa do efeito delas, e cada operação tem testes próprios.
 */
public final class TenantAccessScenario {

  private final OrganizationRepository organizations;
  private final MembershipRepository memberships;
  private final TenantTransactionRunner transactions;

  public TenantAccessScenario(
      OrganizationRepository organizations,
      MembershipRepository memberships,
      TenantTransactionRunner transactions) {
    this.organizations = organizations;
    this.memberships = memberships;
    this.transactions = transactions;
  }

  /** Uma nova organização ativa, chamada {@code label} seguido do identificador dela. */
  public TenantId organization(String label) {
    TenantId id = new TenantId(UUID.randomUUID());
    Organization organization =
        Organization.create(
            id,
            OrganizationName.of(label + " " + id.value()),
            OrganizationSlug.of("org-" + id.value().toString().substring(0, 13)));
    transactions.run(setup(id), () -> organizations.add(organization));
    return id;
  }

  public void grant(TenantId tenant, IdentityId person, MembershipRole role) {
    transactions.run(setup(tenant), () -> memberships.add(Membership.grant(tenant, person, role)));
  }

  /** Revoga uma membership ativa, sem os eventos de auditoria da administração de membros. */
  public static void revoke(TenantId tenant, IdentityId person) throws SQLException {
    superuserUpdate(
        "update public.memberships set status = 'REVOKED', revoked_at = now()"
            + " where tenant_id = ? and identity_id = ? and status = 'ACTIVE'",
        tenant.value(),
        person.value());
  }

  /** Muda o papel de um membro, sem os eventos de auditoria da administração de membros. */
  public static void changeRole(TenantId tenant, IdentityId person, String role)
      throws SQLException {
    superuserUpdate(
        "update public.memberships set role = ? where tenant_id = ? and identity_id = ?",
        role,
        tenant.value(),
        person.value());
  }

  /**
   * Suspende uma organização ativa, gravando o estado que o procedimento do operador grava ({@code
   * ORG-04}), sem o histórico e o evento de auditoria dele: para testes sobre o efeito de uma
   * suspensão, não sobre o procedimento ({@code OrganizationSuspensionIntegrationTest}).
   */
  public static void suspend(TenantId tenant) throws SQLException {
    superuserUpdate(
        "update public.tenants set status = 'SUSPENDED', suspended_at = now(),"
            + " suspension_reason = 'TERMS_VIOLATION' where id = ? and status = 'ACTIVE'",
        tenant.value());
  }

  /** Reativa uma organização suspensa. */
  public static void reactivate(TenantId tenant) throws SQLException {
    superuserUpdate(
        "update public.tenants set status = 'ACTIVE', suspended_at = null, suspension_reason = null"
            + " where id = ? and status = 'SUSPENDED'",
        tenant.value());
  }

  // As escritas da preparação precisam de um contexto; a identidade que age é indiferente para a
  // persistência.
  private static TenantContext setup(TenantId tenant) {
    return new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  }

  private static void superuserUpdate(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(1);
    }
  }
}
