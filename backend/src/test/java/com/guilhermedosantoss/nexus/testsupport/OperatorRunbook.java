package com.guilhermedosantoss.nexus.testsupport;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The SQL of an operator runbook, read from the runbook itself and executed as the database
 * administrator, the way the operator runs it ({@code IAM-05}, {@code ORG-04}).
 *
 * <p>Each block follows a {@code <!-- runbook:name -->} marker. Its {@code psql} variables ({@code
 * :'name'}) become bound parameters, in order, so a value is never pasted into the statement. A
 * change to the runbook is therefore a change to what the tests execute; every runbook read here is
 * a declared input of the integration test task.
 */
public final class OperatorRunbook {

  private static final Pattern VARIABLE = Pattern.compile(":'([a-z_]+)'");

  private final String path;

  /**
   * @param path the runbook, relative to the repository root
   */
  public OperatorRunbook(String path) {
    this.path = Objects.requireNonNull(path, "path");
  }

  /** The SQL of the block named {@code name}, as written in the runbook. */
  public String block(String name) {
    String runbook = RepositoryFiles.read(path);
    String marker = "<!-- runbook:" + name + " -->";
    int at = runbook.indexOf(marker);
    if (at < 0 || runbook.indexOf(marker, at + 1) >= 0) {
      throw new IllegalStateException("The runbook must hold exactly one block " + name);
    }
    int start = runbook.indexOf("```sql\n", at) + "```sql\n".length();
    int end = runbook.indexOf("```", start);
    return runbook.substring(start, end).strip();
  }

  /** Runs a changing block; returns the number of rows it changed. */
  public int run(String name, Map<String, Object> variables) throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = bind(administrator, block(name), variables)) {
      return statement.executeUpdate();
    }
  }

  /** Runs a query block; returns each row as the text of its columns joined by a space. */
  public List<String> query(String name, Map<String, Object> variables) throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = bind(administrator, block(name), variables);
        ResultSet rows = statement.executeQuery()) {
      List<String> result = new ArrayList<>();
      int columns = rows.getMetaData().getColumnCount();
      while (rows.next()) {
        List<String> values = new ArrayList<>();
        for (int column = 1; column <= columns; column++) {
          values.add(String.valueOf(rows.getObject(column)));
        }
        result.add(String.join(" ", values));
      }
      return result;
    }
  }

  private static PreparedStatement bind(
      Connection connection, String sql, Map<String, Object> variables) throws SQLException {
    Matcher matcher = VARIABLE.matcher(sql.replace(";", ""));
    List<Object> values = new ArrayList<>();
    StringBuilder statement = new StringBuilder();
    while (matcher.find()) {
      String name = matcher.group(1);
      if (!variables.containsKey(name)) {
        throw new IllegalArgumentException("No value for the runbook variable " + name);
      }
      values.add(variables.get(name));
      matcher.appendReplacement(statement, "?");
    }
    matcher.appendTail(statement);
    PreparedStatement prepared = connection.prepareStatement(statement.toString());
    for (int index = 0; index < values.size(); index++) {
      prepared.setObject(index + 1, values.get(index));
    }
    return prepared;
  }
}
