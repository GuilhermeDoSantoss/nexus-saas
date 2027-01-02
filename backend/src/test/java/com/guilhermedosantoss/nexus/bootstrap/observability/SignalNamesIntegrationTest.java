package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.autoconfigure.PropertiesMeterFilter;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O que os alertas e os painéis perguntam existe na aplicação, com o mesmo nome e os mesmos valores
 * de rótulo, desde a subida.
 *
 * <p>Uma regra sobre uma métrica que mudou de nome, ou sobre um desfecho escrito errado, nunca
 * dispara, e isso se parece exatamente com um sistema saudável: os cenários sintéticos do {@code
 * promtool} continuam passando, porque inventam as séries que a regra espera. Aqui a pergunta é
 * feita ao registro de métricas da aplicação em execução.
 *
 * <p>Os nomes são conferidos para as métricas próprias ({@code nexus_*}); os das métricas do
 * framework, pelo laboratório ({@code scripts/observability-demo.sh}), contra a pilha em execução.
 * As faixas de um percentil são conferidas aqui para todas.
 */
@IntegrationTest
class SignalNamesIntegrationTest {

  private static final String ALERTS = "infra/observability/prometheus/alerts.yml";

  // Um nome de métrica nossa e, se houver, o seletor que vem junto dele.
  private static final Pattern USE = Pattern.compile("\\b(nexus_[a-z_]+)(?:\\{([^}]*)\\})?");
  private static final Pattern CONDITION =
      Pattern.compile("([a-z_]+)\\s*(?:=~|!~|!=|=)\\s*\"([^\"]*)\"");

  // O tempo de que um painel calcula um percentil, sem o sufixo que o Prometheus acrescenta.
  private static final Pattern PERCENTILE = Pattern.compile("\\b([a-z_]+)_seconds_bucket\\b");

  /**
   * A rotina da reconciliação fica desligada nos testes, e com ela o seu contador. Os valores são
   * os que ela registra ({@code PaymentReconciliationJobTest}).
   */
  private static final String CHECKS = "nexus_payments_checks_total";

  @Autowired private MeterRegistry meters;
  @Autowired private PropertiesMeterFilter configuredRanges;

  private static final String PROBLEMS = "nexus_http_problems_total";
  private static final String ERROR_CATALOG = "docs/api/ERROR_CATALOG.md";
  private static final Pattern CATALOG_CODE =
      Pattern.compile("^\\| `([a-z_]+\\.[a-z_]+)`", Pattern.MULTILINE);

  /** Uma regra só pode perguntar por uma série que exista antes do primeiro evento. */
  @Test
  void everySignalOfAnAlertExistsFromTheStart() {
    // O próprio leitor quebrado não encontraria nada, e nada falharia.
    assertThat(assertAnswered(alerts(), signals())).isGreaterThan(10);
  }

  /**
   * Um painel também pode mostrar um erro de negócio, que só ganha série quando acontece pela
   * primeira vez ({@code ProblemLogger}): desses, vale o catálogo publicado.
   */
  @Test
  void everySignalOfAPanelExistsOrIsInTheErrorCatalog() {
    Map<String, Map<String, Set<String>>> signals = signals();
    Matcher codes = CATALOG_CODE.matcher(RepositoryFiles.read(ERROR_CATALOG));
    while (codes.find()) {
      signals.get(PROBLEMS).get("code").add(codes.group(1));
    }

    assertThat(assertAnswered(panels(), signals)).isGreaterThan(30);
  }

  /**
   * Um percentil só existe se a métrica for publicada em faixas de tempo. As métricas do framework
   * saem sem faixa nenhuma até o {@code application.yaml} as pedir, e o painel mostraria apenas uma
   * linha vazia, igual à de um sistema sem tráfego.
   */
  @Test
  void everyPercentileOfAPanelHasRangesToBeCalculatedFrom() {
    Set<String> measured = new HashSet<>();
    for (String question : panels()) {
      Matcher percentile = PERCENTILE.matcher(question);
      while (percentile.find()) {
        measured.add(percentile.group(1));
      }
    }

    // O servidor HTTP e o pool de conexões; as próprias são conferidas com o nome, acima.
    measured.removeIf(name -> name.startsWith("nexus_"));
    assertThat(measured).hasSizeGreaterThanOrEqualTo(3);
    assertThat(measured).allMatch(this::isPublishedInRanges);
  }

