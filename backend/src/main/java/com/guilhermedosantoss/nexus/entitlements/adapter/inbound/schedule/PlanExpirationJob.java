package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.schedule;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.FindExpiredPlansUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordPlanExpirationUseCase;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Records the end of the paid periods, one round after the other, inside the application ({@code
 * PAY-06}).
 *
 * <p>It runs in every instance, and nothing here prevents two rounds at the same time: each end is
 * recorded by one of them in the database ({@link RecordPlanExpirationUseCase}). An application
 * that was stopped records, in its first round, what ended in the meantime.
 *
 * <p><b>One organization never stops the others.</b> Its failure is reported, the round goes on,
 * and its period is still there to be recorded in the next one. The round then ends as failed: that
 * is what makes it visible in {@code tasks_scheduled_execution_seconds}, and the framework begins
 * the next one all the same.
 */
@Component
@ConditionalOnProperty(name = "nexus.entitlements.expiration.enabled", havingValue = "true")
class PlanExpirationJob {

  private static final Logger LOG = LoggerFactory.getLogger(PlanExpirationJob.class);

  private final FindExpiredPlansUseCase findExpiredPlans;
  private final RecordPlanExpirationUseCase recordPlanExpiration;

  private volatile boolean stopping;

  PlanExpirationJob(
      FindExpiredPlansUseCase findExpiredPlans, RecordPlanExpirationUseCase recordPlanExpiration) {
    this.findExpiredPlans = Objects.requireNonNull(findExpiredPlans, "findExpiredPlans");
    this.recordPlanExpiration =
        Objects.requireNonNull(recordPlanExpiration, "recordPlanExpiration");
  }

  /** One round. The next one begins the configured interval after this one ends. */
  @Scheduled(fixedDelayString = "${nexus.entitlements.expiration.interval}")
  void round() {
    int failures = 0;
    for (TenantId organization : findExpiredPlans.execute()) {
      if (stopping) {
        return;
      }
      if (!recorded(organization)) {
        failures++;
      }
    }
    if (failures > 0) {
      throw new IllegalStateException(
          "The end of the paid period of " + failures + " organization(s) could not be recorded");
    }
  }

  /**
   * The application is closing: no other organization is begun, and what is left stays to be done.
   */
  @EventListener(ContextClosedEvent.class)
  void stop() {
    stopping = true;
  }

  private boolean recorded(TenantId organization) {
    try {
      recordPlanExpiration.execute(organization);
      return true;
    } catch (RuntimeException failure) {
      LOG.warn(
          "The end of the paid period of organization {} could not be recorded",
          organization,
          failure);
      return false;
    }
  }
}
