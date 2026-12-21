package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.DATA_SCHEMA;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.FUNCTION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * What the restricted membership lookup returns, to whom, and what it leaves behind ({@code
 * ISO-03}, ADR-013).
 *
 * <p>The problem it solves: to open a transaction in an organization, the application must first
 * know in which organizations the authenticated identity is a member. That question crosses tenants
 * (the identity may belong to several), so it cannot be answered inside a tenant context, and
 * Row-Level Security, rightly, shows the runtime role nothing without one. The lookup is the
 * single, narrow exception: given the {@code (issuer, subject)} of the validated token, it returns
 * that identity's active memberships and nothing else.
 *
 * <p>What runs: the fixture function created by Liquibase exactly as ADR-013 prescribes ({@link
 * RestrictedMembershipLookupFixture}), called by the runtime role {@code nexus_app} through a
 * Hikari pool of one connection, next to the production transaction runner of {@code ISO-01}. The
 * single connection makes every call of a test reuse the same PostgreSQL session, so a lookup that
 * leaked state into the session, or a tenant context that leaked into the lookup, would be
 * observable.
 *
 * <p>Positive controls: every negative assertion sits next to one proving that the same call, with
 * the right arguments, does return data. A database that simply denied everything fails here.
 *
 * <p>What the database cannot prove: it does not know who is calling. That the application passes
 * only the issuer and subject of the token it validated, never a value from the request, is the
 * tenant resolver's contract ({@code ISO-06}).
 */
@IntegrationTest
class RestrictedMembershipLookupIntegrationTest {

  private static final String ISSUER = "https://identity.test/realms/nexus";
  private static final String OTHER_ISSUER = "https://other-identity.test/realms/nexus";
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;

  private static UUID tenantA;
  private static UUID tenantB;
  private static UUID suspendedTenant;

  /** Subjects, unique per run so that test classes sharing the database never collide. */
  private static String onlyInA;

  private static String onlyInB;
  private static String inBoth;
  private static String withoutMembership;
  private static String revokedInA;
  private static String inSuspended;

  /** One membership row per entry: tenant, role, status. */
  private record Membership(UUID tenant, String role, String status) {}

  /** One row of the lookup result. */
  private record Row(UUID tenantId, String role, String tenantStatus) {}

  @BeforeAll
  static void applyFixtureAndSeedTwoOrganisations() throws SQLException {
    RestrictedMembershipLookupFixture.apply();
    pool = TenantIsolationProbe.runtimePool("restricted-membership-lookup", 1);
    jdbc = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);

    tenantA = seedTenant("ACTIVE");
    tenantB = seedTenant("ACTIVE");
    suspendedTenant = seedTenant("SUSPENDED");
    onlyInA = seedIdentity(ISSUER, List.of(new Membership(tenantA, "OWNER", "ACTIVE")));
    onlyInB = seedIdentity(ISSUER, List.of(new Membership(tenantB, "MEMBER", "ACTIVE")));
    inBoth =
        seedIdentity(
            ISSUER,
            List.of(
                new Membership(tenantA, "ADMIN", "ACTIVE"),
                new Membership(tenantB, "VIEWER", "ACTIVE")));
    withoutMembership = seedIdentity(ISSUER, List.of());
    revokedInA = seedIdentity(ISSUER, List.of(new Membership(tenantA, "MEMBER", "REVOKED")));
    inSuspended =
        seedIdentity(ISSUER, List.of(new Membership(suspendedTenant, "MANAGER", "ACTIVE")));
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  /** The positive control of the whole class: each identity sees exactly its memberships. */
  @Test
  void eachIdentitySeesExactlyItsOwnActiveMemberships() {
    assertThat(lookup(ISSUER, onlyInA)).containsExactly(new Row(tenantA, "OWNER", "ACTIVE"));
    assertThat(lookup(ISSUER, onlyInB)).containsExactly(new Row(tenantB, "MEMBER", "ACTIVE"));
    assertThat(lookup(ISSUER, inBoth))
        .containsExactlyInAnyOrder(
            new Row(tenantA, "ADMIN", "ACTIVE"), new Row(tenantB, "VIEWER", "ACTIVE"));
  }

