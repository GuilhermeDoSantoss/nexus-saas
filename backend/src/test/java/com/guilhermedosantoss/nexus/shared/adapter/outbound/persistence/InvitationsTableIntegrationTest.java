package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * What the database itself guarantees about invitations ({@code ACC-03}), proved as the runtime
 * role through the production transaction runner, with no application code in between (scenario 18
 * of the isolation map).
 *
 * <p>Isolation: A neither reads, attaches to, changes nor removes B's invitations, and nothing is
 * visible without a context. Secrecy: the runtime role cannot read the token hash. Integrity: one
 * pending invitation per address, decided by the index even for two concurrent connections; only a
 * pending invitation changes, only to a terminal state; the validity is exactly 168 hours; the
 * address, role and hash have their shape. Each refusal has a positive control.
 */
@IntegrationTest
class InvitationsTableIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String UNIQUE_VIOLATION = "23505";
  private static final String CHECK_VIOLATION = "23514";

  private static HikariDataSource pool;
  private static JdbcClient runtime;
  private static JdbcTenantTransactionRunner runner;
  private static TenantContext a;
  private static TenantContext b;

  @BeforeAll
  static void provisionTwoOrganizations(
      @Autowired DataSource migratedApplicationDatabase,
      @Autowired CreateOrganizationUseCase createOrganization,
      @Autowired IdentityRegistry identities) {
    pool = TenantIsolationProbe.runtimePool("invitations-table", 2);
    runtime = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);
    a = organization(createOrganization, register(identities, "ana"), "Empresa A");
    b = organization(createOrganization, register(identities, "bruno"), "Empresa B");
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  @Test
  void eachOrganizationSeesOnlyItsOwnInvitations() {
    UUID ofA = invite(a, address());
    UUID ofB = invite(b, address());

    assertThat(visibleInvitations(a)).contains(ofA).doesNotContain(ofB);
    assertThat(visibleInvitations(b)).contains(ofB).doesNotContain(ofA);
    assertThat(
            runner.read(
                a,
                () ->
                    runtime
                        .sql("select count(*) from public.invitations where id = :id")
                        .param("id", ofB)
                        .query(Long.class)
                        .single()))
        .isZero();
  }

  @Test
  void aCannotAttachAnInvitationToB() {
    Throwable failure =
        catchThrowable(() -> runner.run(a, () -> runtime.sql(insert(b, address())).update()));

    assertThat(sqlState(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  /** A's transaction may change invitation status, but B's rows are invisible to it: 0 rows. */
  @Test
  void aCannotRevokeOrRemoveBsInvitations() {
    UUID ofB = invite(b, address());

    int changed =
        runner.execute(
            a,
            () ->
                runtime
                    .sql("update public.invitations set status = 'REVOKED' where id = :id")
                    .param("id", ofB)
                    .update());
    Throwable delete =
        catchThrowable(
            () -> runner.run(b, () -> runtime.sql("delete from public.invitations").update()));
    Throwable moved =
        catchThrowable(() ->
            runner.run(
                b,
                () ->
                    runtime
                        .sql("update public.invitations set tenant_id = :a where id = :id")
                        .param("a", a.tenantId().value())
                        .param("id", ofB)
                        .update()));

    assertThat(changed).isZero();
    assertThat(sqlState(delete)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(sqlState(moved)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(statusOf(ofB)).isEqualTo("PENDING");
  }

  @Test
  void theRuntimeRoleCannotReadTheTokenHashOrChooseTheStatus() {
    invite(a, address());

    Throwable hash =
        catchThrowable(() ->
            runner.read(
                a,
                () ->
                    runtime
                        .sql("select token_hash from public.invitations")
                        .query(byte[].class)
                        .list()));
    Throwable lookup =
        catchThrowable(() ->
            runner.read(
                a,
                () ->
                    runtime
                        .sql(
                            "select count(*) from public.invitations where token_hash = "
                                + randomHash())
                        .query(Long.class)
                        .single()));
    Throwable chosenStatus =
        catchThrowable(() ->
            runner.run(
                a,
                () ->
                    runtime
                        .sql(
                            insert(a, address())
                                .replace("(tenant_id,", "(status, tenant_id,")
                                .replace("values (", "values ('ACCEPTED', "))
                        .update()));

    assertThat(sqlState(hash)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(sqlState(lookup)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(sqlState(chosenStatus)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  @Test
  void withoutAContextNothingIsVisibleOrWritable() {
    invite(a, address());

    assertThat(runtime.sql("select count(*) from public.invitations").query(Long.class).single())
        .isZero();
    assertThat(sqlState(catchThrowable(() -> runtime.sql(insert(a, address())).update())))
        .isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  /** One pending per address; the same address may be pending in another organization. */
  @Test
  void oneAddressHasAtMostOnePendingInvitationPerOrganization() {
    String address = address();
    invite(a, address);

    Throwable second = catchThrowable(() -> invite(a, address));
    UUID elsewhere = invite(b, address);

    assertThat(sqlState(second)).isEqualTo(UNIQUE_VIOLATION);
    assertThat(visibleInvitations(b)).contains(elsewhere);
  }

  /**
   * Two connections invite the same address at the same time: the second insert waits for the first
   * transaction and then fails on the index. Neither checks first; the index decides.
   */
  @Test
  void theIndexDecidesBetweenTwoConcurrentInsertsOfTheSameAddress() throws Exception {
    String address = address();
    CountDownLatch firstInserted = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CompletableFuture<Void> first =
        CompletableFuture.runAsync(() ->
            runner.run(
                a,
                () -> {
                  runtime.sql(insert(a, address)).update();
                  firstInserted.countDown();
                  await(releaseFirst);
                }));
    await(firstInserted);
    CompletableFuture<Throwable> second =
        CompletableFuture.supplyAsync(() ->
            catchThrowable(() -> runner.run(a, () -> runtime.sql(insert(a, address)).update())));

    Thread.sleep(Duration.ofMillis(300));
    assertThat(second).isNotDone();
    releaseFirst.countDown();
    first.get(20, TimeUnit.SECONDS);

    assertThat(sqlState(second.get(20, TimeUnit.SECONDS))).isEqualTo(UNIQUE_VIOLATION);
    assertThat(
            superuserCount(
                "select count(*) from public.invitations where tenant_id = ? and email = ?",
                a.tenantId().value(),
                address))
        .isEqualTo(1);
  }

  /** PENDING goes to one terminal state, once; nobody, not even the superuser, reopens it. */
  @Test
  void onlyAPendingInvitationChangesAndOnlyToATerminalState() throws SQLException {
    UUID revoked = invite(a, address());
    UUID untouched = invite(a, address());

    runner.run(a, () -> setStatus(revoked, "REVOKED"));

    assertThat(sqlState(catchThrowable(() -> runner.run(a, () -> setStatus(revoked, "PENDING")))))
        .isEqualTo(CHECK_VIOLATION);
    assertThat(sqlState(catchThrowable(() -> runner.run(a, () -> setStatus(revoked, "EXPIRED")))))
        .isEqualTo(CHECK_VIOLATION);
    assertThat(sqlState(catchThrowable(() -> runner.run(a, () -> setStatus(untouched, "PENDING")))))
        .isEqualTo(CHECK_VIOLATION);
    assertThat(
            sqlState(
                catchThrowable(() ->
                    superuser(
                        "update public.invitations set status = 'PENDING' where id = ?", revoked))))
        .isEqualTo(CHECK_VIOLATION);
    assertThat(statusOf(revoked)).isEqualTo("REVOKED");
    assertThat(statusOf(untouched)).isEqualTo("PENDING");
  }

  @Test
  void theSchemaRefusesAnythingThatIsNotAValidInvitation() {
    String good = insert(a, address());
    for (String bad :
        List.of(
            good.replace("interval '168 hours'", "interval '169 hours'"),
            good.replace("interval '168 hours'", "interval '7 days 1 second'"),
            insert(a, "Pessoa@Example.com"),
            insert(a, "pessoa @example.com"),
            insert(a, "sem-arroba.example.com"),
            insert(a, "pessoa@semponto"),
            good.replace("'MEMBER'", "'SUPERVISOR'"),
            insert(a, address(), hex(UUID.randomUUID().toString() + UUID.randomUUID(), 62)),
            good.replace("gen_random_uuid()", "'00000000-0000-1000-8000-000000000000'"))) {
      Throwable failure = catchThrowable(() -> runner.run(a, () -> runtime.sql(bad).update()));
      assertThat(sqlState(failure)).as(bad).isEqualTo(CHECK_VIOLATION);
    }
    runner.run(a, () -> runtime.sql(good).update());
  }

  // ------------------------------------------------------------------------------------ helpers

  private static UUID invite(TenantContext context, String address) {
    return runner.execute(
        context,
        () -> runtime.sql(insert(context, address) + " returning id").query(UUID.class).single());
  }

  /** An insert with every column the runtime role may write, as the application writes it. */
  private static String insert(TenantContext context, String address) {
    return insert(context, address, randomHash());
  }

  private static String insert(TenantContext context, String address, String hash) {
    return "insert into public.invitations (tenant_id, id, email, role, token_hash, created_at,"
        + " expires_at, invited_by) values ('"
        + context.tenantId()
        + "', gen_random_uuid(), '"
        + address
        + "', 'MEMBER', "
        + hash
        + ", timestamptz '2026-12-23 10:00:00+00', timestamptz '2026-12-23 10:00:00+00'"
        + " + interval '168 hours', '"
        + context.identityId()
        + "')";
  }

  /** A random 32-byte value: every row gets its own, so the unique hash constraint never trips. */
  private static String randomHash() {
    return hex(UUID.randomUUID().toString() + UUID.randomUUID(), 64);
  }

  private static String hex(String uuids, int digits) {
    return "'\\x" + uuids.replace("-", "").substring(0, digits) + "'::bytea";
  }

  private static Object setStatus(UUID invitation, String status) {
    return runtime
        .sql("update public.invitations set status = :status where id = :id")
        .param("status", status)
        .param("id", invitation)
        .update();
  }

  private static List<UUID> visibleInvitations(TenantContext context) {
    return runner.read(
        context, () -> runtime.sql("select id from public.invitations").query(UUID.class).list());
  }

  private static String statusOf(UUID invitation) {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement("select status from public.invitations where id = ?")) {
      statement.setObject(1, invitation);
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getString(1);
      }
    } catch (SQLException failure) {
      throw new IllegalStateException(failure);
    }
  }

  /** A count read by the superuser; values are always bound as parameters, never concatenated. */
  private static long superuserCount(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = bound(superuser, sql, parameters);
        ResultSet rows = statement.executeQuery()) {
      rows.next();
      return rows.getLong(1);
    }
  }

  /** A change made by the superuser, to prove what even it cannot do; values are bound. */
  private static void superuser(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = bound(superuser, sql, parameters)) {
      statement.executeUpdate();
    }
  }

  private static PreparedStatement bound(Connection connection, String sql, Object... parameters)
      throws SQLException {
    PreparedStatement statement = connection.prepareStatement(sql);
    for (int index = 0; index < parameters.length; index++) {
      statement.setObject(index + 1, parameters[index]);
    }
    return statement;
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(20, TimeUnit.SECONDS)) {
        throw new IllegalStateException("timed out");
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrupted);
    }
  }

  private static String address() {
    return "pessoa-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
  }

  private static TenantContext organization(
      CreateOrganizationUseCase createOrganization, AuthenticatedIdentity owner, String name) {
    String slug = "inv-" + UUID.randomUUID().toString().substring(0, 13);
    return new TenantContext(
        createOrganization
            .execute(new CreateOrganizationInput(owner, UUID.randomUUID().toString(), name, slug))
            .id(),
        owner.identityId());
  }

  private static AuthenticatedIdentity register(IdentityRegistry identities, String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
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
