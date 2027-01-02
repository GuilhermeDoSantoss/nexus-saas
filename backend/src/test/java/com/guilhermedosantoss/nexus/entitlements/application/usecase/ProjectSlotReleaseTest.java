package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Os dois passos do arquivamento na quota (PRJ-04): travar o contador é recusado por segurança
 * quando não há um, e devolver uma vaga nunca o deixa abaixo de zero. O piso em SQL está provado no
 * PostgreSQL em {@code ProjectArchivingIntegrationTest}.
 */
class ProjectSlotReleaseTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));

  private final List<String> events = new ArrayList<>();
  private Optional<Integer> counter = Optional.of(3);
  private boolean released = true;

  private final ProjectQuotaRepository quota =
      new ProjectQuotaRepository() {
        @Override
        public Optional<LockedUsage> lockUsage(TenantId tenantId) {
          assertThat(tenantId).isEqualTo(CONTEXT.tenantId());
          events.add("lock usage");
          return counter.map(count -> new LockedUsage(count, Instant.EPOCH));
        }

        @Override
        public List<PlanPeriod> planPeriods(TenantId tenantId) {
          throw new AssertionError("Releasing a slot reads no plan");
        }

        @Override
        public void addActiveProject(TenantId tenantId) {
          throw new AssertionError("Releasing a slot never adds one");
        }

        @Override
        public boolean removeActiveProject(TenantId tenantId) {
          events.add("remove one");
          return released;
        }
      };

  @Test
  void lockingTheCounterOnlyLocksIt() {
    new DefaultLockProjectQuotaUseCase(quota).execute(CONTEXT);

    assertThat(events).containsExactly("lock usage");
  }

  @Test
  void lockingFailsClosedWithoutACounter() {
    counter = Optional.empty();

    assertThatThrownBy(() -> new DefaultLockProjectQuotaUseCase(quota).execute(CONTEXT))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void releasingTakesExactlyOneSlot() {
    new DefaultReleaseProjectSlotUseCase(quota).execute(CONTEXT);

    assertThat(events).containsExactly("remove one");
  }

  @Test
  void releasingFromZeroIsADefectNeverASilentSuccess() {
    released = false;

    assertThatThrownBy(() -> new DefaultReleaseProjectSlotUseCase(quota).execute(CONTEXT))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("never goes below zero");
  }
}
