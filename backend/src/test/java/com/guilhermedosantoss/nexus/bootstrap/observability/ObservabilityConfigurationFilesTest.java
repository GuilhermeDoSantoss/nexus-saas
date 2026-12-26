package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rules of the observability configuration that a reviewer would otherwise check by hand (OBS-04,
 * OBS-07, guidelines_observability.md sections 4, 7 and 8).
 *
 * <ul>
 *   <li>every alert names a runbook, and the runbook exists: an alert without a procedure is not
 *       created;
 *   <li>every dashboard panel states the question it answers, and dashboards have unique ids;
 *   <li>no query of a dashboard or an alert groups or filters by a high-cardinality label (tenant,
 *       identity, project, user, raw path): such a label would multiply the series per customer and
 *       expose who is who in a shared tool.
 * </ul>
 */
class ObservabilityConfigurationFilesTest {

  private static final String ALERTS = "infra/observability/prometheus/alerts.yml";
  private static final List<String> DASHBOARDS =
      List.of(
          "infra/observability/grafana/dashboards/nexus-overview.json",
          "infra/observability/grafana/dashboards/nexus-security.json",
          "infra/observability/grafana/dashboards/nexus-database-jvm.json",
          "infra/observability/grafana/dashboards/nexus-business.json");
  // Label names that would identify a customer or a resource: never a label, whatever the value.
  private static final Pattern FORBIDDEN_LABEL =
      Pattern.compile("(?i)(tenant.*|identity.*|project_?id|user.*|http_url|path)");
  // Label names in a query: those compared in a selector ({name="..."}, {name=~"..."}) and those
  // listed in a grouping (by (a, b), without (a)). Values are not label names and are not checked.
  private static final Pattern SELECTOR_LABEL =
      Pattern.compile("([a-zA-Z_][a-zA-Z0-9_]*)\\s*(=~|!~|!=|=)");
  private static final Pattern GROUPING = Pattern.compile("\\b(?:by|without)\\s*\\(([^)]*)\\)");
  private static final Pattern SELECTOR = Pattern.compile("\\{([^}]*)\\}");

  @Test
  @SuppressWarnings("unchecked")
  void everyAlertNamesARunbookThatExists() {
    Map<String, Object> rules = new Yaml().load(RepositoryFiles.read(ALERTS));
    List<Map<String, Object>> alerts = new ArrayList<>();
    for (Map<String, Object> group : (List<Map<String, Object>>) rules.get("groups")) {
      alerts.addAll((List<Map<String, Object>>) group.get("rules"));
    }

    assertThat(alerts).isNotEmpty();
    for (Map<String, Object> alert : alerts) {
      Map<String, Object> annotations = (Map<String, Object>) alert.get("annotations");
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
