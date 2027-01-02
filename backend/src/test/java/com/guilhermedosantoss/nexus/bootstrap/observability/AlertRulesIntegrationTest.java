package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.startupcheck.StartupCheckStrategy;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import org.yaml.snakeyaml.Yaml;

/**
 * A configuração de observabilidade, conferida pelas ferramentas que a leem em operação (OBS-07):
 * as mesmas imagens que {@code compose.yaml} fixa, então uma regra é provada com o Prometheus que a
 * avalia.
 *
 * <p>Um alerta que nunca dispara parece exatamente um sistema saudável. Estas regras já tiveram
 * esse defeito: recusas contadas a partir da primeira rajada não disparavam nada. Os cenários estão
 * em {@code alerts.test.yml}: cada regra dispara com o sintoma dela no momento esperado, fica
 * calada em operação saudável e se resolve depois da recuperação. O que séries sintéticas não
 * provam, que os nomes das regras são os que os componentes de fato expõem, é medido no ambiente em
 * execução (scripts/observability-alerts-demo.sh).
 */
@Tag("integration")
class AlertRulesIntegrationTest {

  private static final String DIRECTORY = "infra/observability/prometheus/";
  private static final String RULES = "alerts.yml";
  private static final String RULE_TESTS = "alerts.test.yml";
  private static final String COLLECTOR_CONFIGURATION =
      "infra/observability/otel-collector/config.yaml";

  @Test
  void everyRuleFiresOnItsSymptomAndOnlyThen() {
    String output =
        run(
            "prom/prometheus",
            List.of("promtool", "test", "rules", "/etc/prometheus/" + RULE_TESTS),
            Map.of(
                "/etc/prometheus/" + RULES, RepositoryFiles.read(DIRECTORY + RULES),
                "/etc/prometheus/" + RULE_TESTS, RepositoryFiles.read(DIRECTORY + RULE_TESTS)));

    assertThat(output).contains("SUCCESS").doesNotContain("FAILED");
  }

  /** Uma regra acrescentada sem um cenário seria um alerta que ninguém viu disparar. */
  @Test
  @SuppressWarnings("unchecked")
  void everyRuleHasAScenarioWhereItFiresAndOneWhereItDoesNot() {
    Map<String, Object> rules = new Yaml().load(RepositoryFiles.read(DIRECTORY + RULES));
    List<String> names =
        ((List<Map<String, Object>>) rules.get("groups"))
            .stream()
                .flatMap(group -> ((List<Map<String, Object>>) group.get("rules")).stream())
                .map(rule -> (String) rule.get("alert"))
                .toList();
    Map<String, Object> scenarios = new Yaml().load(RepositoryFiles.read(DIRECTORY + RULE_TESTS));
    List<Map<String, Object>> checks =
        ((List<Map<String, Object>>) scenarios.get("tests"))
            .stream()
                .flatMap(test -> ((List<Map<String, Object>>) test.get("alert_rule_test")).stream())
                .toList();

    assertThat(names).isNotEmpty().doesNotHaveDuplicates();
    assertThat(names)
        .allSatisfy(name -> {
          List<List<?>> expected =
              checks.stream()
                  .filter(check -> name.equals(check.get("alertname")))
                  .<List<?>>map(check -> (List<?>) check.get("exp_alerts"))
                  .toList();
          assertThat(expected).as("%s fires", name).anyMatch(alerts -> !alerts.isEmpty());
          assertThat(expected).as("%s stays silent", name).anyMatch(List::isEmpty);
        });
  }

  @Test
  void prometheusAndTheCollectorAcceptTheirConfiguration() {
    assertThat(
            run(
                "prom/prometheus",
                List.of("promtool", "check", "config", "/etc/prometheus/prometheus.yml"),
                Map.of(
                    "/etc/prometheus/prometheus.yml",
                    RepositoryFiles.read(DIRECTORY + "prometheus.yml"),
                    "/etc/prometheus/" + RULES,
                    RepositoryFiles.read(DIRECTORY + RULES))))
        .contains("SUCCESS");
    // Termina com 0 e não imprime nada quando o arquivo é válido; run() falha com qualquer outro
    // status.
    run(
        "otel/opentelemetry-collector-contrib",
        List.of("/otelcol-contrib", "validate", "--config=/etc/otelcol/config.yaml"),
        Map.of("/etc/otelcol/config.yaml", RepositoryFiles.read(COLLECTOR_CONFIGURATION)));
  }

  /**
   * Executa um comando de uma imagem fixada até o fim e devolve a saída dele; falha se ele falhou.
   */
  private static String run(String repository, List<String> command, Map<String, String> files) {
    try (GenericContainer<?> tool = new GenericContainer<>(pinnedImage(repository))) {
      files.forEach(
          (path, content) -> tool.withCopyToContainer(Transferable.of(content, 0444), path));
      tool.withCreateContainerCmdModifier(
              create -> create.withEntrypoint(command.toArray(String[]::new)).withCmd(List.of()))
          .withStartupCheckStrategy(new RunsToItsEnd());
      tool.start();
      String output = tool.getLogs();
      assertThat(tool.getCurrentContainerInfo().getState().getExitCodeLong())
          .as("%s: %s", String.join(" ", command), output)
          .isZero();
      return output;
    }
  }

  private static DockerImageName pinnedImage(String repository) {
    Matcher image =
        Pattern.compile("(?m)^\\s*image:\\s*(" + Pattern.quote(repository) + ":\\S+)\\s*$")
            .matcher(RepositoryFiles.read("compose.yaml"));
    assertThat(image.find()).as("%s in compose.yaml", repository).isTrue();
    return DockerImageName.parse(image.group(1));
  }

  /**
   * Espera o comando terminar, seja qual for o status de saída. A estratégia de execução única da
   * biblioteca transforma um status diferente de zero num erro de início sem a saída, e é nela que
   * o promtool diz qual cenário falhou e como.
   */
  private static final class RunsToItsEnd extends StartupCheckStrategy {

    RunsToItsEnd() {
      withTimeout(Duration.ofMinutes(1));
    }

    @Override
    public StartupStatus checkStartupState(
        com.github.dockerjava.api.DockerClient docker, String containerId) {
      return "exited".equals(getCurrentState(docker, containerId).getStatus())
          ? StartupStatus.SUCCESSFUL
          : StartupStatus.NOT_YET_KNOWN;
    }
  }
}
