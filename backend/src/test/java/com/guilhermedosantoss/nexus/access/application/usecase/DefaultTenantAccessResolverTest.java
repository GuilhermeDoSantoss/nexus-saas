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
 * As decisões do resolvedor de acesso à organização, com o armazenamento de memberships trocado por
 * uma tabela em memória ({@code ISO-06}).
 *
 * <p>Toda recusa vem com uma concessão para a mesma pessoa ou organização, então um resolvedor que
 * recusasse tudo falharia aqui tanto quanto um que concedesse tudo. O lado do banco nas mesmas
 * decisões (revogação, suspensão, a identidade lida no mesmo comando) está provado no PostgreSQL
 * por {@code TenantAccessResolutionIntegrationTest}.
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

  /**
   * O armazenamento é perguntado exatamente sobre este principal e esta organização, e mais nada.
   */
  @Test
  void theStoreIsAskedForTheAuthenticatedPrincipalAndTheRequestedOrganizationOnly() {
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);

    resolver.resolve(alice, ORGANIZATION_A);

    assertThat(memberships.queries)
        .containsExactly(new ActiveMembershipQuery(ISSUER, alice.subject(), ORGANIZATION_A));
  }

  /** Uma pessoa, várias organizações: cada resolução leva o papel da própria membership. */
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

  /** O OWNER de uma organização não recebe nada numa organização em que o OWNER é outra pessoa. */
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

  /** Nada é lembrado: uma membership retirada do armazenamento some na chamada seguinte. */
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

  /** Uma sessão cuja identidade difere da gravada não recebe nada, e o defeito aparece. */
  @Test
  void aStoredIdentityDifferentFromTheSessionIdentityGrantsNothing() {
    AuthenticatedIdentity stale = new AuthenticatedIdentity(identity(), ISSUER, alice.subject());
    memberships.add(alice, ORGANIZATION_A, TenantRole.OWNER, false);

    assertThatThrownBy(() -> resolver.resolve(stale, ORGANIZATION_A))
        .isInstanceOf(IllegalStateException.class)
        .isNotInstanceOf(TenantNotFoundException.class);
  }

  /**
   * Uma indisponibilidade não é uma concessão nem um "não encontrado": a falha chega a quem chama
   * sem mudança.
   */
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

  /** As memberships ativas por (subject, organização), mais as consultas recebidas. */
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
