package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.AfterCommit;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The application's own meters, measured in the running application (OBS-02): what they count,
 * when, and with which labels.
 */
@IntegrationTest
class TelemetryIntegrationTest {

  private static final Pattern IDENTIFIER =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
  private static final Set<String> FORBIDDEN_TAG_KEYS =
      Set.of("tenant", "tenantId", "tenant_id", "identity", "identityId", "user", "project");

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private MeterRegistry meters;
  @Autowired private PlatformTransactionManager transactions;

  TelemetryIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /** Every problem answered is counted by status and code. */
  @Test
  void everyProblemIsCountedByStatusAndCode() {
    double before =
        count("nexus.http.problems", "status", "401", "code", "auth.authentication_required");

    HttpResponse<String> refused = new HttpProbe(port).get("/app/api/v1/session");

    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(
            count("nexus.http.problems", "status", "401", "code", "auth.authentication_required"))
        .isEqualTo(before + 1);
  }

  /** A committed organization provisioning is counted once, by its audited action. */
  @Test
  void aCommittedBusinessOperationIsCountedByItsAuditedAction() {
    double before = count("nexus.audit.events", "action", "organization.provisioned");
    BrowserSession owner = new BrowserSession(port);
    owner.signIn(identityProvider, "telemetry-" + UUID.randomUUID());
    owner.get(BrowserSession.SESSION_PATH);

    HttpResponse<String> created =
        owner.send(
            "POST",
            "/app/api/v1/organizations",
            Map.of(
                BrowserSession.CSRF_HEADER,
                owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
                "Idempotency-Key",
                UUID.randomUUID().toString()),
            "{\"name\":\"Telemetria\",\"slug\":\"telemetria-"
                + UUID.randomUUID().toString().substring(0, 8)
                + "\"}");

    assertThat(created.statusCode()).isEqualTo(201);
    assertThat(count("nexus.audit.events", "action", "organization.provisioned"))
        .isEqualTo(before + 1);
  }

  /**
   * The after-commit hook behind the business metric runs on commit and never on rollback, with the
   * application's real transaction manager.
   */
  @Test
  void anActionScheduledAfterCommitRunsOnCommitAndNeverOnRollback() {
    TransactionTemplate template = new TransactionTemplate(transactions);
    AtomicInteger runs = new AtomicInteger();

    template.executeWithoutResult(status -> AfterCommit.run(runs::incrementAndGet));
    assertThat(runs).hasValue(1);

    template.executeWithoutResult(status -> {
      AfterCommit.run(runs::incrementAndGet);
      status.setRollbackOnly();
    });
    assertThat(runs).hasValue(1);

    assertThat(AfterCommit.run(runs::incrementAndGet)).isFalse();
    assertThat(runs).hasValue(1);
  }

  /**
   * Cardinality guard over every meter the application registered so far (the whole suite shares
   * this context): no tag names a tenant, identity, user or project, and no tag value is an
   * identifier. Routes are templates, never paths with real ids.
   */
  @Test
  void noMeterIsLabelledByTenantIdentityOrIdentifier() {
    new HttpProbe(port).get("/app/api/v1/organizations/" + UUID.randomUUID());

    for (Meter meter : meters.getMeters()) {
      for (Tag tag : meter.getId().getTags()) {
        assertThat(FORBIDDEN_TAG_KEYS)
            .as("tag key of %s", meter.getId().getName())
            .doesNotContain(tag.getKey());
        assertThat(IDENTIFIER.matcher(tag.getValue()).find())
            .as("identifier in tag %s=%s of %s", tag.getKey(), tag.getValue(), meter.getId())
            .isFalse();
      }
    }
  }

  private double count(String name, String... tags) {
    Counter counter = meters.find(name).tags(tags).counter();
    return counter == null ? 0 : counter.count();
  }
}
