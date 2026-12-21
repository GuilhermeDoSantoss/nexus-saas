package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipAlreadyExistsException;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * The membership repository as wired in the application, on real PostgreSQL, as the runtime role
 * ({@code ORG-06}).
 *
 * <p>Each test starts from three new organizations (A, B, C) and four new identities, created
 * through the production repositories, so that a membership always points at rows that really
 * exist. Covered: independent memberships of one person in several organizations, uniqueness of
 * (organization, identity) decided by the primary key (also under concurrency, without sleeps), the
 * difference between "already a member" and any other integrity failure, the refusal to work
 * outside the transaction of the organization named, rollback, and the mapping of a stored revoked
 * membership. Rows are inspected and prepared by the container superuser, which Row-Level Security
 * does not filter.
 */
@IntegrationTest
class MembershipRepositoryIntegrationTest {

  @Autowired private MembershipRepository memberships;
  @Autowired private OrganizationRepository organizations;
  @Autowired private IdentityRegistry identities;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId organizationA;
  private TenantId organizationB;
  private TenantId organizationC;
  private List<IdentityId> people;

  @BeforeEach
  void createOrganizationsAndPeople() {
    organizationA = newOrganization();
    organizationB = newOrganization();
    organizationC = newOrganization();
    people = new ArrayList<>();
    for (int index = 0; index < 4; index++) {
      people.add(
          identities
              .register(
                  new ExternalIdentity(TestIdentityProvider.ISSUER, "member-" + UUID.randomUUID()))
              .identityId());
    }
  }

  @Test
  void aMembershipIsStoredAndReadBackActiveWithItsRole() {
    grant(organizationA, people.get(0), MembershipRole.OWNER);

    Membership read = find(organizationA, people.get(0));

    assertThat(read.tenantId()).isEqualTo(organizationA);
    assertThat(read.identityId()).isEqualTo(people.get(0));
    assertThat(read.role()).isEqualTo(MembershipRole.OWNER);
    assertThat(read.status()).isEqualTo(MembershipStatus.ACTIVE);
  }

  /** One person, three organizations, three independent roles: none leaks into another. */
  @Test
  void onePersonHoldsIndependentRolesInSeveralOrganizations() {
    IdentityId person = people.get(0);
    grant(organizationA, person, MembershipRole.OWNER);
    grant(organizationB, person, MembershipRole.MANAGER);
    grant(organizationC, person, MembershipRole.VIEWER);

    assertThat(find(organizationA, person).role()).isEqualTo(MembershipRole.OWNER);
    assertThat(find(organizationB, person).role()).isEqualTo(MembershipRole.MANAGER);
    assertThat(find(organizationC, person).role()).isEqualTo(MembershipRole.VIEWER);
    assertThat(
            transactions.read(
                context(organizationA), () -> memberships.find(organizationA, people.get(1))))
        .as("another person in the same organization")
        .isEmpty();
  }

  @Test
  void theSameMembershipCannotBeGrantedTwice() throws SQLException {
    grant(organizationA, people.get(1), MembershipRole.ADMIN);

    Throwable failure =
        catchThrowable(() -> grant(organizationA, people.get(1), MembershipRole.VIEWER));

    assertThat(failure)
        .isInstanceOfSatisfying(
            MembershipAlreadyExistsException.class,
            taken ->
                assertThat(taken.code().value())
                    .isEqualTo("organization.membership_already_exists"));
    assertThat(rows(organizationA, people.get(1))).isEqualTo(1);
    assertThat(find(organizationA, people.get(1)).role())
        .as("the first role is kept")
        .isEqualTo(MembershipRole.ADMIN);
  }

  /**
   * A revoked link still counts: a second grant for the same pair is refused. Coming back is the
   * invitation's reactivation of this same row, never a new insert.
   */
  @Test
  void aRevokedMembershipBlocksASecondGrant() throws SQLException {
    grant(organizationC, people.get(2), MembershipRole.MEMBER);
    revokeAsSuperuser(organizationC, people.get(2));

    assertThatThrownBy(() -> grant(organizationC, people.get(2), MembershipRole.MEMBER))
        .isInstanceOf(MembershipAlreadyExistsException.class);
    assertThat(find(organizationC, people.get(2)).status()).isEqualTo(MembershipStatus.REVOKED);
  }

  /**
   * Only the primary key means "already a member": an unknown identity is a defect, not a conflict.
   */
  @Test
  void anUnknownIdentityIsAnIntegrityFailureNotADuplicate() {
    IdentityId stranger = new IdentityId(UUID.randomUUID());

    Throwable failure = catchThrowable(() -> grant(organizationA, stranger, MembershipRole.MEMBER));

    assertThat(failure)
        .isInstanceOf(DataIntegrityViolationException.class)
        .isNotInstanceOf(MembershipAlreadyExistsException.class);
  }

