package com.guilhermedosantoss.nexus.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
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
 * The SQL of an operator runbook, read from the runbook itself and executed the way the runbook
 * tells the operator to run it ({@code IAM-05}, {@code ORG-04}, {@code GOV-35}).
 *
 * <p>Each block follows a {@code <!-- runbook:name -->} marker. Its {@code psql} variables ({@code
 * :'name'}) become bound parameters, so a value is never pasted into a statement. A block may hold
 * several statements; they run in one transaction, as {@code psql --single-transaction} runs them,
 * and a failure in any of them undoes all. A block runs either as the database administrator or as
 * a given login (an operator's own role), because who runs it is part of what the runbook promises.
 * A change to the runbook is therefore a change to what the tests execute; every runbook read here
 * is a declared input of the integration test task.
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

  /** Runs a changing block as the administrator; returns the rows its last statement changed. */
  public int run(String name, Map<String, Object> variables) throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      return (Integer) execute(administrator, block(name), variables, false);
    }
  }

  /**
   * Runs a query block as the administrator; returns each row of its last statement as the text of
   * its columns joined by a space.
   */
  public List<String> query(String name, Map<String, Object> variables) throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      return rows(execute(administrator, block(name), variables, true));
    }
  }

  /** Runs a query block with the given login, the way an operator runs it with their own role. */
  public List<String> queryAs(
      String login, String password, String name, Map<String, Object> variables)
      throws SQLException {
    try (Connection operator =
        DriverManager.getConnection(PostgresTestDatabase.shared().jdbcUrl(), login, password)) {
      return rows(execute(operator, block(name), variables, true));
    }
  }

  @SuppressWarnings("unchecked")
  private static List<String> rows(Object result) {
    return (List<String>) result;
  }

  // Every statement in one transaction; the result of the last one is returned: its rows for a
  // query block, its update count for a changing block.
  private static Object execute(
      Connection connection, String block, Map<String, Object> variables, boolean query)
      throws SQLException {
    connection.setAutoCommit(false);
    try {
      List<String> statements = statements(block);
      Object result = null;
      for (int index = 0; index < statements.size(); index++) {
        boolean last = index == statements.size() - 1;
        try (PreparedStatement statement = bind(connection, statements.get(index), variables)) {
          if (last && query) {
            try (ResultSet rows = statement.executeQuery()) {
              result = text(rows);
            }
          } else if (last) {
            result = statement.executeUpdate();
          } else {
            statement.execute();
          }
        }
      }
      connection.commit();
      return result;
    } catch (SQLException | RuntimeException failure) {
      connection.rollback();
      throw failure;
    }
  }

  private static List<String> text(ResultSet rows) throws SQLException {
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

  /**
   * The statements of a block: split at a semicolon that ends a line, except inside a dollar-quoted
   * body ({@code $$ ... $$}), whose semicolons belong to the body.
   */
  static List<String> statements(String block) {
    List<String> statements = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean inBody = false;
    for (String line : block.split("\n", -1)) {
      int quotes = line.split("\\$\\$", -1).length - 1;
      if (quotes % 2 == 1) {
        inBody = !inBody;
      }
      current.append(line).append('\n');
      if (!inBody && line.stripTrailing().endsWith(";")) {
        String statement = current.toString().strip();
        statements.add(statement.substring(0, statement.length() - 1));
        current.setLength(0);
      }
    }
    if (!current.toString().isBlank()) {
      statements.add(current.toString().strip());
    }
    return statements;
  }

  private static PreparedStatement bind(
      Connection connection, String sql, Map<String, Object> variables) throws SQLException {
    Matcher matcher = VARIABLE.matcher(sql);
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
