package com.guilhermedosantoss.nexus.testsupport;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/**
 * The SQL of the operator runbook for service principal links ({@code IAM-05}), read from the
 * runbook itself and executed as the database administrator, the way the operator runs it. See
 * {@link OperatorRunbook} for how blocks are found and bound.
 */
public final class ServicePrincipalLinkRunbook {

  /** Path of the runbook, relative to the repository root. */
  public static final String PATH = "docs/operations/runbooks/service-principal-link.md";

  private static final OperatorRunbook RUNBOOK = new OperatorRunbook(PATH);

  private ServicePrincipalLinkRunbook() {}

  /** The SQL of the block named {@code name}, as written in the runbook. */
  public static String block(String name) {
    return RUNBOOK.block(name);
  }

  /** Runs a changing block; returns the number of rows it changed. */
  public static int run(String name, Map<String, Object> variables) throws SQLException {
    return RUNBOOK.run(name, variables);
  }

  /** Runs a query block; returns each row as the text of its columns joined by a space. */
  public static List<String> query(String name, Map<String, Object> variables) throws SQLException {
    return RUNBOOK.query(name, variables);
  }
}
