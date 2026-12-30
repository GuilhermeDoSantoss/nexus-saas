package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * One round of the record of the plans that ended (PAY-06): one organization never stops the
 * others, and a round that left something behind does not look like one that worked. That the
 * application really runs it is proven in {@code PlanExpirationJobIntegrationTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
class PlanExpirationJobTest {

  private static final TenantId FIRST = new TenantId(UUID.randomUUID());
  private static final TenantId SECOND = new TenantId(UUID.randomUUID());
  private static final TenantId THIRD = new TenantId(UUID.randomUUID());

  private final List<TenantId> asked = new ArrayList<>();

  /** What is packaged records by itself: nobody has to remember to turn it on. */
  @Test
  void thePackagedApplicationRecordsEveryMinute() throws IOException {
    List<PropertySource<?>> packaged =
        new YamlPropertySourceLoader()
            .load("packaged application.yaml", new ClassPathResource("application.yaml"));

    assertThat(packaged)
        .singleElement()
        .satisfies(source -> {
          assertThat(source.getProperty("nexus.entitlements.expiration.enabled")).isEqualTo(true);
          assertThat(source.getProperty("nexus.entitlements.expiration.interval")).isEqualTo("1m");
        });
  }

  /** Nobody has to read a line about each plan that ends: the trail says it. */
  @Test
  void everyOrganizationFoundIsRecordedInSilence(CapturedOutput output) {
    assertThatCode(job(organization -> {})::round).doesNotThrowAnyException();

    assertThat(asked).containsExactly(FIRST, SECOND, THIRD);
    assertThat(output.getOut()).doesNotContain(FIRST.toString());
  }

  @Test
  void anOrganizationThatFailsIsReportedAndDoesNotStopTheOthers(CapturedOutput output) {
    PlanExpirationJob job =
        job(organization -> {
          if (organization.equals(SECOND)) {
            throw new IllegalStateException("synthetic failure");
          }
        });

    assertThatThrownBy(job::round)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("The end of the paid period of 1 organization(s) could not be recorded");

    assertThat(asked).containsExactly(FIRST, SECOND, THIRD);
    assertThat(output.getOut().lines())
        .anySatisfy(line ->
            assertThat(line)
                .contains("WARN", "The end of the paid period of organization " + SECOND));
    assertThat(output).contains("synthetic failure");
  }

  /** The framework reports it, and the round is measured as one that did not succeed. */
  @Test
  void aRoundThatCannotFindTheOrganizationsFails() {
    IllegalStateException failure = new IllegalStateException("synthetic failure");
    PlanExpirationJob job =
        new PlanExpirationJob(
            () -> {
              throw failure;
            },
            asked::add);

    assertThatThrownBy(job::round).isSameAs(failure);
    assertThat(asked).isEmpty();
  }

  /** The organization in hand is finished, and the others stay there for whoever comes next. */
  @Test
  void anApplicationThatIsClosingBeginsNoOtherOrganization() {
    PlanExpirationJob[] job = new PlanExpirationJob[1];
    job[0] =
        job(organization -> {
          if (organization.equals(SECOND)) {
            job[0].stop();
          }
        });

    job[0].round();
    job[0].round();

    assertThat(asked).containsExactly(FIRST, SECOND);
  }

  private PlanExpirationJob job(Consumer<TenantId> recording) {
    return new PlanExpirationJob(
        () -> List.of(FIRST, SECOND, THIRD),
        organization -> {
          asked.add(organization);
          recording.accept(organization);
        });
  }
}
