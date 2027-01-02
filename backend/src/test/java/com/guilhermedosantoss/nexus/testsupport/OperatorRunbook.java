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
 * O SQL de um roteiro operacional, lido do próprio roteiro e executado do modo como ele manda o
 * operador executar ({@code IAM-05}, {@code ORG-04}, {@code GOV-35}).
 *
 * <p>Cada bloco vem depois de um marcador {@code <!-- runbook:name -->}. As variáveis {@code psql}
 * dele ({@code :'name'}) viram parâmetros ligados, então um valor nunca é colado num comando. Um
 * bloco pode ter vários comandos; eles rodam numa transação só, como {@code psql
 * --single-transaction} os roda, e uma falha em qualquer um desfaz todos. Um bloco roda como o
 * administrador do banco ou com um login informado (a role do próprio operador), porque quem o
 * executa faz parte do que o roteiro promete. Uma mudança no roteiro é, portanto, uma mudança no
 * que os testes executam; todo roteiro lido aqui é uma entrada declarada da tarefa de testes de
 * integração.
 */
public final class OperatorRunbook {

  private static final Pattern VARIABLE = Pattern.compile(":'([a-z_]+)'");

  private final String path;

  /**
   * @param path o roteiro, relativo à raiz do repositório
   */
  public OperatorRunbook(String path) {
    this.path = Objects.requireNonNull(path, "path");
  }

  /** O SQL do bloco chamado {@code name}, como está escrito no roteiro. */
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

  /**
   * Roda um bloco que muda dados como o administrador; devolve quantas linhas o último comando dele
   * mudou.
   */
  public int run(String name, Map<String, Object> variables) throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      return (Integer) execute(administrator, block(name), variables, false);
    }
  }

  /**
   * Roda um bloco de consulta como o administrador; devolve cada linha do último comando dele como
   * o texto das colunas, unidas por um espaço.
   */
  public List<String> query(String name, Map<String, Object> variables) throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      return rows(execute(administrator, block(name), variables, true));
    }
  }

  /**
   * Roda um bloco de consulta com o login informado, do modo como um operador o roda com a própria
   * role.
   */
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

  // Todos os comandos numa transação; é devolvido o resultado do último: as linhas dele num bloco
  // de consulta, a contagem de mudanças num bloco que muda dados.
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
   * Os comandos de um bloco: separados num ponto e vírgula que termina uma linha, menos dentro de
   * um corpo entre cifrões duplos, cujos pontos e vírgulas pertencem ao corpo.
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
