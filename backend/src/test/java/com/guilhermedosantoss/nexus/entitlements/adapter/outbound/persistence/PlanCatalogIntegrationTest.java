package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The plan catalog on the real database ({@code ENT-01}): one source for the numbers, and the
 * runtime role reads it without being able to change it.
 *
 * <p>The expected catalog below is the Blueprint's (FREE: 5 active projects, no payment; PRO: 50,
 * activated by payment), written by hand. It is the bridge between documentation and database: if a
 * migration changes a limit without the documentation and this test changing with it, the build
 * fails.
 *
 * <p>The interface presents what each plan offers from a file of its own, because no route answers
 * the catalog. Its limits are compared here too: a person must not read an offer that the
 * application would not honor.
 */
@IntegrationTest
class PlanCatalogIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  private static final Map<PlanCode, Plan> DOCUMENTED_CATALOG =
      Map.of(
          PlanCode.FREE, new Plan(PlanCode.FREE, 5, false),
          PlanCode.PRO, new Plan(PlanCode.PRO, 50, true));

  /** What the pages present as the offer of each plan. */
  private static final String INTERFACE_OFFER_FILE = "frontend/src/shared/utils/plans.js";

  /** One plan of that file: its code, and the limit written first inside it. */
  private static final Pattern INTERFACE_OFFER =
      Pattern.compile("(\\w+): Object\\.freeze\\(\\{ activeProjectLimit: (\\d+),");

  @Autowired private PlanCatalog catalog;
  @Autowired private JdbcClient runtime;

  @Test
  void theRuntimeRoleReadsExactlyTheDocumentedCatalog() {
    for (PlanCode code : PlanCode.values()) {
      assertThat(catalog.find(code)).as(code.name()).contains(DOCUMENTED_CATALOG.get(code));
    }
  }

  @Test
  void theStoredCatalogHasNoPlanBeyondTheDocumentedOnes() throws SQLException {
    Map<PlanCode, Plan> stored = new HashMap<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row =
            statement.executeQuery(
                "select code, active_project_limit, requires_payment from public.plans")) {
      while (row.next()) {
        PlanCode code = PlanCode.valueOf(row.getString(1));
        stored.put(code, new Plan(code, row.getInt(2), row.getBoolean(3)));
      }
    }
    assertThat(stored).isEqualTo(DOCUMENTED_CATALOG);
  }

  /**
   * Compared with what the runtime role reads, and not with the list above, so that the file of the
   * pages follows the database. Every plan of the domain must be found: a file written in another
   * way fails here instead of leaving nothing to compare.
   */
  @Test
  void theInterfacePresentsTheLimitsOfTheStoredCatalog() {
    Map<PlanCode, Integer> presented = new HashMap<>();
    Matcher offer = INTERFACE_OFFER.matcher(RepositoryFiles.read(INTERFACE_OFFER_FILE));
    while (offer.find()) {
      presented.put(PlanCode.valueOf(offer.group(1)), Integer.parseInt(offer.group(2)));
    }

    assertThat(presented).containsOnlyKeys(PlanCode.values());
    presented.forEach((code, limit) ->
        assertThat(catalog.find(code).orElseThrow().activeProjectLimit())
            .as("limit of %s presented by %s", code, INTERFACE_OFFER_FILE)
            .isEqualTo(limit));
  }

  /** The database's list of codes and the domain's enum are the same set, in both directions. */
  @Test
  void theCodesTheDatabaseAcceptsAreTheCodesTheDomainKnows() throws SQLException {
    String definition;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row =
            statement.executeQuery(
                "select pg_get_constraintdef(oid) from pg_constraint"
                    + " where conname = 'plans_code_valid'")) {
      assertThat(row.next()).isTrue();
      definition = row.getString(1);
    }
    Matcher literal = Pattern.compile("'([A-Z_]+)'").matcher(definition);
    Set<String> accepted = new java.util.HashSet<>();
    while (literal.find()) {
      accepted.add(literal.group(1));
    }
    assertThat(accepted)
        .isEqualTo(Arrays.stream(PlanCode.values()).map(Enum::name).collect(Collectors.toSet()));
  }

  /**
   * The catalog changes only by migration: the runtime role cannot add a plan, change a limit,
   * remove a plan or empty the table, so no organization can raise its own limit through the
   * application.
   */
  @Test
  void theRuntimeRoleCannotChangeTheCatalog() {
    for (String statement :
        List.of(
            "insert into public.plans (code, active_project_limit, requires_payment)"
                + " values ('FREE', 500, false)",
            "update public.plans set active_project_limit = 500 where code = 'FREE'",
            "update public.plans set requires_payment = false where code = 'PRO'",
            "delete from public.plans where code = 'PRO'",
            "truncate public.plans")) {
      Throwable failure = catchThrowable(() -> runtime.sql(statement).update());
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(catalog.find(PlanCode.FREE)).contains(DOCUMENTED_CATALOG.get(PlanCode.FREE));
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        return sql.getSQLState();
      }
    }
    return "no SQLException in " + failure;
  }
}
