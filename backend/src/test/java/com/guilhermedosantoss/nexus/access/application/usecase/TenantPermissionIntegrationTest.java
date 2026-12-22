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
 * The permission guard on top of the tenant access resolver, with memberships read from real
 * PostgreSQL as the runtime role ({@code ACC-01} with {@code ISO-06}).
 *
 * <p>Scenario: organizations A, B, C, D and S (S suspended). Person 1 is OWNER of A, MEMBER of B,
 * revoked ADMIN of C, has nothing in D and is MEMBER of S. Person 2 is ADMIN of A and VIEWER of B.
 *
 * <p>What only the database can show: the role used by the guard is the one stored for that
 * organization at the moment of the request; a role change or a revocation applies on the next
 * resolution; and an access resolved for one organization cannot be used to work on another.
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

  /** OWNER actions only in A; in B the same person has exactly the MEMBER cells. */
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

  /** Switching from A to B and back re-resolves the role every time; nothing is carried over. */
  @Test
  void switchingOrganizationsNeverCarriesAPermissionAcross() {
    assertThat(allowed(person1, organizationA, Permission.PLAN_SUBSCRIBE)).isTrue();
    assertThat(allowed(person1, organizationB, Permission.PLAN_SUBSCRIBE)).isFalse();
    assertThat(allowed(person1, organizationA, Permission.PLAN_SUBSCRIBE)).isTrue();
  }

  /** No context for a revoked membership, a missing one, or a suspended organization. */
  @Test
  void withoutAnActiveMembershipInAnActiveOrganizationThereIsNothingToAuthorize() {
    assertThatThrownBy(() -> resolver.resolve(person1, organizationC))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(person1, organizationD))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(person1, suspended))
        .isInstanceOf(TenantSuspendedException.class);
  }

  /** An ADMIN of A administers members of A that are not OWNER, but never the OWNER. */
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

  /** A role changed between two operations takes effect on the next one. */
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

  /** A revocation between two operations removes every permission on the next one. */
  @Test
  void aRevocationBetweenOperationsLeavesNothingToAuthorize() throws SQLException {
    assertThat(allowed(person2, organizationA, Permission.AUDIT_READ)).isTrue();

    TenantAccessScenario.revoke(organizationA, person2.identityId());

    assertThatThrownBy(() -> resolver.resolve(person2, organizationA))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /**
   * The OWNER access of A cannot be reused to work on B: the transaction bound to A refuses any
   * repository call for B, so a role is never applied to another organization's data.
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
