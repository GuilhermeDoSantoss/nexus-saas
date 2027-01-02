package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Action;
import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Caller;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A matriz de autorização publicada para as pessoas ({@code
 * docs/security/AUTHORIZATION_EVIDENCE.md}) diz exatamente o que {@link
 * AuthorizationBoundaryHttpIntegrationTest} prova ({@code ACC-05}).
 *
 * <p>Os dois leem {@link AuthorizationBoundaryExpectations}: a suíte HTTP contra a aplicação em
 * execução, e este teste contra o documento. Uma célula mudada num lugar só falha aqui, então o
 * documento não pode afirmar uma resposta que nenhum teste confere, e uma decisão não pode mudar no
 * código sem a evidência publicada mudar junto. O documento é uma entrada declarada da tarefa
 * ({@code readsRepositoryFiles}), então um resultado em cache nunca sobrevive a uma edição dele.
 */
class AuthorizationEvidenceDocumentTest {

  private static final String DOCUMENT = "docs/security/AUTHORIZATION_EVIDENCE.md";
  private static final String START = "<!-- authorization-matrix:start -->";
  private static final String END = "<!-- authorization-matrix:end -->";

  /** Os títulos das colunas do documento, na ordem de {@link Caller}. */
  private static final List<String> HEADINGS =
      List.of(
          "OWNER",
          "ADMIN",
          "MANAGER",
          "MEMBER",
          "VIEWER",
          "Fora",
          "Revogado",
          "Suspensa",
          "Anônimo",
          "SP vinc.",
          "SP s/ vínc.",
          "SP s/ escopo");

  @Test
  void thePublishedMatrixIsTheOracleOfTheHttpSuiteCellByCell() {
    List<List<String>> table = table();

    assertThat(table.getFirst()).containsExactlyElementsOf(withRoute(HEADINGS));
    assertThat(HEADINGS).hasSize(Caller.values().length);

    Map<String, List<String>> rows = new LinkedHashMap<>();
    for (List<String> row : table.subList(2, table.size())) {
      assertThat(rows.put(row.getFirst(), row.subList(1, row.size())))
          .as("route listed twice: " + row.getFirst())
          .isNull();
    }
    assertThat(rows.keySet())
        .containsExactlyElementsOf(
            Arrays.stream(Action.values()).map(action -> "`" + action.route() + "`").toList());
    for (Action action : Action.values()) {
      List<String> published = rows.get("`" + action.route() + "`");
      List<String> expected =
          Arrays.stream(Caller.values())
              .map(caller -> AuthorizationBoundaryExpectations.expected(action, caller).label())
              .toList();
      assertThat(published).as(action.route()).containsExactlyElementsOf(expected);
    }
  }

  /** As linhas da tabela marcada, cada uma dividida em células sem espaços nas pontas. */
  private static List<List<String>> table() {
    String document = RepositoryFiles.read(DOCUMENT);
    int start = document.indexOf(START);
    int end = document.indexOf(END);
    assertThat(start).as("start marker").isNotNegative();
    assertThat(end).as("end marker").isGreaterThan(start);
    List<List<String>> rows = new ArrayList<>();
    for (String line : document.substring(start + START.length(), end).strip().split("\n")) {
      String content = line.strip();
      assertThat(content).as("table line").startsWith("|").endsWith("|");
      rows.add(
          Arrays.stream(content.substring(1, content.length() - 1).split("\\|"))
              .map(String::strip)
              .toList());
    }
    return rows;
  }

  private static List<String> withRoute(List<String> headings) {
    List<String> all = new ArrayList<>();
    all.add("Rota");
    all.addAll(headings);
    return all;
  }
}
