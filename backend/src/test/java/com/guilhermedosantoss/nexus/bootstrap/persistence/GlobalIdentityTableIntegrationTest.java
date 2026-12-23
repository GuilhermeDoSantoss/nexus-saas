package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The {@code identities} table as the runtime role meets it ({@code IAM-04}, {@code ISO-04}).
 *
 * <p>What it proves, each next to a positive control: the runtime role can register an identity and
 * resolve exactly that one through the restricted lookup, and can do nothing else with the table
 * (no read, no change, no removal, no way around the constraints). The table holds only what the
 * blueprint requires, so personal data cannot creep in without a visible change to this test.
 *
 * <p>Every statement runs as {@code nexus_app}, the role of the application, never as the owner or
 * the superuser: only that proves what the application can do.
 */
@IntegrationTest
class GlobalIdentityTableIntegrationTest {

  private static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String CHECK_VIOLATION = "23514";
  private static final String UNIQUE_VIOLATION = "23505";

  /** Positive control for everything below: register, then resolve the same identifier. */
  @Test
  void theRuntimeRoleRegistersAnIdentityAndResolvesExactlyThatOne() throws SQLException {
    String subject = newSubject();
    UUID id = UUID.randomUUID();
    try (Connection runtime = runtime()) {
      assertThat(insert(runtime, id, ISSUER, subject)).isEqualTo("00000");

      assertThat(resolve(runtime, ISSUER, subject)).isEqualTo(id);
      assertThat(resolve(runtime, ISSUER, subject.toUpperCase())).isNull();
      assertThat(resolve(runtime, ISSUER, "%")).isNull();
      assertThat(resolve(runtime, ISSUER, null)).isNull();
      assertThat(resolve(runtime, ISSUER + "/", subject)).isNull();
    }
  }

  /** No listing, search, change or removal: the table is register-only for the application. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "select count(*) from public.identities",
        "select id from public.identities where issuer = 'x'",
        "update public.identities set subject = 'taken-over'",
        "delete from public.identities",
        "truncate public.identities",
        "insert into public.identities (id, issuer, subject, created_at)"
            + " values (gen_random_uuid(), 'https://x.example', 's', now() - interval '1 year')"
      })
  void theRuntimeRoleCanDoNothingElseWithTheTable(String statement) throws SQLException {
    try (Connection runtime = runtime()) {
      assertThat(execute(runtime, statement)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /** The invariant of the table holds even for a writer that skips ON CONFLICT. */
  @Test
  void theSamePrincipalCannotBeRegisteredTwice() throws SQLException {
    String subject = newSubject();
    try (Connection runtime = runtime()) {
      assertThat(insert(runtime, UUID.randomUUID(), ISSUER, subject)).isEqualTo("00000");
      assertThat(insert(runtime, UUID.randomUUID(), ISSUER, subject)).isEqualTo(UNIQUE_VIOLATION);
      assertThat(insert(runtime, UUID.randomUUID(), "https://other.test.invalid/r", subject))
          .as("same subject, another issuer")
          .isEqualTo("00000");
    }
  }

  /** The database refuses what the domain refuses, for a writer that bypassed the domain. */
  @Test
  void theDatabaseRefusesValuesNoProviderSends() throws SQLException {
    try (Connection runtime = runtime()) {
      UUID versionOne = UUID.fromString("a8098c1a-f86e-11da-bd1a-00112444be1e");
      assertThat(insert(runtime, versionOne, ISSUER, newSubject())).isEqualTo(CHECK_VIOLATION);
      assertThat(insert(runtime, UUID.randomUUID(), "identity.example", newSubject()))
          .isEqualTo(CHECK_VIOLATION);
      assertThat(insert(runtime, UUID.randomUUID(), ISSUER, "")).isEqualTo(CHECK_VIOLATION);
      assertThat(insert(runtime, UUID.randomUUID(), ISSUER, "with space"))
          .isEqualTo(CHECK_VIOLATION);
      assertThat(insert(runtime, UUID.randomUUID(), ISSUER, "s".repeat(256)))
          .isEqualTo(CHECK_VIOLATION);
      assertThat(insert(runtime, UUID.randomUUID(), ISSUER, "s".repeat(255)))
          .as("the longest valid subject")
          .isEqualTo("00000");
    }
  }

  /**
   * Data minimization: the table holds the blueprint's columns and, since GOV-27, the display name,
   * and nothing else. E-mail is not stored; any further personal data needs its own decision and a
   * visible change here.
   */
  @Test
  void theTableHoldsOnlyTheColumnsTheBlueprintRequires() throws SQLException {
    List<String> columns = new ArrayList<>();
    try (Connection runtime = runtime();
        PreparedStatement statement =
            runtime.prepareStatement(
                """
                select attname from pg_attribute
                 where attrelid = 'public.identities'::regclass and attnum > 0
                   and not attisdropped
                 order by attnum
                """);
        ResultSet rows = statement.executeQuery()) {
      while (rows.next()) {
        columns.add(rows.getString(1));
      }
    }
    assertThat(columns).containsExactly("id", "issuer", "subject", "created_at", "display_name");
  }

  private static String insert(Connection connection, UUID id, String issuer, String subject)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "insert into public.identities (id, issuer, subject) values (?, ?, ?)")) {
      statement.setObject(1, id);
      statement.setString(2, issuer);
      statement.setString(3, subject);
      statement.executeUpdate();
      return "00000";
    } catch (SQLException failure) {
      return failure.getSQLState();
    }
  }

  private static UUID resolve(Connection connection, String issuer, String subject)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("select lookup.identity_of_principal(?, ?)")) {
      statement.setString(1, issuer);
      statement.setString(2, subject);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getObject(1, UUID.class);
      }
    }
  }

  /** Statements are constants of this class; nothing comes from input. */
  private static String execute(Connection connection, String sql) {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.execute();
      return "00000";
    } catch (SQLException failure) {
      return failure.getSQLState();
    }
  }

  private static Connection runtime() throws SQLException {
    return DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(),
        PostgresTestDatabase.RUNTIME_ROLE,
        PostgresTestDatabase.shared().runtimePassword());
  }

  private static String newSubject() {
    return "subject-" + UUID.randomUUID();
  }
}
