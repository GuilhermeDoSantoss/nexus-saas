package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.StaticPage;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Regras da configuração de observabilidade que um revisor teria de conferir à mão (OBS-04, OBS-07,
 * guidelines_observability.md, seções 4, 7 e 8).
 *
 * <ul>
 *   <li>todo alerta diz qual é o runbook dele, e o runbook existe: um alerta sem procedimento não é
 *       criado;
 *   <li>todo dashboard e todo painel dizem o que respondem, e os dashboards têm ids únicos;
 *   <li>nenhuma consulta de dashboard ou de alerta agrupa ou filtra por um rótulo de alta
 *       cardinalidade (tenant, identidade, projeto, usuário, caminho bruto): um rótulo desses
 *       multiplicaria as séries por cliente e mostraria quem é quem em uma ferramenta
 *       compartilhada;
 *   <li>a taxa de erro e a latência das leituras deixam de fora toda página da interface e os
 *       arquivos delas, qualquer que seja o conteúdo do catálogo de páginas;
 *   <li>todo número de um painel diz em que valor muda de cor, e os de erro e de latência ficam
 *       vermelhos no mesmo valor em que o alerta dispara.
 * </ul>
 */
class ObservabilityConfigurationFilesTest {

  private static final String ALERTS = "infra/observability/prometheus/alerts.yml";
  static final List<String> DASHBOARDS =
      List.of(
          "infra/observability/grafana/dashboards/nexus-overview.json",
          "infra/observability/grafana/dashboards/nexus-security.json",
          "infra/observability/grafana/dashboards/nexus-database-jvm.json",
          "infra/observability/grafana/dashboards/nexus-business.json",
          "infra/observability/grafana/dashboards/nexus-payments.json");
  // Nomes de rótulo que identificariam um cliente ou um recurso: nunca um rótulo, qualquer que seja
  // o valor.
  private static final Pattern FORBIDDEN_LABEL =
      Pattern.compile("(?i)(tenant.*|identity.*|project_?id|user.*|http_url|path)");
  // Os nomes de rótulo em uma consulta: os comparados em um seletor ({name="..."}, {name=~"..."}) e
  // os listados em um agrupamento (by (a, b), without (a)). Valores não são nomes e não são
  // conferidos.
  private static final Pattern SELECTOR_LABEL =
      Pattern.compile("([a-zA-Z_][a-zA-Z0-9_]*)\\s*(=~|!~|!=|=)");
  private static final Pattern GROUPING = Pattern.compile("\\b(?:by|without)\\s*\\(([^)]*)\\)");
  private static final Pattern SELECTOR = Pattern.compile("\\{([^}]*)\\}");
  // O seletor que deixa a entrega da interface fora de um número: uri!~"<expressão>".
  private static final Pattern INTERFACE_EXCLUSION = Pattern.compile("uri!~\"([^\"]*)\"");

  @Test
  void everyAlertNamesARunbookThatExists() {
    List<Map<String, Object>> alerts = alerts();

    assertThat(alerts).isNotEmpty();
    for (Map<String, Object> alert : alerts) {
      Map<?, ?> annotations = (Map<?, ?>) alert.get("annotations");
      String runbook = (String) annotations.get("runbook_url");
      assertThat(runbook).as("runbook of %s", alert.get("alert")).isNotBlank();
      assertThat(RepositoryFiles.read(runbook)).as("runbook %s", runbook).isNotBlank();
      assertThat(labelNames((String) alert.get("expr")))
          .as("labels of %s", alert.get("alert"))
          .noneMatch(label -> FORBIDDEN_LABEL.matcher(label).matches());
    }
  }

  @Test
  void everyDashboardPanelStatesItsQuestionAndUsesOnlyBoundedLabels() {
    JsonMapper json = JsonMapper.builder().build();
    Set<String> uids = new HashSet<>();
    for (String path : DASHBOARDS) {
      JsonNode dashboard = json.readTree(RepositoryFiles.read(path));

      assertThat(uids.add(dashboard.get("uid").asString())).as("unique uid in %s", path).isTrue();
      assertThat(dashboard.get("description").asString()).as("question of %s", path).isNotBlank();
      assertThat(dashboard.get("editable").asBoolean())
          .as("%s is code, not edited", path)
          .isFalse();
      for (JsonNode panel : dashboard.get("panels")) {
        String title = panel.get("title").asString();
        assertThat(panel.get("description").asString()).as("question of %s", title).isNotBlank();
        assertThat(panel.get("targets")).as("queries of %s", title).isNotEmpty();
        for (JsonNode target : panel.get("targets")) {
          String expr = target.get("expr").asString();
          assertThat(labelNames(expr))
              .as("labels of panel %s: %s", title, expr)
              .noneMatch(label -> FORBIDDEN_LABEL.matcher(label).matches());
        }
      }
    }
    assertThat(uids).hasSize(DASHBOARDS.size());
  }

  /**
   * Sem faixas declaradas, o Grafana usa as dele: verde até 80 e vermelho daí em diante, na unidade
   * que for. Um tempo no ar de dois minutos apareceria como problema, e metade das requisições com
   * erro, como normal.
   */
  @Test
  void everyNumberSaysWhereItsColorChanges() {
    JsonMapper json = JsonMapper.builder().build();
    int numbers = 0;
    for (String path : DASHBOARDS) {
      for (JsonNode panel : json.readTree(RepositoryFiles.read(path)).get("panels")) {
        if (panel.get("type").asString().equals("stat")) {
          numbers++;
          assertThat(panel.at("/fieldConfig/defaults/thresholds/steps"))
              .as("colors of %s", panel.get("title").asString())
              .isNotEmpty();
        }
      }
    }
    assertThat(numbers).isPositive();
  }

