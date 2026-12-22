package com.guilhermedosantoss.nexus.access.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Decisions of the tenant access resolver, with the membership store replaced by an in-memory table
 * ({@code ISO-06}).
 *
 * <p>Every refusal is paired with a grant for the same person or organization, so that a resolver
 * that refused everything would fail here as surely as one that granted everything. The database
 * side of the same decisions (revocation, suspension, the identity read in the same statement) is
 * proven on PostgreSQL by {@code TenantAccessResolutionIntegrationTest}.
 */
class DefaultTenantAccessResolverTest {

  private static final String ISSUER = "https://identity.test.invalid/realms/nexus";

  private static final TenantId ORGANIZATION_A = tenant();
  private static final TenantId ORGANIZATION_B = tenant();
  private static final TenantId ORGANIZATION_C = tenant();

  private final MembershipTable memberships = new MembershipTable();
  private final DefaultTenantAccessResolver resolver = new DefaultTenantAccessResolver(memberships);

  private final AuthenticatedIdentity alice = person("alice");
  private final AuthenticatedIdentity bruno = person("bruno");

  @Test
  void anActiveMembershipYieldsTheRequestedTenantTheSessionIdentityAndTheStoredRole() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);

    TenantAccess access = resolver.resolve(alice, ORGANIZATION_A);

    assertThat(access.context().tenantId()).isEqualTo(ORGANIZATION_A);
    assertThat(access.context().identityId()).isEqualTo(alice.identityId());
    assertThat(access.role()).isEqualTo(TenantRole.OWNER);
  }

  /** The store is asked about exactly this principal and this organization, nothing else. */
  @Test
  void theStoreIsAskedForTheAuthenticatedPrincipalAndTheRequestedOrganizationOnly() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);

    resolver.resolve(alice, ORGANIZATION_A);

    assertThat(memberships.queries)
        .containsExactly(new ActiveMembershipQuery(ISSUER, alice.subject(), ORGANIZATION_A));
  }

  /** One person, several organizations: each resolution carries the role of its own membership. */
  @Test
  void eachOrganizationOfOnePersonResolvesWithItsOwnRole() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);
    memberships.add(alice, ORGANIZATION_B, TenantRole.MEMBER, false);

    assertThat(resolver.resolve(alice, ORGANIZATION_A).role()).isEqualTo(TenantRole.OWNER);
    assertThat(resolver.resolve(alice, ORGANIZATION_B).role()).isEqualTo(TenantRole.MEMBER);
    assertThat(resolver.resolve(alice, ORGANIZATION_A).role())
        .as("switching back reuses nothing from the previous resolution")
        .isEqualTo(TenantRole.OWNER);
  }

  @Test
  void withoutAMembershipInTheRequestedOrganizationTheAnswerIsNotFound() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);

    assertThatThrownBy(() -> resolver.resolve(alice, ORGANIZATION_C))
        .isInstanceOfSatisfying(
            TenantNotFoundException.class,
            refused -> {
              assertThat(refused.code().value()).isEqualTo("tenant.not_found");
              assertThat(refused.category()).isEqualTo(ErrorCategory.NOT_FOUND);
              assertThat(refused.detail()).doesNotContain(ORGANIZATION_C.toString());
            });
  }

  /**
   * The OWNER of one organization gets nothing in an organization where another person is OWNER.
   */
  @Test
  void aRoleInOneOrganizationGrantsNothingInAnother() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);
    memberships.add(bruno, ORGANIZATION_B, TenantRole.OWNER, false);

    assertThatThrownBy(() -> resolver.resolve(alice, ORGANIZATION_B))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(bruno, ORGANIZATION_A))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(resolver.resolve(bruno, ORGANIZATION_B).context().identityId())
        .isEqualTo(bruno.identityId());
  }

  /** Nothing is remembered: a membership removed from the store is gone on the next call. */
  @Test
  void aMembershipThatDisappearsFromTheStoreIsRefusedOnTheNextCall() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.ADMIN, false);
    assertThat(resolver.resolve(alice, ORGANIZATION_A).role()).isEqualTo(TenantRole.ADMIN);

    memberships.remove(alice, ORGANIZATION_A);

    assertThatThrownBy(() -> resolver.resolve(alice, ORGANIZATION_A))
        .isInstanceOf(TenantNotFoundException.class);
  }

  @Test
  void anActiveMemberOfASuspendedOrganizationIsDeniedWithTheSuspensionCode() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, true);
    memberships.add(alice, ORGANIZATION_B, TenantRole.VIEWER, false);

    assertThatThrownBy(() -> resolver.resolve(alice, ORGANIZATION_A))
        .isInstanceOfSatisfying(
            TenantSuspendedException.class,
            refused -> {
              assertThat(refused.code().value()).isEqualTo("tenant.suspended");
              assertThat(refused.category()).isEqualTo(ErrorCategory.ACCESS_DENIED);
            });
    assertThat(resolver.resolve(alice, ORGANIZATION_B).role())
        .as("only the suspended organization is blocked")
        .isEqualTo(TenantRole.VIEWER);
  }

  /** A session whose identity differs from the stored one gets nothing, and the defect is loud. */
  @Test
  void aStoredIdentityDifferentFromTheSessionIdentityGrantsNothing() {
    AuthenticatedIdentity stale = new AuthenticatedIdentity(identity(), ISSUER, alice.subject());
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);

    assertThatThrownBy(() -> resolver.resolve(stale, ORGANIZATION_A))
        .isInstanceOf(IllegalStateException.class)
        .isNotInstanceOf(TenantNotFoundException.class);
  }

  /** An outage is neither a grant nor a "not found": the failure reaches the caller unchanged. */
  @Test
  void aFailureOfTheStorePropagatesUnchanged() {
    RuntimeException outage = new IllegalStateException("store unreachable");
    DefaultTenantAccessResolver failing =
        new DefaultTenantAccessResolver(query -> {
          throw outage;
        });

    assertThatThrownBy(() -> failing.resolve(alice, ORGANIZATION_A)).isSameAs(outage);
  }

  @Test
  void missingArgumentsAreRejectedBeforeTheStoreIsAsked() {
    assertThatNullPointerException().isThrownBy(() -> resolver.resolve(null, ORGANIZATION_A));
    assertThatNullPointerException().isThrownBy(() -> resolver.resolve(alice, null));
    assertThat(memberships.queries).isEmpty();
  }

  @Test
  void theResolverRequiresAMembershipStore() {
    assertThatNullPointerException().isThrownBy(() -> new DefaultTenantAccessResolver(null));
  }

  private static AuthenticatedIdentity person(String name) {
    return new AuthenticatedIdentity(identity(), ISSUER, name + "-" + UUID.randomUUID());
  }

  private static IdentityId identity() {
    return new IdentityId(UUID.randomUUID());
  }

  private static TenantId tenant() {
    return new TenantId(UUID.randomUUID());
  }

  /** Active memberships keyed by (subject, organization), plus the queries received. */
  private static final class MembershipTable implements FindActiveMembershipUseCase {

    private final Map<String, ActiveMembership> rows = new HashMap<>();
    private final List<ActiveMembershipQuery> queries = new ArrayList<>();

    void add(AuthenticatedIdentity person, TenantId tenant, TenantRole role, boolean suspended) {
      rows.put(
          key(person.subject(), tenant),
          new ActiveMembership(person.identityId(), tenant, role, suspended));
    }

    void remove(AuthenticatedIdentity person, TenantId tenant) {
      rows.remove(key(person.subject(), tenant));
    }

    @Override
    public Optional<ActiveMembership> execute(ActiveMembershipQuery query) {
      queries.add(query);
      return Optional.ofNullable(rows.get(key(query.subject(), query.tenantId())));
    }

    private static String key(String subject, TenantId tenant) {
      return subject + "|" + tenant;
    }
  }
}
