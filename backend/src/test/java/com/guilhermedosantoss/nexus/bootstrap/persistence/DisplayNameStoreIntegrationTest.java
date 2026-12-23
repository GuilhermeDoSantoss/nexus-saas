package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Array;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The display name store ({@code GOV-27}, ADR-015) in PostgreSQL, as the roles meet it.
 *
 * <p>Three groups. The catalog: the writer role, its schema and its single function are exactly
 * what ADR-015 allows, because the generic tenant verifier only scans {@code public}. The write: as
 * the runtime role, through the function only, the display name of exactly one issuer and subject
 * changes and nothing else, and the runtime role still cannot read or update identities. The read:
 * {@code lookup.display_names} answers only for active members of the organization of the
 * transaction.
 */
@IntegrationTest
class DisplayNameStoreIntegrationTest {

  private static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String CHECK_VIOLATION = "23514";

  @Autowired
  DisplayNameStoreIntegrationTest(DataSource migratedApplicationDatabase) {
    // Injected only so that the application context, and therefore the migrations, start first.
  }

  // ------------------------------------------------------------------------------- the catalog

  /** The writer cannot log in, escalate or bypass policies; only the migrator may assume it. */
  @Test
  void theWriterRoleIsALockedDownOwnerRole() throws SQLException {
    assertThat(
            superuserText(
                "select rolcanlogin || ' ' || rolsuper || ' ' || rolbypassrls || ' ' ||"
                    + " rolcreaterole || ' ' || rolcreatedb from pg_roles where rolname = ?",
                PostgresTestDatabase.PROFILE_WRITER_ROLE))
        .containsExactly("false false false false false");
    assertThat(
            superuserText(
                "select m.rolname || ' admin=' || a.admin_option || ' inherit=' || a.inherit_option"
                    + " || ' set=' || a.set_option from pg_auth_members a"
                    + " join pg_roles r on r.oid = a.roleid join pg_roles m on m.oid = a.member"
                    + " where r.rolname = ?",
                PostgresTestDatabase.PROFILE_WRITER_ROLE))
        .containsExactly("nexus_migrator admin=false inherit=false set=true");
  }

  /**
   * The schema holds exactly one object, the function, with the shape ADR-015 requires: security
   * definer owned by the writer, volatile (it writes), plain SQL, search path pinned, executable by
   * the runtime role and nobody else.
   */
  @Test
  void theWriterSchemaHoldsExactlyTheOneApprovedFunction() throws SQLException {
    assertThat(
            superuserText(
                "select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace"
                    + " where n.nspname = 'identity_profile'"))
        .isEmpty();
    assertThat(
            superuserText(
                "select p.oid::regprocedure::text || ' owner=' || pg_get_userbyid(p.proowner)"
                    + " || ' definer=' || p.prosecdef || ' volatile=' || p.provolatile::text"
                    + " || ' language=' || l.lanname || ' config=' || array_to_string(p.proconfig, ';')"
                    + " from pg_proc p join pg_namespace n on n.oid = p.pronamespace"
                    + " join pg_language l on l.oid = p.prolang"
                    + " where n.nspname = 'identity_profile'"))
        .containsExactly(
            "identity_profile.record_display_name(text,text,text) owner=nexus_profile_writer"
                + " definer=true volatile=v language=sql config=search_path=pg_catalog, pg_temp");
    assertThat(
            superuserText(
                "select r || '=' || has_function_privilege(r,"
                    + " 'identity_profile.record_display_name(text, text, text)', 'EXECUTE')"
                    + " from unnest(array['nexus_app', 'nexus_lookup', 'public']) r order by r"))
        .containsExactly("nexus_app=true", "nexus_lookup=false", "public=false");
    assertThat(
            superuserText(
                "select pg_get_userbyid(nspowner) || ' ' || array_to_string(nspacl, ' ')"
                    + " from pg_namespace where nspname = 'identity_profile'"))
        .containsExactly(
            "nexus_migrator nexus_migrator=UC/nexus_migrator nexus_app=U/nexus_migrator");
  }

  /** The writer role owns that function and nothing else in the database. */
  @Test
  void theWriterRoleOwnsNothingElse() throws SQLException {
    assertThat(
            superuserText(
                "select c.relname from pg_class c where c.relowner = ?::regrole",
                PostgresTestDatabase.PROFILE_WRITER_ROLE))
        .isEmpty();
    assertThat(
            superuserText(
                "select p.proname from pg_proc p where p.proowner = ?::regrole",
                PostgresTestDatabase.PROFILE_WRITER_ROLE))
        .containsExactly("record_display_name");
  }