  /**
   * O painel e o alerta mostram o mesmo número: um vermelho sem aviso, ou o contrário, confunde.
   */
  @ParameterizedTest
  @CsvSource({"Erros 5xx (%), NexusServerErrors, 100", "p95 das leituras, NexusReadLatencyHigh, 1"})
  void aNumberWithAnAlertTurnsRedWhereTheAlertFires(String title, String alert, BigDecimal scale) {
    JsonNode overview =
        JsonMapper.builder().build().readTree(RepositoryFiles.read(DASHBOARDS.getFirst()));
    List<BigDecimal> red = new ArrayList<>();
    for (JsonNode panel : overview.get("panels")) {
      if (panel.get("title").asString().equals(title)) {
        for (JsonNode step : panel.at("/fieldConfig/defaults/thresholds/steps")) {
          if (step.get("color").asString().equals("red")) {
            red.add(step.get("value").decimalValue());
          }
        }
      }
    }

    assertThat(red).hasSize(1);
    assertThat(red.getFirst()).isEqualByComparingTo(limitOf(alert).multiply(scale));
  }

  /** O valor no fim da regra, depois do último sinal de maior. */
  private static BigDecimal limitOf(String alert) {
    String expression =
        alerts().stream()
            .filter(rule -> alert.equals(rule.get("alert")))
            .map(rule -> (String) rule.get("expr"))
            .findFirst()
            .orElseThrow();
    return new BigDecimal(expression.substring(expression.lastIndexOf('>') + 1).strip());
  }

  /**
   * As páginas e os arquivos delas são servidos da imagem sem tocar o banco: continuam respondendo
   * enquanto a API falha, em milissegundos, e uma visita pede vários. Contados no total, diluiriam
   * a taxa de erro e a latência das leituras até uma queda não disparar mais o alerta. Por isso as
   * duas regras, e os dois painéis que mostram os mesmos números, os deixam de fora pelo endereço.
   * Os endereços vêm do catálogo de páginas, então uma página acrescentada a {@link StaticPage} e
   * não ao seletor falha aqui, em vez de enfraquecer o alerta em silêncio.
   */
  @Test
  void errorAndLatencyFiguresLeaveOutEveryPageOfTheInterfaceAndNothingElse() {
    List<String> inRules = interfaceExclusions(RepositoryFiles.read(ALERTS));
    JsonNode overview =
        JsonMapper.builder().build().readTree(RepositoryFiles.read(DASHBOARDS.getFirst()));
    List<String> inPanels = new ArrayList<>();
    for (JsonNode panel : overview.get("panels")) {
      for (JsonNode target : panel.get("targets")) {
        inPanels.addAll(interfaceExclusions(target.get("expr").asString()));
      }
    }

    // NexusServerErrors e NexusReadLatencyHigh, e o painel de cada um.
    assertThat(inRules).hasSize(2);
    assertThat(inPanels).hasSize(2);
    Set<String> spellings = new HashSet<>(inRules);
    spellings.addAll(inPanels);
    assertThat(spellings).as("one spelling in rules and panels").hasSize(1);

    // O Prometheus ancora a expressão de um rótulo nas duas pontas, como faz Pattern.matches.
    Pattern exclusion = Pattern.compile(spellings.iterator().next());
    for (StaticPage page : StaticPage.values()) {
      assertThat(exclusion.matcher(page.path()).matches()).as("page %s", page.path()).isTrue();
    }
    assertThat(exclusion.matcher(StaticPage.ASSETS_PATH_PATTERN).matches()).isTrue();
    // O que fica nos números: toda superfície da API, as verificações de saúde, os valores que a
    // instrumentação usa quando nenhuma rota serviu, e as séries que não têm endereço nenhum.
    assertThat(
            List.of(
                "/app/api/v1/session",
                "/app/api/v1/organizations/{organizationId}/projects",
                "/app/logout",
                "/api/v1/organizations/{organizationId}/projects",
                "/login/oauth2/code/{registrationId}",
                "/oauth2/authorization/{registrationId}",
                "/actuator/health",
                "/homepage",
                "/assets",
                "UNKNOWN",
                "NOT_FOUND",
                "REDIRECTION",
                ""))
        .noneMatch(address -> exclusion.matcher(address).matches());
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> alerts() {
    Map<String, Object> rules = new Yaml().load(RepositoryFiles.read(ALERTS));
    List<Map<String, Object>> alerts = new ArrayList<>();
    for (Map<String, Object> group : (List<Map<String, Object>>) rules.get("groups")) {
      alerts.addAll((List<Map<String, Object>>) group.get("rules"));
    }
    return alerts;
  }

  private static List<String> interfaceExclusions(String text) {
    List<String> expressions = new ArrayList<>();
    java.util.regex.Matcher exclusions = INTERFACE_EXCLUSION.matcher(text);
    while (exclusions.find()) {
      expressions.add(exclusions.group(1));
    }
    return expressions;
  }

  private static Set<String> labelNames(String expr) {
    Set<String> labels = new HashSet<>();
    java.util.regex.Matcher selectors = SELECTOR.matcher(expr);
    while (selectors.find()) {
      java.util.regex.Matcher names = SELECTOR_LABEL.matcher(selectors.group(1));
      while (names.find()) {
        labels.add(names.group(1));
      }
    }
    java.util.regex.Matcher groupings = GROUPING.matcher(expr);
    while (groupings.find()) {
      for (String label : groupings.group(1).split(",")) {
        if (!label.isBlank()) {
          labels.add(label.strip());
        }
      }
    }
    return labels;
  }
}
