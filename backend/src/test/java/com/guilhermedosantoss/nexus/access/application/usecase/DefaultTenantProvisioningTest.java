package com.guilhermedosantoss.nexus.access.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * O contexto da criação: uma organização nova, gerada pelo servidor, para a identidade da sessão,
 * uma transação, e o mesmo contexto a que a transação está ligada.
 */
class DefaultTenantProvisioningTest {

  private final AuthenticatedIdentity creator =
      new AuthenticatedIdentity(
          new IdentityId(UUID.randomUUID()), "https://identity.test.invalid", "person");
  private final List<TenantContext> transactionsOpened = new ArrayList<>();
  private final TenantTransactionRunner runner =
      new TenantTransactionRunner() {
        @Override
        public <T> T execute(TenantContext context, Supplier<T> work) {
          transactionsOpened.add(context);
          return work.get();
        }

        @Override
        public <T> T read(TenantContext context, Supplier<T> work) {
          throw new AssertionError("provisioning writes");
        }
      };

  @Test
  void theWorkRunsInOneTransactionOfANewOrganizationForTheCreator() {
    TenantContext seen =
        new DefaultTenantProvisioning(runner).inNewTenant(creator, context -> context);

    assertThat(transactionsOpened).containsExactly(seen);
    assertThat(seen.identityId()).isEqualTo(creator.identityId());
    assertThat(seen.tenantId().value().version()).isEqualTo(4);
  }

  @Test
  void everyCallGeneratesAnotherOrganization() {
    DefaultTenantProvisioning provisioning = new DefaultTenantProvisioning(runner);
    Set<UUID> identifiers = new HashSet<>();
    for (int i = 0; i < 50; i++) {
      identifiers.add(provisioning.inNewTenant(creator, context -> context.tenantId().value()));
    }
    assertThat(identifiers).hasSize(50);
  }

  @Test
  void aCreatorAndWorkAreRequired() {
    DefaultTenantProvisioning provisioning = new DefaultTenantProvisioning(runner);
    assertThatThrownBy(() -> provisioning.inNewTenant(null, context -> context))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> provisioning.inNewTenant(creator, null))
        .isInstanceOf(NullPointerException.class);
    assertThat(transactionsOpened).isEmpty();
  }
}