  // --------------------------------------------------------------------------------- the write

  /**
   * First sign-in sets the name, a later one changes it, a sign-in without a name clears it; the
   * identifier, issuer, subject and creation time never change.
   */
  @Test
  void theNameFollowsTheLatestSignInAndNothingElseChanges() throws SQLException {
    UUID id = registered("first");
    String before = identityRow(id);

    record(subjectOf(id), "Ana Souza");
    assertThat(displayNameOf(id)).isEqualTo("Ana Souza");
    record(subjectOf(id), "Ana Souza Lima");
    assertThat(displayNameOf(id)).isEqualTo("Ana Souza Lima");
    record(subjectOf(id), null);
    assertThat(displayNameOf(id)).isNull();

    assertThat(identityRow(id)).isEqualTo(before);
  }

  /** Recording a name for one identity changes no other, even one with the same name. */
  @Test
  void onlyTheIdentityOfThatIssuerAndSubjectChangesAndEqualNamesCoexist() throws SQLException {
    UUID ana = registered("ana");
    UUID other = registered("other-ana");
    record(subjectOf(other), "Ana");

    record(subjectOf(ana), "Ana");
    record(subjectOf(ana).toUpperCase(), "Intrusa");
    record(subjectOf(ana) + "%", "Intrusa");

    assertThat(displayNameOf(ana)).isEqualTo("Ana");
    assertThat(displayNameOf(other)).isEqualTo("Ana");
  }

  /** The function tells nothing about whether an issuer and subject exist. */
  @Test
  void recordingForAnUnknownPrincipalSucceedsSilently() throws SQLException {
    assertThat(catchThrowable(() -> record("never-registered-" + UUID.randomUUID(), "Ana")))
        .isNull();
  }

  /** A value the application would never produce is refused by the column constraint. */
  @Test
  void theDatabaseRefusesAnUncleanName() throws SQLException {
    UUID id = registered("unclean");
    for (String unclean :
        List.of(" Ana", "Ana ", "Ana  Souza", "Ana\u202eSouza", "Ana\u0007", "x".repeat(151))) {
      Throwable refused = catchThrowable(() -> record(subjectOf(id), unclean));
      assertThat(sqlState(refused)).as(unclean).isEqualTo(CHECK_VIOLATION);
    }
    assertThat(displayNameOf(id)).isNull();
  }

  /** The runtime role still cannot read or change identities outside the function. */
  @Test
  void theRuntimeRoleStillCannotReadOrUpdateIdentities() throws SQLException {
    for (String statement :
        List.of(
            "select display_name from public.identities",
            "update public.identities set display_name = 'Tomada'",
            "update public.identities set subject = 'tomada'",
            "select identity_profile.record_display_name(null, null, null)")) {
      Throwable failure = catchThrowable(() -> runAsRuntime(statement));
      if (statement.startsWith("select identity_profile")) {
        assertThat(failure).as("null issuer and subject match nothing").isNull();
      } else {
        assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
      }
    }
  }

  /** Concurrent sign-ins of the same person: no error, and the stored name is one of theirs. */
  @Test
  void concurrentSignInsEndWithOneOfTheirNames() throws Exception {
    UUID id = registered("concurrent");
    List<CompletableFuture<Void>> logins = new ArrayList<>();
    for (int login = 0; login < 8; login++) {
      String name = "Ana " + login;
      logins.add(
          CompletableFuture.runAsync(() -> {
            try {
              record(subjectOf(id), name);
            } catch (SQLException failure) {
              throw new IllegalStateException(failure);
            }
          }));
    }
    CompletableFuture.allOf(logins.toArray(CompletableFuture[]::new)).get();

    assertThat(displayNameOf(id)).matches("Ana [0-7]");
  }

  // ---------------------------------------------------------------------------------- the read