  /**
   * The repository refuses to write a membership of B inside the transaction of A, and to read
   * outside any tenant transaction: a cross-organization link cannot even be attempted.
   */
  @Test
  void theRepositoryRefusesToWorkOutsideTheTransactionOfTheOrganizationNamed() {
    Membership ofB = Membership.grant(organizationB, people.get(0), MembershipRole.OWNER);

    assertThatThrownBy(() -> transactions.run(context(organizationA), () -> memberships.add(ofB)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> memberships.add(ofB))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> memberships.find(organizationB, people.get(0)))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  @Test
  void onlyAnActiveMembershipCanBeAdded() {
    Membership revoked =
        Membership.restore(
            organizationA, people.get(3), MembershipRole.MEMBER, MembershipStatus.REVOKED);

    assertThatThrownBy(
            () -> transactions.run(context(organizationA), () -> memberships.add(revoked)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aRolledBackGrantLeavesNothing() throws SQLException {
    Throwable failure =
        catchThrowable(() ->
            transactions.run(
                context(organizationB),
                () -> {
                  memberships.add(
                      Membership.grant(organizationB, people.get(3), MembershipRole.MEMBER));
                  throw new IllegalStateException("failure after the insert");
                }));

    assertThat(failure).hasMessage("failure after the insert");
    assertThat(rows(organizationB, people.get(3))).isZero();
  }

  /**
   * Four grants of the same membership (one per connection of the test pool) are released together
   * by a barrier. Exactly one wins; the others are told the person is already a member.
   */
  @Test
  void concurrentGrantsOfTheSameMembershipEndWithExactlyOne() throws Exception {
    List<Throwable> outcomes = concurrently(4, index -> grantAction(organizationA, people.get(3)));

    assertThat(outcomes.stream().filter(outcome -> outcome == null)).hasSize(1);
    assertThat(outcomes.stream().filter(outcome -> outcome != null))
        .hasSize(3)
        .allMatch(MembershipAlreadyExistsException.class::isInstance);
    assertThat(rows(organizationA, people.get(3))).isEqualTo(1);
  }

  /** Distinct memberships never contend, even in the same organization or for the same person. */
  @Test
  void concurrentGrantsOfDistinctMembershipsAllSucceed() throws Exception {
    List<Runnable> grants =
        List.of(
            grantAction(organizationA, people.get(0)),
            grantAction(organizationA, people.get(1)),
            grantAction(organizationB, people.get(0)),
            grantAction(organizationC, people.get(0)));

    List<Throwable> outcomes = concurrently(4, grants::get);

    assertThat(outcomes).containsOnlyNulls();
    assertThat(rows(organizationA, people.get(0))).isEqualTo(1);
    assertThat(rows(organizationA, people.get(1))).isEqualTo(1);
    assertThat(rows(organizationB, people.get(0))).isEqualTo(1);
    assertThat(rows(organizationC, people.get(0))).isEqualTo(1);
  }

  @Test
  void aStoredRevokedMembershipIsReadAsRevoked() throws SQLException {
    grant(organizationB, people.get(2), MembershipRole.VIEWER);
    revokeAsSuperuser(organizationB, people.get(2));

    Membership read = find(organizationB, people.get(2));

    assertThat(read.status()).isEqualTo(MembershipStatus.REVOKED);
    assertThat(read.grantsAccess()).isFalse();
  }

  private TenantId newOrganization() {
    TenantId id = new TenantId(UUID.randomUUID());
    Organization organization =
        Organization.create(
            id,
            OrganizationName.of("Organização " + id.value()),
            OrganizationSlug.of("org-" + id.value().toString().substring(0, 13)));
    transactions.run(context(id), () -> organizations.add(organization));
    return id;
  }

  private void grant(TenantId tenant, IdentityId person, MembershipRole role) {
    transactions.run(
        context(tenant), () -> memberships.add(Membership.grant(tenant, person, role)));
  }

  private Runnable grantAction(TenantId tenant, IdentityId person) {
    return () -> grant(tenant, person, MembershipRole.MEMBER);
  }

  private Membership find(TenantId tenant, IdentityId person) {
    return transactions.read(context(tenant), () -> memberships.find(tenant, person)).orElseThrow();
  }

  /** The actor of the context is irrelevant to persistence; any identity serves. */
  private static TenantContext context(TenantId tenant) {
    return new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  }

  private interface ActionAt {
    Runnable at(int index);
  }

  /**
   * Runs {@code count} actions released together by a barrier; null for each one that succeeded.
   */
  private static List<Throwable> concurrently(int count, ActionAt actions) throws Exception {
    CyclicBarrier start = new CyclicBarrier(count);
    ExecutorService workers = Executors.newFixedThreadPool(count);
    try {
      List<Future<Throwable>> futures = new ArrayList<>();
      for (int index = 0; index < count; index++) {
        Runnable action = actions.at(index);
        futures.add(
            workers.submit(() -> {
              start.await(10, TimeUnit.SECONDS);
              return catchThrowable(action::run);
            }));
      }
      List<Throwable> outcomes = new ArrayList<>();
      for (Future<Throwable> future : futures) {
        outcomes.add(future.get(60, TimeUnit.SECONDS));
      }
      return outcomes;
    } finally {
      workers.shutdownNow();
    }
  }

  private static int rows(TenantId tenant, IdentityId person) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select count(*) from public.memberships where tenant_id = ? and identity_id = ?")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, person.value());
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getInt(1);
      }
    }
  }

  private static void revokeAsSuperuser(TenantId tenant, IdentityId person) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "update public.memberships set status = 'REVOKED', revoked_at = now()"
                    + " where tenant_id = ? and identity_id = ?")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, person.value());
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
  }
}
