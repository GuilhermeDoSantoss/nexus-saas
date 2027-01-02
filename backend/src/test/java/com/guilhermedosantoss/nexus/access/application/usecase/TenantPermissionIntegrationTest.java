package com.guilhermedosantoss.nexus.access.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O guarda de permissões sobre o resolvedor de acesso à organização, com memberships lidas do
 * PostgreSQL real como a role de runtime ({@code ACC-01} com {@code ISO-06}).
 *
 * <p>Cenário: organizações A, B, C, D e S (S suspensa). A pessoa 1 é OWNER de A, MEMBER de B, ADMIN
 * revogada de C, não tem nada em D e é MEMBER de S. A pessoa 2 é ADMIN de A e VIEWER de B.
 *
 * <p>O que só o banco pode mostrar: o papel que o guarda usa é o gravado para aquela organização no
 * momento da requisição; uma mudança de papel ou uma revogação vale na próxima resolução; e um
 * acesso resolvido para uma organização não serve para trabalhar em outra.
 */
@IntegrationTest
class TenantPermissionIntegrationTest {

  private static final String ISSUER = TestIdentityProvider.ISSUER;

  @Autowired private TenantAccessResolver resolver;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;

  private TenantId organizationA;
  private TenantId organizationB;
  private TenantId organizationC;
  private TenantId organizationD;
  private TenantId suspended;
  private AuthenticatedIdentity person1;
  private AuthenticatedIdentity person2;

  @BeforeEach
  void buildTheScenario() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    organizationA = scenario.organization("Organização A");
    organizationB = scenario.organization("Organização B");
    organizationC = scenario.organization("Organização C");
    organizationD = scenario.organization("Organização D");
    suspended = scenario.organization("Organização suspensa");
    person1 = register("person-1");
    person2 = register("person-2");