  /**
   * Only active members of the transaction's organization have a name in the answer: a member of
   * another organization and a removed member are omitted even when asked for by identifier, and
   * without a context nothing is answered.
   */
  @Test
  void theReadAnswersOnlyForActiveMembersOfTheTransactionsOrganization() throws SQLException {
    UUID organization = organization();
    UUID otherOrganization = organization();
    UUID member = registered("member");
    UUID removed = registered("removed");
    UUID outsider = registered("outsider");
    UUID nameless = registered("nameless");
    record(subjectOf(member), "Membro");
    record(subjectOf(removed), "Removido");
    record(subjectOf(outsider), "De Fora");
    membership(organization, member, "ACTIVE");
    membership(organization, removed, "REVOKED");
    membership(organization, nameless, "ACTIVE");
    membership(otherOrganization, outsider, "ACTIVE");
    List<UUID> asked = List.of(member, removed, outsider, nameless);

    assertThat(namesAsRuntime(organization, asked))
        .containsExactlyInAnyOrderEntriesOf(
            new LinkedHashMap<>(Map.of(member.toString(), "Membro", nameless.toString(), "")));
    assertThat(namesAsRuntime(otherOrganization, asked))
        .containsExactlyInAnyOrderEntriesOf(Map.of(outsider.toString(), "De Fora"));
    assertThat(namesAsRuntime(null, asked)).isEmpty();
  }

  // ------------------------------------------------------------------------------------ helpers

  private static void record(String subject, String name) throws SQLException {
    try (Connection runtime = runtime();
        PreparedStatement statement =
            runtime.prepareStatement("select identity_profile.record_display_name(?, ?, ?)")) {
      statement.setString(1, ISSUER);
      statement.setString(2, subject);
      statement.setString(3, name);
      statement.executeQuery().close();
    }
  }

  /** Names returned for {@code identities}; an identity without a name maps to "". */
  private static Map<String, String> namesAsRuntime(UUID organization, List<UUID> identities)
      throws SQLException {
    Map<String, String> names = new LinkedHashMap<>();
    try (Connection runtime = runtime()) {
      runtime.setAutoCommit(false);
      if (organization != null) {
        try (PreparedStatement bind =
            runtime.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
          bind.setString(1, organization.toString());
          bind.executeQuery().close();
        }
      }
      Array array = runtime.createArrayOf("uuid", identities.toArray());
      try (PreparedStatement statement =
          runtime.prepareStatement(
              "select identity_id, coalesce(display_name, '') from lookup.display_names(?)")) {
        statement.setArray(1, array);
        try (ResultSet rows = statement.executeQuery()) {
          while (rows.next()) {
            names.put(rows.getString(1), rows.getString(2));
          }
        }
      }
      runtime.rollback();
    }
    return names;
  }

  private static UUID registered(String label) throws SQLException {
    UUID id = UUID.randomUUID();
    try (Connection runtime = runtime();
        PreparedStatement statement =
            runtime.prepareStatement(
                "insert into public.identities (id, issuer, subject) values (?, ?, ?)")) {
      statement.setObject(1, id);
      statement.setString(2, ISSUER);
      statement.setString(3, label + "-" + id);
      statement.executeUpdate();
    }
    return id;
  }

  private static String subjectOf(UUID id) throws SQLException {
    return superuserText("select subject from public.identities where id = ?", id).getFirst();
  }

  private static String displayNameOf(UUID id) throws SQLException {
    return superuserText("select display_name from public.identities where id = ?", id).getFirst();
  }

  private static String identityRow(UUID id) throws SQLException {
    return superuserText(
            "select id || ' ' || issuer || ' ' || subject || ' ' || created_at"
                + " from public.identities where id = ?",
            id)
        .getFirst();
  }

  private static UUID organization() throws SQLException {
    UUID id = UUID.randomUUID();
    superuserUpdate(
        "insert into public.tenants (id, slug, name) values (?, ?, 'Nomes')",
        id,
        "names-" + id.toString().substring(0, 13));
    return id;
  }

  private static void membership(UUID organization, UUID identity, String status)
      throws SQLException {
    superuserUpdate(
        "insert into public.memberships (tenant_id, identity_id, role, status, revoked_at)"
            + " values (?, ?, 'MEMBER', ?, case when ? = 'REVOKED' then now() end)",
        organization,
        identity,
        status,
        status);
  }

  private static void runAsRuntime(String statement) throws SQLException {
    try (Connection runtime = runtime();
        PreparedStatement prepared = runtime.prepareStatement(statement)) {
      prepared.execute();
    }
  }

  private static List<String> superuserText(String sql, Object... parameters) throws SQLException {
    List<String> values = new ArrayList<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          values.add(rows.getString(1));
        }
      }
    }
    return values;
  }

  private static void superuserUpdate(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }

  private static Connection runtime() throws SQLException {
    return DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(),
        PostgresTestDatabase.RUNTIME_ROLE,
        PostgresTestDatabase.shared().runtimePassword());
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
