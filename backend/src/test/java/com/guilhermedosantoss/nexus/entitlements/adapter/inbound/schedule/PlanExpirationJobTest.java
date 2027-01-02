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
 * Uma rodada do registro dos planos que terminaram (PAY-06): uma organização nunca para as outras,
 * e uma rodada que deixou algo para trás não parece uma que deu certo. Que a aplicação de fato a
 * executa está provado em {@code PlanExpirationJobIntegrationTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
class PlanExpirationJobTest {

  private static final TenantId FIRST = new TenantId(UUID.randomUUID());
  private static final TenantId SECOND = new TenantId(UUID.randomUUID());
  private static final TenantId THIRD = new TenantId(UUID.randomUUID());

  private final List<TenantId> asked = new ArrayList<>();

  /** O que vem no pacote registra sozinho: ninguém precisa se lembrar de ligar. */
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

  /** Ninguém precisa ler uma linha de log sobre cada plano que termina: a trilha o diz. */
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

  /** O framework o relata, e a rodada é medida como uma que não deu certo. */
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

  /** A organização em mãos é terminada, e as outras continuam lá para quem vier depois. */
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
