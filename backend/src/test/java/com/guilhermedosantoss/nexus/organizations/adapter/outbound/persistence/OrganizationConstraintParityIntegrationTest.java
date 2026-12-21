package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.domain.organization.InvalidOrganizationNameException;
import com.guilhermedosantoss.nexus.organizations.domain.organization.InvalidOrganizationSlugException;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/**
 * The domain and the database agree on what a valid organization name and slug are ({@code
 * ORG-01}).
 *
 * <p>The rules exist twice: in {@link OrganizationName} and {@link OrganizationSlug}, and in the
 * {@code tenants_name_valid} and {@code tenants_slug_valid} constraints. If the database accepted
 * more, a row written by any other path could not be read back by the application; if it accepted
 * less, the domain would approve values the database then rejects as a server error. Each candidate
 * below is offered to both sides, and the two answers must be identical.
 *
 * <p>The database side inserts each candidate as the container superuser inside one transaction,
 * under a savepoint per candidate, and rolls everything back: nothing is left behind, and Row-Level
 * Security (which the superuser bypasses) plays no part in the comparison.
 */
@IntegrationTest
class OrganizationConstraintParityIntegrationTest {

  private static final String CHECK_VIOLATION = "23514";

  private static final List<String> NAMES =
      List.of(
          "Agência Lume Digital Ltda.",
          "Café & Cia",
          "Ação Social Ñandú",
          "株式会社ネクサス",
          "\uD83D\uDE00".repeat(150),
          "\uD83D\uDE00".repeat(151),
          "á".repeat(150),
          "á".repeat(151),
          "X",
          "",
          " ",
          " Acme",
          "Acme ",
          "Acme  Corp",
          "Acme\tCorp",
          "Acme\nCorp",
          "Acme\u00a0Corp",
          "Acme\u2003Corp",
          "Acme\u3000Corp",
          "Acme\u2028Corp",
          "Acme\u0085Corp",
          "Acme\u0007Corp",
          "Acme\u001bCorp",
          "Acme\u007fCorp",
          "Acme\u0080Corp",
          "Acme\u009fCorp",
          "Acme\u202aCorp",
          "Acme\u202eCorp",
          "Acme\u2066Corp",
          "Acme\u2069Corp",
          "Acme\u200bCorp",
          "Cafe\u0301",
          "Café");

  private static final List<String> SLUGS =
      List.of(
          "abc",
          "agencia-lume",
          "3m-brasil",
          "123",
          "a".repeat(63),
          "a".repeat(64),
          "ab",
          "",
          "-abc",
          "abc-",
          "a--b",
          "ab_c",
          "ab c",
          " abc",
          "ABC",
          "agência",
          "a.bc",
          "abc\n");

  @Test
  void theDatabaseAcceptsExactlyTheNamesTheDomainAccepts() throws SQLException {
    assertParity(
        NAMES,
        name -> accepts(() -> new OrganizationName(name), InvalidOrganizationNameException.class),
        "insert into public.tenants (id, slug, name) values (?, 'parity-name', ?)",
        "tenants_name_valid");
  }

  @Test
  void theDatabaseAcceptsExactlyTheSlugsTheDomainAccepts() throws SQLException {
    assertParity(
        SLUGS,
        slug -> accepts(() -> new OrganizationSlug(slug), InvalidOrganizationSlugException.class),
        "insert into public.tenants (id, slug, name) values (?, ?, 'Parity')",
        "tenants_slug_valid");
  }

  private static void assertParity(
      List<String> candidates, Predicate<String> domain, String insert, String constraint)
      throws SQLException {
    Map<String, Boolean> domainAnswers = new LinkedHashMap<>();
    Map<String, Boolean> databaseAnswers = new LinkedHashMap<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      superuser.setAutoCommit(false);
      try {
        for (String candidate : candidates) {
          String label = visible(candidate);
          domainAnswers.put(label, domain.test(candidate));
          databaseAnswers.put(label, databaseAccepts(superuser, insert, candidate, constraint));
        }
      } finally {
        superuser.rollback();
      }
    }
    assertThat(databaseAnswers).containsExactlyEntriesOf(domainAnswers);
    // Both sides must accept something and reject something, or the comparison proves nothing.
    assertThat(domainAnswers).containsValue(true).containsValue(false);
  }

  /**
   * True when the row is accepted; false only for a violation of the constraint under test. Any
   * other failure is not an answer to the question and fails the test.
   */
  private static boolean databaseAccepts(
      Connection connection, String insert, String candidate, String constraint)
      throws SQLException {
    Savepoint savepoint = connection.setSavepoint();
    try (PreparedStatement statement = connection.prepareStatement(insert)) {
      statement.setObject(1, UUID.randomUUID());
      statement.setString(2, candidate);
      statement.executeUpdate();
      return true;
    } catch (SQLException rejected) {
      if (CHECK_VIOLATION.equals(rejected.getSQLState())
          && rejected.getMessage().contains(constraint)) {
        return false;
      }
      throw rejected;
    } finally {
      connection.rollback(savepoint);
    }
  }

  private static boolean accepts(
      Runnable construction, Class<? extends RuntimeException> rejection) {
    try {
      construction.run();
      return true;
    } catch (RuntimeException failure) {
      assertThat(failure).isInstanceOf(rejection);
      return false;
    }
  }

  /** Readable label for the assertion report: invisible characters are shown as code points. */
  private static String visible(String candidate) {
    StringBuilder label = new StringBuilder();
    candidate
        .codePoints()
        .limit(24)
        .forEach(codePoint -> {
          if (codePoint < 0x21 || (codePoint >= 0x7f && codePoint <= 0xa0) || codePoint > 0x7e) {
            label.append(String.format("<U+%04X>", codePoint));
          } else {
            label.appendCodePoint(codePoint);
          }
        });
    int length = candidate.codePointCount(0, candidate.length());
    return label + (length > 24 ? "...(" + length + ")" : "") + "#" + candidate.hashCode();
  }
}
