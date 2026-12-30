package com.guilhermedosantoss.nexus.testsupport;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.postgresql.PGConnection;

/**
 * Platform operators of the organization lifecycle ({@code ORG-04}, {@code GOV-35}) as the
 * suspension runbook creates and uses them: the administrator registers an operator with the
 * runbook's own block, which creates an individual login in {@code nexus_platform_operator}; the
 * operator then runs the suspension blocks connected with that login.
 *
 * <p>Each operator gets a fresh login and a random password, so tests never share an identity. The
 * password is set through the driver's password change call, which sends it already hashed and
 * never builds SQL from it, the test counterpart of the runbook's {@code \password}.
 */
public final class PlatformOperators {

  /** Path of the runbook, relative to the repository root. */
  public static final String RUNBOOK_PATH = "docs/operations/runbooks/organization-suspension.md";

  /** The runbook whose blocks this class runs. */
  public static final OperatorRunbook RUNBOOK = new OperatorRunbook(RUNBOOK_PATH);

  private static final SecureRandom RANDOM = new SecureRandom();

  private PlatformOperators() {}

  /**
   * One registered operator.
   *
   * @param id the registry identifier, recorded as the operator of each change
   * @param handle the name shown in the history
   * @param login the operator's own PostgreSQL login
   * @param password the login's password, known only to the test
   */
  public record Operator(UUID id, String handle, String login, String password) {

    public Operator {
      Objects.requireNonNull(id, "id");
      Objects.requireNonNull(handle, "handle");
      Objects.requireNonNull(login, "login");
      Objects.requireNonNull(password, "password");
    }

    /** Runs a block of the runbook connected as this operator. */
    public List<String> run(String block, Map<String, Object> variables) throws SQLException {
      return RUNBOOK.queryAs(login, password, block, variables);
    }

    /** Suspends {@code tenant} with the runbook's suspend block. */
    public List<String> suspend(UUID tenant, String reason, String reference) throws SQLException {
      return run("suspend", Map.of("tenant_id", tenant, "reason", reason, "reference", reference));
    }

    /** Reactivates {@code tenant} with the runbook's reactivate block. */
    public List<String> reactivate(UUID tenant, String reason, String reference)
        throws SQLException {
      return run(
          "reactivate", Map.of("tenant_id", tenant, "reason", reason, "reference", reference));
    }
  }

  /**
   * Registers a new operator with the runbook's administrator block and gives its login a password.
   */
  public static Operator register() throws SQLException {
    return register(RUNBOOK);
  }

  /**
   * The same with the block of another runbook: each one puts the login in the group of what it is
   * about ({@link PaymentOperators}).
   */
  static Operator register(OperatorRunbook runbook) throws SQLException {
    String suffix = HexFormat.of().formatHex(bytes(4));
    String handle = "op-" + suffix;
    String login = "op_" + suffix;
    String row =
        runbook.query("register-operator", Map.of("handle", handle, "login", login)).getFirst();
    UUID id = UUID.fromString(row.substring(0, row.indexOf(' ')));
    String password = HexFormat.of().formatHex(bytes(24));
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      administrator
          .unwrap(PGConnection.class)
          .alterUserPassword(login, password.toCharArray(), null);
    }
    return new Operator(id, handle, login, password);
  }

  /** Disables an operator with the runbook's administrator block. */
  public static void disable(Operator operator) throws SQLException {
    RUNBOOK.run("disable-operator", Map.of("handle", operator.handle()));
  }

  private static byte[] bytes(int length) {
    byte[] bytes = new byte[length];
    RANDOM.nextBytes(bytes);
    return bytes;
  }
}