  /** One person in two companies is one identity with two memberships, each with its own role. */
  @Test
  void anIdentityInTwoOrganisationsGetsBothWithTheRoleItHoldsInEach() {
    List<Row> rows = lookup(ISSUER, inBoth);

    assertThat(rows).extracting(Row::tenantId).containsExactlyInAnyOrder(tenantA, tenantB);
    // PostgreSQL orders uuid byte by byte, which is the order of the lowercase text form; Java's
    // UUID.compareTo compares signed longs and would disagree for half of all identifiers.
    assertThat(rows)
        .extracting(row -> row.tenantId().toString())
        .isSortedAccordingTo(Comparator.naturalOrder());
    assertThat(rows)
        .filteredOn(row -> row.tenantId().equals(tenantA))
        .extracting(Row::role)
        .containsExactly("ADMIN");
  }

  @Test
  void anIdentityWithoutMembershipsGetsNothing() {
    assertThat(lookup(ISSUER, withoutMembership)).isEmpty();
  }

  /** REVOKED ends access (state-machines.md, section 5): the membership is not even listed. */
  @Test
  void aRevokedMembershipIsNotReturned() {
    assertThat(lookup(ISSUER, revokedInA)).isEmpty();
  }

  /**
   * Revocation takes effect on the very next lookup: there is no cache between the authorization
   * decision and the database, by design (no Redis as authority).
   */
  @Test
  void revokingAMembershipRemovesItFromTheNextLookup() throws SQLException {
    UUID tenant = seedTenant("ACTIVE");
    String subject = seedIdentity(ISSUER, List.of(new Membership(tenant, "MEMBER", "ACTIVE")));
    assertThat(lookup(ISSUER, subject)).containsExactly(new Row(tenant, "MEMBER", "ACTIVE"));

    asSuperuser(
        "update %s.memberships set status = 'REVOKED' where tenant_id = '%s'"
            .formatted(DATA_SCHEMA, tenant));

    assertThat(lookup(ISSUER, subject)).isEmpty();
  }

  /**
   * GOV-15: a member of a suspended organization still sees it in its own list, with the status, so
   * that the resolver can answer 403 (suspended) instead of 404 (not a member).
   */
  @Test
  void aSuspendedOrganisationIsReturnedWithItsStatus() {
    assertThat(lookup(ISSUER, inSuspended))
        .containsExactly(new Row(suspendedTenant, "MANAGER", "SUSPENDED"));
  }

  /**
   * Arguments are compared by equality and the function is STRICT: no value, however crafted,
   * matches another identity or more than one. The positive control is the same subject under the
   * right issuer.
   */
  @Test
  void argumentsThatAreNotExactlyAnAuthenticatedIdentityMatchNothing() {
    assertThat(lookup(ISSUER, onlyInA)).hasSize(1);

    assertThat(lookup(OTHER_ISSUER, onlyInA)).as("same subject, other issuer").isEmpty();
    assertThat(lookup(ISSUER, "unknown-" + UUID.randomUUID())).as("unknown subject").isEmpty();
    assertThat(lookup(ISSUER, "")).as("empty subject").isEmpty();
    assertThat(lookup("", onlyInA)).as("empty issuer").isEmpty();
    assertThat(lookup(ISSUER, null)).as("no subject").isEmpty();
    assertThat(lookup(null, onlyInA)).as("no issuer").isEmpty();
    assertThat(lookup(null, null)).as("no identity at all").isEmpty();
    assertThat(lookup(ISSUER, "%")).as("LIKE wildcard").isEmpty();
    assertThat(lookup(ISSUER, onlyInA.substring(0, 8) + "%")).as("prefix pattern").isEmpty();
    assertThat(lookup(ISSUER, "' or '1'='1")).as("quote injection").isEmpty();
    assertThat(lookup(ISSUER, onlyInA.toUpperCase())).as("case variant").isEmpty();
  }