  private boolean isPublishedInRanges(String inPrometheus) {
    Meter.Id id =
        new Meter.Id(inPrometheus.replace('_', '.'), Tags.empty(), null, null, Meter.Type.TIMER);
    return configuredRanges
        .configure(id, DistributionStatisticConfig.DEFAULT)
        .isPublishingHistogram();
  }

  /** Quantas vezes uma métrica nossa é perguntada, todas elas com resposta. */
  private static int assertAnswered(
      List<String> questions, Map<String, Map<String, Set<String>>> signals) {
    int uses = 0;
    for (String question : questions) {
      Matcher use = USE.matcher(question);
      while (use.find()) {
        uses++;
        assertThat(signals).as("asked by %s", question).containsKey(use.group(1));
        Map<String, Set<String>> labels = signals.get(use.group(1));
        Matcher condition = CONDITION.matcher(use.group(2) == null ? "" : use.group(2));
        while (condition.find()) {
          assertThat(labels).as("labels of %s", use.group()).containsKey(condition.group(1));
          // O texto do PromQL escreve \\ para uma barra.
          for (String expected : condition.group(2).replace("\\\\", "\\").split("\\|")) {
            assertThat(labels.get(condition.group(1)))
                .as("%s of %s in %s", expected, condition.group(1), use.group())
                .anyMatch(value -> value.matches(expected));
          }
        }
      }
    }
    return uses;
  }

  @SuppressWarnings("unchecked")
  private static List<String> alerts() {
    List<String> questions = new ArrayList<>();
    Map<String, Object> rules = new Yaml().load(RepositoryFiles.read(ALERTS));
    for (Map<String, Object> group : (List<Map<String, Object>>) rules.get("groups")) {
      for (Map<String, Object> rule : (List<Map<String, Object>>) group.get("rules")) {
        questions.add((String) rule.get("expr"));
      }
    }
    return questions;
  }

  private static List<String> panels() {
    List<String> questions = new ArrayList<>();
    JsonMapper json = JsonMapper.builder().build();
    for (String path : ObservabilityConfigurationFilesTest.DASHBOARDS) {
      for (JsonNode panel : json.readTree(RepositoryFiles.read(path)).get("panels")) {
        for (JsonNode target : panel.get("targets")) {
          questions.add(target.get("expr").asString());
        }
      }
    }
    return questions;
  }

  /** Cada série própria com o nome que o Prometheus lhe dá, e os valores que cada rótulo já tem. */
  private Map<String, Map<String, Set<String>>> signals() {
    Map<String, Map<String, Set<String>>> signals = new HashMap<>();
    for (Meter meter : meters.getMeters()) {
      String name = meter.getId().getName();
      if (name.startsWith("nexus.") && !name.endsWith(".histogram")) {
        for (String signal : inPrometheus(meter)) {
          Map<String, Set<String>> labels = signals.computeIfAbsent(signal, any -> new HashMap<>());
          for (Tag tag : meter.getId().getTags()) {
            labels.computeIfAbsent(tag.getKey(), any -> new HashSet<>()).add(tag.getValue());
          }
        }
      }
    }
    Set<String> outcomes =
        Arrays.stream(ConfirmationOutcome.values())
            .map(outcome -> outcome.name().toLowerCase(Locale.ROOT))
            .collect(Collectors.toCollection(HashSet::new));
    outcomes.add("failed");
    signals.putIfAbsent(CHECKS, Map.of("outcome", outcomes));
    return signals;
  }

  /**
   * Como o collector traduz cada tipo de métrica: o nome, a unidade e o que o tipo tem. As faixas
   * de um tempo só existem quando quem o mede as declara: sem elas, um percentil no painel ficaria
   * vazio para sempre.
   */
  private static List<String> inPrometheus(Meter meter) {
    String name = meter.getId().getName().replace('.', '_');
    return switch (meter.getId().getType()) {
      case COUNTER -> List.of(name + "_total");
      case TIMER -> {
        List<String> series =
            new ArrayList<>(
                List.of(name + "_seconds_count", name + "_seconds_sum", name + "_max_seconds"));
        if (meter instanceof Timer timer && timer.takeSnapshot().histogramCounts().length > 0) {
          series.add(name + "_seconds_bucket");
        }
        yield series;
      }
      default -> List.of(name);
    };
  }
}
