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
 * Registra o fim dos períodos pagos, uma rodada depois da outra, dentro da aplicação ({@code
 * PAY-06}).
 *
 * <p>Roda em toda instância, e nada aqui impede duas rodadas ao mesmo tempo: cada fim é registrado
 * por uma delas no banco ({@link RecordPlanExpirationUseCase}). Uma aplicação que esteve parada
 * registra, na primeira rodada, o que terminou nesse meio-tempo.
 *
 * <p><b>Uma organização nunca para as outras.</b> A falha dela é comunicada, a rodada segue, e o
 * período continua lá para ser registrado na seguinte. A rodada termina então como falha: é o que a
 * torna visível em {@code tasks_scheduled_execution_seconds}, e o framework começa a próxima do
 * mesmo jeito.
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

  /** Uma rodada. A próxima começa no intervalo configurado depois de esta terminar. */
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
   * A aplicação está fechando: nenhuma outra organização é começada, e o que falta continua por
   * fazer.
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