  /**
   * The same subject under another issuer is another identity: the lookup never merges them. This
   * is what makes (issuer, subject), and not the subject alone, the key of an identity.
   */
  @Test
  void theSameSubjectUnderAnotherIssuerIsAnotherIdentity() throws SQLException {
    String subject = seedIdentity(ISSUER, List.of(new Membership(tenantA, "VIEWER", "ACTIVE")));
    seedIdentityWithSubject(OTHER_ISSUER, subject, new Membership(tenantB, "OWNER", "ACTIVE"));

    assertThat(lookup(ISSUER, subject)).containsExactly(new Row(tenantA, "VIEWER", "ACTIVE"));
    assertThat(lookup(OTHER_ISSUER, subject)).containsExactly(new Row(tenantB, "OWNER", "ACTIVE"));
  }

  /**
   * The function is the only way in: the runtime role cannot read the identity and organization
   * registries at all, and reads no membership without a tenant context. With one, it reads only
   * that tenant's memberships (the positive control).
   */
  @Test
  void theRuntimeRoleCannotReadTheTablesBehindTheLookup() {
    assertThat(
            sqlState(() ->
                jdbc.sql("select count(*) from " + DATA_SCHEMA + ".identities")
                    .query(Long.class)
                    .single()))
        .isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(
            sqlState(() ->
                jdbc.sql("select count(*) from " + DATA_SCHEMA + ".tenants")
                    .query(Long.class)
                    .single()))
        .isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(
            jdbc.sql("select count(*) from " + DATA_SCHEMA + ".memberships")
                .query(Long.class)
                .single())
        .as("memberships without a tenant context")
        .isZero();

    List<UUID> seenInA =
        runner.read(
            contextOf(tenantA),
            () ->
                jdbc.sql("select distinct tenant_id from " + DATA_SCHEMA + ".memberships")
                    .query(UUID.class)
                    .list());
    assertThat(seenInA).containsExactly(tenantA);
  }

  /**
   * The lookup leaves no context behind, and a context does not change what the lookup returns:
   * sequence A, lookup, B, lookup, A on one physical connection.
   */
  @Test
  void theLookupNeitherReadsNorLeavesATenantContextOnAReusedConnection() {
    assertThat(currentTenantSetting()).as("before anything").isNullOrEmpty();
    assertThat(membershipTenantsVisibleIn(tenantA)).containsExactly(tenantA);

    assertThat(lookup(ISSUER, inBoth)).hasSize(2);
    assertThat(currentTenantSetting()).as("after a lookup outside a transaction").isNullOrEmpty();

    assertThat(membershipTenantsVisibleIn(tenantB)).containsExactly(tenantB);
    assertThat(lookup(ISSUER, inBoth)).hasSize(2);
    assertThat(membershipTenantsVisibleIn(tenantA)).containsExactly(tenantA);
    assertThat(currentTenantSetting()).as("after the sequence").isNullOrEmpty();
  }

  /**
   * Called inside a tenant transaction, the lookup still returns the identity's memberships (it is
   * not tenant-scoped, by design), and the transaction's tenant is untouched by it, whether the
   * transaction commits or rolls back.
   */
  @Test
  void aLookupInsideATenantTransactionKeepsThatTransactionsTenant() {
    List<Object> observed =
        runner.read(
            contextOf(tenantA),
            () -> {
              List<Row> rows = lookup(ISSUER, inBoth);
              return List.of(rows.size(), currentTenantSetting(), visibleMembershipTenants());
            });
    assertThat(observed).containsExactly(2, tenantA.toString(), List.of(tenantA));

    RuntimeException rollback = new IllegalStateException("roll back on purpose");
    Throwable thrown =
        catchThrowable(() ->
            runner.run(
                contextOf(tenantB),
                () -> {
                  assertThat(lookup(ISSUER, inBoth)).hasSize(2);
                  throw rollback;
                }));
    assertThat(thrown).isSameAs(rollback);
    assertThat(currentTenantSetting()).as("after the rollback").isNullOrEmpty();
    assertThat(membershipTenantsVisibleIn(tenantA)).containsExactly(tenantA);
  }