    scenario.grant(organizationA, person1.identityId(), MembershipRole.OWNER);
    scenario.grant(organizationB, person1.identityId(), MembershipRole.MEMBER);
    scenario.grant(organizationC, person1.identityId(), MembershipRole.ADMIN);
    TenantAccessScenario.revoke(organizationC, person1.identityId());
    scenario.grant(suspended, person1.identityId(), MembershipRole.MEMBER);
    TenantAccessScenario.suspend(suspended);
    scenario.grant(organizationA, person2.identityId(), MembershipRole.ADMIN);
    scenario.grant(organizationB, person2.identityId(), MembershipRole.VIEWER);
  }

  /** Ações de OWNER só em A; em B, a mesma pessoa tem exatamente as células de MEMBER. */
  @Test
  void thePermissionsOfOnePersonFollowTheRoleOfEachOrganization() {
    TenantAccess inA = resolver.resolve(person1, organizationA);
    TenantAccess inB = resolver.resolve(person1, organizationB);

    for (Permission ownerOnly :
        new Permission[] {
          Permission.PLAN_SUBSCRIBE,
          Permission.PAYMENT_READ,
          Permission.ORGANIZATION_UPDATE_SETTINGS
        }) {
      assertThat(guard.decide(inA, ownerOnly, ResourceFacts.none()).allowed())
          .as("%s in A", ownerOnly)
          .isTrue();
      assertThat(guard.decide(inB, ownerOnly, ResourceFacts.none()).allowed())
          .as("%s in B", ownerOnly)
          .isFalse();
    }
    assertThat(
            guard
                .decide(inB, Permission.TASK_UPDATE_PROGRESS, ResourceFacts.task(true, true))
                .allowed())
        .isTrue();
    assertThat(guard.decide(inB, Permission.PROJECT_CREATE, ResourceFacts.none()).allowed())
        .isFalse();
  }

  /**
   * Ir de A para B e voltar resolve o papel de novo a cada vez; nada é levado de uma para a outra.
   */
  @Test
  void switchingOrganizationsNeverCarriesAPermissionAcross() {
    assertThat(allowed(person1, organizationA, Permission.PLAN_SUBSCRIBE)).isTrue();
    assertThat(allowed(person1, organizationB, Permission.PLAN_SUBSCRIBE)).isFalse();
    assertThat(allowed(person1, organizationA, Permission.PLAN_SUBSCRIBE)).isTrue();
  }

  /**
   * Nenhum contexto para uma membership revogada, uma que não existe ou uma organização suspensa.
   */
  @Test
  void withoutAnActiveMembershipInAnActiveOrganizationThereIsNothingToAuthorize() {
    assertThatThrownBy(() -> resolver.resolve(person1, organizationC))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(person1, organizationD))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(person1, suspended))
        .isInstanceOf(TenantSuspendedException.class);
  }

  /** Um ADMIN de A administra membros de A que não são OWNER, mas nunca o OWNER. */
  @Test
  void anAdminOfAActsOnMembersButNeverOnTheOwner() {
    TenantAccess admin = resolver.resolve(person2, organizationA);

    assertThat(
            guard
                .decide(admin, Permission.MEMBER_REMOVE, ResourceFacts.member(TenantRole.MEMBER))
                .allowed())
        .isTrue();
    assertThatThrownBy(() ->
            guard.require(admin, Permission.MEMBER_REMOVE, ResourceFacts.member(TenantRole.OWNER)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> guard.require(admin, Permission.PLAN_SUBSCRIBE, ResourceFacts.none()))
        .isInstanceOf(PermissionDeniedException.class);
  }

  /** Um papel mudado entre duas operações vale na seguinte. */
  @Test
  void aRoleChangedBetweenOperationsAppliesToTheNextOne() throws SQLException {
    assertThat(allowed(person2, organizationB, Permission.AUDIT_READ)).as("as VIEWER").isFalse();

    TenantAccessScenario.changeRole(organizationB, person2.identityId(), "ADMIN");

    assertThat(allowed(person2, organizationB, Permission.AUDIT_READ)).as("as ADMIN").isTrue();

    TenantAccessScenario.changeRole(organizationB, person2.identityId(), "VIEWER");

    assertThat(allowed(person2, organizationB, Permission.AUDIT_READ))
        .as("back to VIEWER")
        .isFalse();
  }

  /** Uma revogação entre duas operações tira todas as permissões na seguinte. */
  @Test
  void aRevocationBetweenOperationsLeavesNothingToAuthorize() throws SQLException {
    assertThat(allowed(person2, organizationA, Permission.AUDIT_READ)).isTrue();

    TenantAccessScenario.revoke(organizationA, person2.identityId());

    assertThatThrownBy(() -> resolver.resolve(person2, organizationA))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /**
   * O acesso de OWNER em A não serve para trabalhar em B: a transação ligada a A recusa qualquer
   * chamada do repositório para B, então um papel nunca é aplicado aos dados de outra organização.
   */
  @Test
  void anAccessResolvedForOneOrganizationCannotWorkOnAnother() {
    TenantAccess ownerOfA = resolver.resolve(person1, organizationA);
    assertThat(
            guard
                .decide(ownerOfA, Permission.ORGANIZATION_UPDATE_SETTINGS, ResourceFacts.none())
                .allowed())
        .isTrue();

    assertThatThrownBy(() ->
            transactions.read(ownerOfA.context(), () -> organizations.findById(organizationB)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThat(transactions.read(ownerOfA.context(), () -> organizations.findById(organizationA)))
        .isPresent();
  }

  private boolean allowed(AuthenticatedIdentity person, TenantId tenant, Permission permission) {
    return guard
        .decide(resolver.resolve(person, tenant), permission, ResourceFacts.none())
        .allowed();
  }

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity = identities.register(new ExternalIdentity(ISSUER, subject)).identityId();
    return new AuthenticatedIdentity(identity, ISSUER, subject);
  }
}
