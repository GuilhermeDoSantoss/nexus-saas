package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.ProvisioningRequestRegistry;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.organization.InvalidOrganizationNameException;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.provisioning.ProvisioningFingerprint;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.InvalidIdempotencyKeyException;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * A ordem e os ramos da criação de uma organização, sem banco: primeiro o registro, depois a
 * organização, o OWNER, o plano e, por último, o evento de auditoria; uma repetição não grava nada;
 * um conflito não grava nada; uma entrada inválida nunca abre uma transação.
 */
class DefaultCreateOrganizationUseCaseTest {

  private static final String KEY = UUID.randomUUID().toString();

  private final AuthenticatedIdentity creator =
      new AuthenticatedIdentity(
          new IdentityId(UUID.randomUUID()), "https://identity.test.invalid", "person");
  private final TenantId newOrganization = new TenantId(UUID.randomUUID());
  private final List<String> steps = new ArrayList<>();
  private Optional<ProvisioningRequestRegistry.PreviousProvisioning> previous = Optional.empty();
  private boolean keyAlreadyRegistered;

  @Test
  void aFirstRequestWritesEverythingInOrderWithTheCreatorAsOwner() {
    CreatedOrganization created = useCase().execute(input(" Acme  Ltda ", "ACME"));

    assertThat(created)
        .isEqualTo(new CreatedOrganization(newOrganization, "Acme Ltda", "acme", false));
    assertThat(steps)
        .containsExactly(
            "transaction " + newOrganization,
            "register",
            "organization acme",
            "membership OWNER " + creator.identityId(),
            "free plan",
            "audit organization.provisioned organization " + newOrganization);
  }

  @Test
  void aRepeatWithTheSameCommandReturnsTheOriginalOrganizationAndWritesNothing() {
    TenantId original = new TenantId(UUID.randomUUID());
    keyAlreadyRegistered = true;
    previous = Optional.of(previousFor("Acme Ltda", "acme", original));

    CreatedOrganization replay = useCase().execute(input("Acme Ltda", "acme"));

    assertThat(replay).isEqualTo(new CreatedOrganization(original, "Acme Ltda", "acme", true));
    assertThat(steps).containsExactly("transaction " + newOrganization, "register", "lookup");
  }

  @Test
  void theSameKeyWithAnotherCommandIsAConflictAndWritesNothing() {
    keyAlreadyRegistered = true;
    previous = Optional.of(previousFor("Acme Ltda", "acme", new TenantId(UUID.randomUUID())));

    assertThatThrownBy(() -> useCase().execute(input("Acme Ltda", "acme-br")))
        .isInstanceOf(IdempotencyKeyReusedException.class);
    assertThat(steps).containsExactly("transaction " + newOrganization, "register", "lookup");
  }

  @Test
  void aRegisteredKeyTheLookupCannotFindIsADefectNotAReplay() {
    keyAlreadyRegistered = true;

    assertThatThrownBy(() -> useCase().execute(input("Acme Ltda", "acme")))
        .isInstanceOf(IllegalStateException.class);
    assertThat(steps).doesNotContain("organization acme");
  }

  @Test
  void invalidInputNeverOpensATransaction() {
    assertThatThrownBy(() -> useCase().execute(input("", "acme")))
        .isInstanceOf(InvalidOrganizationNameException.class);
    assertThatThrownBy(() ->
            useCase().execute(new CreateOrganizationInput(creator, "too-short", "Acme", "acme")))
        .isInstanceOf(InvalidIdempotencyKeyException.class);
    assertThat(steps).isEmpty();
  }

  private CreateOrganizationInput input(String name, String slug) {
    return new CreateOrganizationInput(creator, KEY, name, slug);
  }

  private static ProvisioningRequestRegistry.PreviousProvisioning previousFor(
      String name, String slug, TenantId organization) {
    return new ProvisioningRequestRegistry.PreviousProvisioning(
        ProvisioningFingerprint.of(
            com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName.of(
                name),
            com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug.of(
                slug)),
        organization);
  }

  private CreateOrganizationUseCase useCase() {
    TenantProvisioning provisioning =
        new TenantProvisioning() {
          @Override
          public <T> T inNewTenant(
              AuthenticatedIdentity identity, Function<TenantContext, T> work) {
            steps.add("transaction " + newOrganization);
            return work.apply(new TenantContext(newOrganization, identity.identityId()));
          }
        };
    ProvisioningRequestRegistry requests =
        new ProvisioningRequestRegistry() {
          @Override
          public boolean register(
              TenantContext context, IdempotencyKey key, RequestFingerprint fingerprint) {
            steps.add("register");
            return !keyAlreadyRegistered;
          }

          @Override
          public Optional<PreviousProvisioning> previous(
              TenantContext context, IdempotencyKey key) {
            steps.add("lookup");
            return previous;
          }
        };
    OrganizationRepository organizations =
        new OrganizationRepository() {
          @Override
          public void add(Organization organization) {
            steps.add("organization " + organization.slug().value());
          }

          @Override
          public Optional<Organization> findById(TenantId id) {
            throw new AssertionError("provisioning never reads an organization back");
          }

          @Override
          public java.util.OptionalLong rename(
              TenantId id,
              com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName name,
              long expectedVersion) {
            throw new AssertionError("provisioning never renames an organization");
          }
        };
    MembershipRepository memberships =
        new MembershipRepository() {
          @Override
          public void add(Membership membership) {
            steps.add("membership " + membership.role() + " " + membership.identityId());
          }

          @Override
          public Optional<Membership> find(TenantId tenantId, IdentityId identityId) {
            throw new AssertionError("provisioning never reads a membership back");
          }

          @Override
          public com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships
              lockForAdministration(TenantId tenantId, IdentityId actor, IdentityId target) {
            throw new AssertionError("provisioning never locks memberships");
          }

          @Override
          public void update(Membership membership) {
            throw new AssertionError("provisioning never updates a membership");
          }
        };
    return new DefaultCreateOrganizationUseCase(
        provisioning,
        requests,
        organizations,
        memberships,
        context -> steps.add("free plan"),
        record ->
            steps.add(
                "audit "
                    + record.action().code()
                    + " "
                    + record.resourceType()
                    + " "
                    + record.resourceId()));
  }
}
