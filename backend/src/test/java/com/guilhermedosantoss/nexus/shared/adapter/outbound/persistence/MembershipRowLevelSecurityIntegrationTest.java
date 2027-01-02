package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.newTenant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * Row-Level Security da tabela migrada {@code memberships} ({@code ORG-06}, regras de base da
 * ISO-02).
 *
 * <p>O que roda: o executor de transações de produção e um pool de uma conexão como a role de
 * runtime, contra a tabela exatamente como o Liquibase a criou. Os comandos não levam filtro de
 * organização de propósito, então cada resultado mostra o que a política sozinha deixa passar.
 *
 * <p>Cenário: organizações A e B, duas pessoas. A pessoa 1 é membro das duas; a pessoa 2, só de A.
 * As organizações e as identidades são criadas pelo superusuário (preparação, não é o que se
 * testa); toda membership é gravada pela role de runtime dentro da transação da organização dela,
 * então o caminho de escrita também é o que se testa.
 *
 * <p>O que prova: cada organização vê exatamente as próprias memberships (controle positivo: as
 * duas estão gravadas); sem uma organização, ou com uma malformada, nada é visível; uma membership
 * só pode ser gravada para a organização definida na transação; a role de runtime muda só o papel e
 * a situação, e não escolhe com que situação uma membership nasce, não a move nem a apaga; a
 * foreign key da identidade vale; uma sessão reaproveitada e transações concorrentes nunca levam
 * uma organização adiante.
 */
