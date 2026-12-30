package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * The record of a plan that ended (PAY-06), with stand-ins: what the trail says, about which
 * organization, and inside which transaction. Which periods ended, and that each one is recorded
 * once, are proven against PostgreSQL in {@code PlanExpirationIntegrationTest}.
 */
class DefaultRecordPlanExpirationUseCaseTest {

  private static final TenantId ORGANIZATION = new TenantId(UUID.randomUUID());

  private final Transactions transactions = new Transactions();
  private final List<AuditRecord> audited = new ArrayList<>();
  private List<UUID> ended = List.of();
  private int askedLimit;

  private final PlanExpirationRecords records =
      new PlanExpirationRecords() {
        @Override
        public List<TenantId> organizationsToRecord(int limit) {
          assertThat(transactions.open).as("across organizations, outside of any").isNull();
          askedLimit = limit;
          return List.of(ORGANIZATION);
        }

        @Override
        public List<UUID> record(TenantId tenantId) {
          assertThat(transactions.open).isEqualTo(tenantId);
          return ended;
        }
      };

  private final RecordPlanExpirationUseCase recordPlanExpiration =
      new DefaultRecordPlanExpirationUseCase(
          organization -> new TenantContext(organization, Optional.empty()),
          transactions,
          new DefaultRecordEndedPeriodsUseCase(
              records,
              event -> {
                assertThat(transactions.open).isEqualTo(ORGANIZATION);
                audited.add(event);
              }));

  /** Everybody who reads the trail sees it, so it has the period, and nothing about money. */
  @Test
  void theTrailNamesThePlatformAndEachPeriodThatEnded() {
    ended = List.of(UUID.randomUUID(), UUID.randomUUID());

    recordPlanExpiration.execute(ORGANIZATION);

    assertThat(audited)
        .extracting(AuditRecord::resourceId)
        .containsExactly(ended.get(0).toString(), ended.get(1).toString());
    assertThat(audited)
        .allSatisfy(event -> {
          assertThat(event.action()).isEqualTo(AuditAction.SUBSCRIPTION_EXPIRED);
          assertThat(event.action().financial()).isFalse();
          assertThat(event.bySystem()).isTrue();
          assertThat(event.context()).isEqualTo(new TenantContext(ORGANIZATION, Optional.empty()));
        });
  }

  /** Another instance recorded it, or it was interrupted: there is nothing to say. */
  @Test
  void anOrganizationWithoutAnythingToRecordIsLeftAsItIs() {
    recordPlanExpiration.execute(ORGANIZATION);

    assertThat(audited).isEmpty();
    assertThatThrownBy(() -> recordPlanExpiration.execute(null))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  void aRoundIsBounded() {
    assertThat(new DefaultFindExpiredPlansUseCase(records).execute()).containsExactly(ORGANIZATION);
    assertThat(askedLimit).isEqualTo(100);
  }

  /** Remembers which organization the open transaction belongs to. */
  private static final class Transactions implements TenantTransactionRunner {

    private TenantId open;

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      open = context.tenantId();
      try {
        return work.get();
      } finally {
        open = null;
      }
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      throw new AssertionError("Recording is not reading");
    }
  }
}