  /** A failed call on the shared connection leaves nothing that changes the next ones. */
  @Test
  void aFailedLookupLeavesTheConnectionClean() {
    String state =
        sqlState(() ->
            jdbc.sql("select * from " + FUNCTION + "(?::uuid, ?)")
                .param(UUID.randomUUID().toString())
                .param(onlyInA)
                .query(String.class)
                .list());
    assertThat(state).as("no overload takes a uuid").isEqualTo("42883");

    assertThat(lookup(ISSUER, onlyInA)).containsExactly(new Row(tenantA, "OWNER", "ACTIVE"));
    assertThat(membershipTenantsVisibleIn(tenantB)).containsExactly(tenantB);
  }

  /**
   * Many identities looked up at the same time, interleaved with tenant transactions, on a pool
   * smaller than the number of threads: every answer belongs to its own identity.
   */
  @Test
  void concurrentLookupsOfDifferentIdentitiesNeverMix() throws Exception {
    int threads = 8;
    int rounds = 25;
    try (HikariDataSource sharedPool =
        TenantIsolationProbe.runtimePool("restricted-membership-lookup-concurrent", 3)) {
      JdbcClient client = JdbcClient.create(sharedPool);
      JdbcTenantTransactionRunner sharedRunner =
          new JdbcTenantTransactionRunner(new JdbcTransactionManager(sharedPool), sharedPool);
      String[] subjects = {onlyInA, onlyInB, inBoth, withoutMembership};
      List<List<Row>> expected =
          List.of(
              List.of(new Row(tenantA, "OWNER", "ACTIVE")),
              List.of(new Row(tenantB, "MEMBER", "ACTIVE")),
              // Spelled out, not read from the function under test; ordered as PostgreSQL orders
              // uuid, which is the order of the text form.
              Stream.of(new Row(tenantA, "ADMIN", "ACTIVE"), new Row(tenantB, "VIEWER", "ACTIVE"))
                  .sorted(Comparator.comparing(row -> row.tenantId().toString()))
                  .toList(),
              List.of());
      CyclicBarrier start = new CyclicBarrier(threads);
      ExecutorService executor = Executors.newFixedThreadPool(threads);
      try {
        List<Future<List<String>>> results = new ArrayList<>();
        for (int thread = 0; thread < threads; thread++) {
          int index = thread % subjects.length;
          UUID tenant = thread % 2 == 0 ? tenantA : tenantB;
          results.add(
              executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                List<String> mismatches = new ArrayList<>();
                for (int round = 0; round < rounds; round++) {
                  List<Row> rows = lookupWith(client, ISSUER, subjects[index]);
                  if (!rows.equals(expected.get(index))) {
                    mismatches.add("lookup " + index + ": " + rows);
                  }
                  List<UUID> seen =
                      sharedRunner.read(
                          contextOf(tenant),
                          () ->
                              client
                                  .sql(
                                      "select distinct tenant_id from "
                                          + DATA_SCHEMA
                                          + ".memberships")
                                  .query(UUID.class)
                                  .list());
                  if (!seen.equals(List.of(tenant))) {
                    mismatches.add("context " + tenant + ": " + seen);
                  }
                }
                return mismatches;
              }));
        }
        for (Future<List<String>> result : results) {
          assertThat(result.get(60, TimeUnit.SECONDS)).isEmpty();
        }
      } finally {
        executor.shutdownNow();
      }
    }
  }

  /**
   * The pinned search_path and the schema-qualified body make temporary relations irrelevant: a
   * session that can create them (only a superuser here; the runtime role has no TEMPORARY) and
   * plants forged copies still gets the real answer.
   */
  @Test
  void temporaryRelationsCannotStandInForTheTablesTheLookupReads() throws SQLException {
    assertThat(sqlState(() -> jdbc.sql("create temporary table identities (id uuid)").update()))
        .as("the runtime role cannot even try")
        .isEqualTo(INSUFFICIENT_PRIVILEGE);

    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = connection.createStatement()) {
      statement.execute("create temporary table identities (id uuid, issuer text, subject text)");
      statement.execute(
          "create temporary table memberships (tenant_id uuid, identity_id uuid, role text,"
              + " status text)");
      UUID forgedIdentity = UUID.randomUUID();
      statement.execute(
          "insert into pg_temp.identities values ('%s', '%s', '%s')"
              .formatted(forgedIdentity, ISSUER, withoutMembership));
      statement.execute(
          "insert into pg_temp.memberships values ('%s', '%s', 'OWNER', 'ACTIVE')"
              .formatted(tenantB, forgedIdentity));
      statement.execute("set search_path = pg_temp, " + DATA_SCHEMA + ", public");

      try (PreparedStatement call =
          connection.prepareStatement("select count(*) from " + FUNCTION + "(?, ?)")) {
        call.setString(1, ISSUER);
        call.setString(2, withoutMembership);
        try (ResultSet rows = call.executeQuery()) {
          rows.next();
          assertThat(rows.getLong(1)).as("forged membership through pg_temp").isZero();
        }
      }
    }
  }

  private static List<Row> lookup(String issuer, String subject) {
    return lookupWith(jdbc, issuer, subject);
  }

  /** The call the tenant resolver will make: bind parameters, never concatenated text. */
  private static List<Row> lookupWith(JdbcClient client, String issuer, String subject) {
    return client
        .sql("select tenant_id, role, tenant_status from " + FUNCTION + "(?, ?)")
        .param(issuer)
        .param(subject)
        .query((row, index) ->
            new Row(row.getObject(1, UUID.class), row.getString(2), row.getString(3)))
        .list();
  }

  private static List<UUID> membershipTenantsVisibleIn(UUID tenant) {
    return runner.read(
        contextOf(tenant), RestrictedMembershipLookupIntegrationTest::visibleMembershipTenants);
  }

  private static List<UUID> visibleMembershipTenants() {
    return jdbc.sql("select distinct tenant_id from " + DATA_SCHEMA + ".memberships")
        .query(UUID.class)
        .list();
  }

  private static String currentTenantSetting() {
    return jdbc.sql("select current_setting('app.tenant_id', true)").query(String.class).single();
  }

  private static TenantContext contextOf(UUID tenant) {
    return new TenantContext(new TenantId(tenant), new IdentityId(UUID.randomUUID()));
  }

  private static String sqlState(Runnable action) {
    Throwable thrown = catchThrowable(action::run);
    for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql) {
        return sql.getSQLState();
      }
    }
    return thrown == null ? "none" : thrown.toString();
  }

  /**
   * Seeds as the superuser: under FORCE no role may write these tables without a tenant, and the
   * role that writes them in production (provisioning, ORG-02) does not exist yet.
   */
  private static UUID seedTenant(String status) throws SQLException {
    UUID id = UUID.randomUUID();
    asSuperuser(
        "insert into %s.tenants (id, slug, status) values ('%s', 'org-%s', '%s')"
            .formatted(DATA_SCHEMA, id, id, status));
    return id;
  }

  private static String seedIdentity(String issuer, List<Membership> memberships)
      throws SQLException {
    String subject = "subject-" + UUID.randomUUID();
    UUID identity = UUID.randomUUID();
    asSuperuser(
        "insert into %s.identities (id, issuer, subject) values ('%s', '%s', '%s')"
            .formatted(DATA_SCHEMA, identity, issuer, subject));
    for (Membership membership : memberships) {
      insertMembership(identity, membership);
    }
    return subject;
  }

  private static void seedIdentityWithSubject(String issuer, String subject, Membership membership)
      throws SQLException {
    UUID identity = UUID.randomUUID();
    asSuperuser(
        "insert into %s.identities (id, issuer, subject) values ('%s', '%s', '%s')"
            .formatted(DATA_SCHEMA, identity, issuer, subject));
    insertMembership(identity, membership);
  }

  private static void insertMembership(UUID identity, Membership membership) throws SQLException {
    asSuperuser(
        "insert into %s.memberships (tenant_id, identity_id, role, status)".formatted(DATA_SCHEMA)
            + " values ('%s', '%s', '%s', '%s')"
                .formatted(membership.tenant(), identity, membership.role(), membership.status()));
  }

  /** Fixture values are generated UUIDs and constants of this class; nothing comes from input. */
  private static void asSuperuser(String sql) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }
}