@IntegrationTest
class MembershipRowLevelSecurityIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String INVALID_TEXT_REPRESENTATION = "22P02";
  private static final String FOREIGN_KEY_VIOLATION = "23503";

  private static final String VISIBLE =
      "select tenant_id || ':' || identity_id from public.memberships order by 1";

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;
  private static TenantContext organizationA;
  private static TenantContext organizationB;
  private static UUID person1;
  private static UUID person2;

  /**
   * O parâmetro inicia o contexto da aplicação antes da preparação. As tabelas não dependem dele: o
   * banco compartilhado já chega migrado pelo código do job de migração (GOV-36), seja qual for a
   * classe de teste que rode primeiro.
   */
  @BeforeAll
  static void createTwoOrganizationsAndTheirMembers(
      @Autowired DataSource migratedApplicationDatabase) throws SQLException {
    pool = TenantIsolationProbe.runtimePool("membership-row-level-security", 1);
    jdbc = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);
    organizationA = newTenant();
    organizationB = newTenant();
    person1 = UUID.randomUUID();
    person2 = UUID.randomUUID();
    asSuperuser(
        "insert into public.tenants (id, slug, name) values (?, ?, 'A'), (?, ?, 'B')",
        organizationA.tenantId().value(),
        slug(),
        organizationB.tenantId().value(),
        slug());
    asSuperuser(
        "insert into public.identities (id, issuer, subject) values"
            + " (?, 'https://identity.test.invalid/realms/nexus', ?),"
            + " (?, 'https://identity.test.invalid/realms/nexus', ?)",
        person1,
        "person-" + person1,
        person2,
        "person-" + person2);
    runner.run(
        organizationA,
        () -> {
          insert(organizationA.tenantId().value(), person1, "OWNER");
          insert(organizationA.tenantId().value(), person2, "ADMIN");
        });
    runner.run(organizationB, () -> insert(organizationB.tenantId().value(), person1, "MEMBER"));
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  @Test
  void eachOrganizationSeesExactlyItsOwnMemberships() {
    assertThat(runner.read(organizationA, MembershipRowLevelSecurityIntegrationTest::visible))
        .containsExactlyInAnyOrder(key(organizationA, person1), key(organizationA, person2));
    assertThat(runner.read(organizationB, MembershipRowLevelSecurityIntegrationTest::visible))
        .containsExactly(key(organizationB, person1));
  }

  /**
   * Controle positivo: as três linhas existem, então as leituras acima são filtradas, e não vazias
   * por acaso.
   */
  @Test
  void allThreeMembershipsAreStored() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select count(*) from public.memberships where tenant_id in (?, ?)")) {
      statement.setObject(1, organizationA.tenantId().value());
      statement.setObject(2, organizationB.tenantId().value());
      try (var row = statement.executeQuery()) {
        row.next();
        assertThat(row.getInt(1)).isEqualTo(3);
      }
    }
  }

  @Test
  void withoutATenantNothingIsVisible() {
    assertThat(visible()).isEmpty();
  }

  @Test
  void aMalformedTenantSettingFailsClosed() throws SQLException {
    try (Connection runtime = runtimeConnection()) {
      runtime.setAutoCommit(false);
      try (Statement statement = runtime.createStatement()) {
        statement.execute("select set_config('app.tenant_id', 'not-a-uuid', true)");
        Throwable failure =
            catchThrowable(() -> statement.executeQuery("select * from public.memberships"));
        assertThat(sqlState(failure)).isEqualTo(INVALID_TEXT_REPRESENTATION);
      } finally {
        runtime.rollback();
      }
    }
  }

  /** WITH CHECK: dentro de A, uma membership de B não pode ser gravada, para pessoa nenhuma. */
  @Test
  void aMembershipCanOnlyBeWrittenForTheBoundOrganization() {
    Throwable intoB =
        catchThrowable(() ->
            runner.run(
                organizationA, () -> insert(organizationB.tenantId().value(), person2, "VIEWER")));

    assertThat(sqlState(intoB)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runner.read(organizationB, MembershipRowLevelSecurityIntegrationTest::visible))
        .containsExactly(key(organizationB, person1));
  }

  /**
   * UPDATE só em (role, status), nada de DELETE ou TRUNCATE, e INSERT só em (tenant_id,
   * identity_id, role): uma membership nunca passa para outra organização ou pessoa, os horários de
   * criação e de revogação são os do banco, e ela nunca é apagada ({@code ACC-02}).
   */
  @Test
  void theRuntimeRoleCannotMoveRemoveOrChooseTheTimesOfAMembership() {
    UUID a = organizationA.tenantId().value();
    for (String statement :
        List.of(
            "update public.memberships set tenant_id = '" + organizationB.tenantId().value() + "'",
            "update public.memberships set identity_id = '" + person2 + "'",
            "update public.memberships set created_at = now() - interval '1 year'",
            "update public.memberships set revoked_at = now()",
            "update public.memberships set status = 'REVOKED', revoked_at = now()",
            "delete from public.memberships",
            "truncate public.memberships",
            "insert into public.memberships (tenant_id, identity_id, role, status, revoked_at)"
                + " values ('"
                + a
                + "', '"
                + UUID.randomUUID()
                + "', 'MEMBER', 'REVOKED', now())",
            "insert into public.memberships (tenant_id, identity_id, role, created_at)"
                + " values ('"
                + a
                + "', '"
                + person1
                + "', 'MEMBER', now() - interval '1 year')")) {
      Throwable failure =
          catchThrowable(() -> runner.run(organizationA, () -> jdbc.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(runner.read(organizationA, MembershipRowLevelSecurityIntegrationTest::visible))
        .containsExactlyInAnyOrder(key(organizationA, person1), key(organizationA, person2));
  }

  /**
   * O papel e a situação de um membro da organização da transação podem mudar ({@code ACC-02}); o
   * banco grava o horário da revogação a partir da situação, e o mesmo comando apontado para outra
   * organização não muda nada.
   */
  @Test
  void theRuntimeRoleChangesRoleAndStatusOnlyInItsOrganizationAndTheDatabaseStampsTheEnd()
      throws SQLException {
    // Uma organização só dela, para a mudança não afetar o que os outros testes da classe esperam
    // de A e B.
    TenantContext organizationC = newTenant();
    UUID member = UUID.randomUUID();
    asSuperuser(
        "insert into public.tenants (id, slug, name) values (?, ?, 'C')",
        organizationC.tenantId().value(),
        slug());
    asSuperuser(
        "insert into public.identities (id, issuer, subject)"
            + " values (?, 'https://identity.test.invalid/realms/nexus', ?)",
        member,
        "person-" + member);
    runner.run(organizationC, () -> insert(organizationC.tenantId().value(), member, "MEMBER"));

    int inC =
        runner.execute(
            organizationC,
            () ->
                jdbc.sql(
                        "update public.memberships set role = 'ADMIN', status = 'REVOKED'"
                            + " where tenant_id = ? and identity_id = ?")
                    .param(organizationC.tenantId().value())
                    .param(member)
                    .update());
    int inB =
        runner.execute(
            organizationC,
            () ->
                jdbc.sql("update public.memberships set role = 'VIEWER' where tenant_id = ?")
                    .param(organizationB.tenantId().value())
                    .update());

    assertThat(inC).isEqualTo(1);
    assertThat(inB).isZero();
    Boolean stamped =
        runner.read(
            organizationC,
            () ->
                jdbc.sql(
                        "select role = 'ADMIN' and status = 'REVOKED' and revoked_at is not null"
                            + " and revoked_at >= created_at from public.memberships"
                            + " where tenant_id = ? and identity_id = ?")
                    .param(organizationC.tenantId().value())
                    .param(member)
                    .query(Boolean.class)
                    .single());
    assertThat(stamped).isTrue();
    assertThat(
            runner.read(
                organizationB,
                () -> jdbc.sql("select role from public.memberships").query(String.class).list()))
        .doesNotContain("VIEWER");
  }

  /**
   * Uma membership tem de apontar para uma identidade que existe, mesmo gravada na organização
   * certa.
   */
  @Test
  void aMembershipOfAnUnknownIdentityIsRefused() {
    Throwable unknown =
        catchThrowable(() ->
            runner.run(
                organizationA,
                () -> insert(organizationA.tenantId().value(), UUID.randomUUID(), "MEMBER")));

    assertThat(sqlState(unknown)).isEqualTo(FOREIGN_KEY_VIOLATION);
  }

  /** Uma sessão física atende A, B e A de novo: nada de uma organização fica nela. */
  @Test
  void aReusedSessionNeverCarriesATenantOver() {
    List<Integer> sessions = new ArrayList<>();
    List<List<String>> views = new ArrayList<>();
    for (TenantContext tenant : List.of(organizationA, organizationB, organizationA)) {
      runner.read(
          tenant,
          () -> {
            sessions.add(TenantIsolationProbe.backendPid(jdbc));
            views.add(visible());
            return null;
          });
    }

    assertThat(Set.copyOf(sessions)).as("physical sessions used").hasSize(1);
    assertThat(views.get(0)).hasSize(2);
    assertThat(views.get(1)).containsExactly(key(organizationB, person1));
    assertThat(views.get(2)).isEqualTo(views.get(0));
    assertThat(visible()).isEmpty();
  }

  /**
   * A e B leem ao mesmo tempo, forçadas a se entrelaçar dentro das transações por uma barreira,
   * vinte rodadas cada: toda leitura contém só as memberships de quem lê.
   */
  @Test
  void concurrentReadsNeverSeeTheOtherOrganization() throws Exception {
    try (HikariDataSource sharedPool = TenantIsolationProbe.runtimePool("membership-pair", 2)) {
      JdbcClient client = JdbcClient.create(sharedPool);
      JdbcTenantTransactionRunner concurrentRunner =
          new JdbcTenantTransactionRunner(new JdbcTransactionManager(sharedPool), sharedPool);
      CyclicBarrier bothInside = new CyclicBarrier(2);
      ExecutorService workers = Executors.newFixedThreadPool(2);
      try {
        List<Future<List<String>>> foreign = new ArrayList<>();
        for (TenantContext tenant : List.of(organizationA, organizationB)) {
          String own = tenant.tenantId().value().toString();
          foreign.add(
              workers.submit(() -> {
                List<String> leaks = new ArrayList<>();
                for (int round = 0; round < 20; round++) {
                  List<String> seen =
                      concurrentRunner.read(
                          tenant,
                          () -> {
                            await(bothInside);
                            return client.sql(VISIBLE).query(String.class).list();
                          });
                  seen.stream().filter(row -> !row.startsWith(own)).forEach(leaks::add);
                  assertThat(seen).isNotEmpty();
                }
                return leaks;
              }));
        }
        for (Future<List<String>> leaks : foreign) {
          assertThat(leaks.get(60, TimeUnit.SECONDS))
              .as("rows of the other organization")
              .isEmpty();
        }
      } finally {
        workers.shutdownNow();
      }
    }
  }

  private static List<String> visible() {
    return jdbc.sql(VISIBLE).query(String.class).list();
  }

  private static void insert(UUID tenant, UUID identity, String role) {
    jdbc.sql("insert into public.memberships (tenant_id, identity_id, role) values (?, ?, ?)")
        .param(tenant)
        .param(identity)
        .param(role)
        .update();
  }

  private static String key(TenantContext tenant, UUID identity) {
    return tenant.tenantId().value() + ":" + identity;
  }

  private static String slug() {
    return "rls-" + UUID.randomUUID().toString().substring(0, 13);
  }

  private static void asSuperuser(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }

  private static Connection runtimeConnection() throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    return DriverManager.getConnection(
        database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        return sql.getSQLState();
      }
    }
    return "no SQLException in " + failure;
  }

  private static void await(CyclicBarrier barrier) {
    try {
      barrier.await(10, TimeUnit.SECONDS);
    } catch (Exception interrupted) {
      throw new IllegalStateException(
          "The other organization never reached the barrier", interrupted);
    }
  }
}
