package com.guilhermedosantoss.nexus.organizations.domain.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Os invariantes do aggregate de organização ({@code ORG-01}). */
class OrganizationTest {

  private static final OrganizationName NAME = OrganizationName.of("Agência Lume Digital");
  private static final OrganizationSlug SLUG = OrganizationSlug.of("agencia-lume");

  @Test
  void aNewOrganizationIsActiveAtVersionZero() {
    TenantId id = new TenantId(UUID.randomUUID());

    Organization organization = Organization.create(id, NAME, SLUG);

    assertThat(organization.id()).isEqualTo(id);
    assertThat(organization.name()).isEqualTo(NAME);
    assertThat(organization.slug()).isEqualTo(SLUG);
    assertThat(organization.status()).isEqualTo(OrganizationStatus.ACTIVE);
    assertThat(organization.version()).isZero();
  }

  @Test
  void suspensionAndReactivationMoveBetweenTheTwoStates() {
    Organization organization = Organization.create(new TenantId(UUID.randomUUID()), NAME, SLUG);

    organization.suspend();
    assertThat(organization.status()).isEqualTo(OrganizationStatus.SUSPENDED);

    organization.reactivate();
    assertThat(organization.status()).isEqualTo(OrganizationStatus.ACTIVE);
  }

  /** Um comando repetido é visível como conflito, em vez de dar certo em silêncio. */
  @Test
  void aTransitionToTheCurrentStateIsAConflict() {
    Organization active = Organization.create(new TenantId(UUID.randomUUID()), NAME, SLUG);
    assertThatThrownBy(active::reactivate)
        .isInstanceOfSatisfying(
            InvalidOrganizationStatusTransitionException.class,
            failure -> {
              assertThat(failure.category()).isEqualTo(ErrorCategory.CONFLICT);
              assertThat(failure.code().value())
                  .isEqualTo("organization.invalid_status_transition");
            });

    active.suspend();
    assertThatThrownBy(active::suspend)
        .isInstanceOf(InvalidOrganizationStatusTransitionException.class);
    assertThat(active.status()).isEqualTo(OrganizationStatus.SUSPENDED);
  }

  /** A versão é a marca do armazenamento: o domínio nunca a avança. */
  @Test
  void aTransitionDoesNotChangeTheVersion() {
    Organization stored =
        Organization.restore(
            new TenantId(UUID.randomUUID()), NAME, SLUG, OrganizationStatus.ACTIVE, 7);

    stored.suspend();

    assertThat(stored.version()).isEqualTo(7);
  }

  @Test
  void restoreKeepsEveryStoredValue() {
    TenantId id = new TenantId(UUID.randomUUID());

    Organization stored = Organization.restore(id, NAME, SLUG, OrganizationStatus.SUSPENDED, 3);

    assertThat(stored.status()).isEqualTo(OrganizationStatus.SUSPENDED);
    assertThat(stored.version()).isEqualTo(3);
  }

  @Test
  void incompleteOrNegativeStateIsRejected() {
    TenantId id = new TenantId(UUID.randomUUID());
    assertThatThrownBy(() -> Organization.create(null, NAME, SLUG))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Organization.create(id, null, SLUG))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Organization.create(id, NAME, null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Organization.restore(id, NAME, SLUG, null, 0))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Organization.restore(id, NAME, SLUG, OrganizationStatus.ACTIVE, -1))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void equalityIsTheIdentifier() {
    TenantId id = new TenantId(UUID.randomUUID());
    Organization read = Organization.restore(id, NAME, SLUG, OrganizationStatus.ACTIVE, 1);
    Organization readLater =
        Organization.restore(
            id, OrganizationName.of("Lume"), SLUG, OrganizationStatus.SUSPENDED, 2);

    assertThat(read).isEqualTo(readLater).hasSameHashCodeAs(readLater);
    assertThat(read).isNotEqualTo(Organization.create(new TenantId(UUID.randomUUID()), NAME, SLUG));
  }

  /** Nome e slug são dados do cliente: ficam fora de tudo o que possa ir para o log. */
  @Test
  void theTextFormCarriesNoCustomerData() {
    Organization organization = Organization.create(new TenantId(UUID.randomUUID()), NAME, SLUG);

    assertThat(organization.toString()).doesNotContain("Lume").doesNotContain("agencia");
  }

  /**
   * O nome é a única configuração: muda enquanto a organização está ativa, e repeti-lo não muda
   * nada.
   */
  @Test
  void anActiveOrganizationIsRenamedAndARepeatChangesNothing() {
    Organization organization = Organization.create(new TenantId(UUID.randomUUID()), NAME, SLUG);
    OrganizationName other = OrganizationName.of("Lume Estúdio");

    assertThat(organization.rename(other)).isTrue();
    assertThat(organization.name()).isEqualTo(other);
    assertThat(organization.rename(other)).isFalse();
    assertThat(organization.slug()).isEqualTo(SLUG);
    assertThat(organization.version()).as("the store advances the version").isZero();
  }

  /** Uma organização suspensa não muda nada até ser reativada (GOV-15). */
  @Test
  void aSuspendedOrganizationCannotBeRenamed() {
    Organization organization = Organization.create(new TenantId(UUID.randomUUID()), NAME, SLUG);
    organization.suspend();

    assertThatThrownBy(() -> organization.rename(OrganizationName.of("Outro nome")))
        .isInstanceOf(OrganizationNotActiveException.class)
        .hasFieldOrPropertyWithValue("code", OrganizationNotActiveException.CODE);
    assertThat(organization.name()).isEqualTo(NAME);
  }
}
