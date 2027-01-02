package com.guilhermedosantoss.nexus.audit.application.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction.IdentifierFormat;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * O catálogo de ações publicado é o catálogo do código, linha por linha e nos dois sentidos
 * (AUD-04): uma ação registrada pelo código que falte em {@code docs/architecture/AUDIT.md}, ou
 * documentada e nunca registrada, reprova o build, e também um tipo de recurso ou uma forma de
 * identificador que difira. O documento é uma entrada declarada da tarefa de teste, então editá-lo
 * executa este teste de novo.
 */
class AuditActionCatalogDocumentTest {

  private static final String DOCUMENT = "docs/architecture/AUDIT.md";
  private static final String START = "<!-- audit-action-catalog:start -->";
  private static final String END = "<!-- audit-action-catalog:end -->";

  @Test
  void theDocumentedCatalogIsTheCodesCatalog() {
    List<List<String>> table = table();
    assertThat(table.getFirst())
        .containsExactly("Ação", "Tipo de recurso", "Identificador", "Origem", "Quando");

    List<String> documented =
        table.subList(2, table.size()).stream()
            .map(row -> String.join(" ", row.get(0), row.get(1), row.get(2)))
            .toList();
    List<String> implemented =
        Arrays.stream(AuditAction.values())
            .map(action ->
                String.join(
                    " ",
                    "`" + action.code() + "`",
                    "`" + action.resourceType() + "`",
                    label(action.identifierFormat())))
            .toList();

    assertThat(documented).containsExactlyElementsOf(implemented);
  }

  private static String label(IdentifierFormat format) {
    return switch (format) {
      case UUID -> "UUID";
      case UUID_PAIR -> "UUID:UUID";
    };
  }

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
}
