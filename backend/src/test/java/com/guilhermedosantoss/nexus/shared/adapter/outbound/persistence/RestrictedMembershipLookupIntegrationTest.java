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
 * O que a consulta restrita de memberships devolve, a quem, e o que ela deixa para trás ({@code
 * ISO-03}, ADR-013).
 *
 * <p>O problema que ela resolve: para abrir uma transação numa organização, a aplicação precisa
 * antes saber de que organizações a identidade autenticada é membro. Essa pergunta atravessa
 * organizações (a identidade pode pertencer a várias), então não pode ser respondida dentro do
 * contexto de uma, e a Row-Level Security, com razão, não mostra nada à role de runtime sem um. A
 * consulta é a única exceção, e é estreita: dado o {@code (issuer, subject)} do token validado, ela
 * devolve as memberships ativas daquela identidade e mais nada.
 *
 * <p>O que roda: a função de exemplo criada pelo Liquibase exatamente como a ADR-013 prescreve
 * ({@link RestrictedMembershipLookupFixture}), chamada pela role de runtime {@code nexus_app} por
 * um pool Hikari de uma conexão, ao lado do executor de transações de produção da {@code ISO-01}. A
 * conexão única faz toda chamada de um teste reaproveitar a mesma sessão do PostgreSQL, então uma
 * consulta que deixasse estado na sessão, ou um contexto de organização que vazasse para a
 * consulta, seria observável.
 *
 * <p>Controles positivos: toda afirmação negativa fica ao lado de uma que prova que a mesma
 * chamada, com os argumentos certos, devolve dados. Um banco que simplesmente negasse tudo falha
 * aqui.
 *
 * <p>O que o banco não pode provar: ele não sabe quem está chamando. Que a aplicação passa só o
 * issuer e o subject do token que validou, nunca um valor da requisição, é o contrato do resolvedor
 * de acesso à organização ({@code ISO-06}).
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

  /** Subjects únicos por execução, para classes de teste que dividem o banco nunca colidirem. */
  private static String onlyInA;

  private static String onlyInB;
  private static String inBoth;
  private static String withoutMembership;
  private static String revokedInA;
  private static String inSuspended;

  /** Uma linha de membership por item: organização, papel, situação. */
  private record Membership(UUID tenant, String role, String status) {}

  /** Uma linha do resultado da consulta. */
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

  /**
   * O controle positivo da classe inteira: cada identidade vê exatamente as próprias memberships.
   */
  @Test
  void eachIdentitySeesExactlyItsOwnActiveMemberships() {
    assertThat(lookup(ISSUER, onlyInA)).containsExactly(new Row(tenantA, "OWNER", "ACTIVE"));
    assertThat(lookup(ISSUER, onlyInB)).containsExactly(new Row(tenantB, "MEMBER", "ACTIVE"));
    assertThat(lookup(ISSUER, inBoth))
        .containsExactlyInAnyOrder(
            new Row(tenantA, "ADMIN", "ACTIVE"), new Row(tenantB, "VIEWER", "ACTIVE"));
  }

  /**
   * Uma pessoa em duas empresas é uma identidade com duas memberships, cada uma com o próprio
   * papel.
   */
  @Test
  void anIdentityInTwoOrganisationsGetsBothWithTheRoleItHoldsInEach() {
    List<Row> rows = lookup(ISSUER, inBoth);

    assertThat(rows).extracting(Row::tenantId).containsExactlyInAnyOrder(tenantA, tenantB);
    // O PostgreSQL ordena uuid byte a byte, que é a ordem da forma em texto minúsculo; o
    // UUID.compareTo do Java compara longs com sinal e discordaria em metade dos identificadores.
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

  /** REVOKED encerra o acesso (state-machines.md, seção 5): a membership nem é listada. */
  @Test
  void aRevokedMembershipIsNotReturned() {
    assertThat(lookup(ISSUER, revokedInA)).isEmpty();
  }

  /**
   * A revogação vale já na consulta seguinte: não há cache entre a decisão de autorização e o
   * banco, por decisão de projeto (nada de Redis como autoridade).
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
   * GOV-15: um membro de uma organização suspensa ainda a vê na própria lista, com a situação, para
   * o resolvedor poder responder 403 (suspensa) em vez de 404 (não é membro).
   */
  @Test
  void aSuspendedOrganisationIsReturnedWithItsStatus() {
    assertThat(lookup(ISSUER, inSuspended))
        .containsExactly(new Row(suspendedTenant, "MANAGER", "SUSPENDED"));
  }

  /**
   * Os argumentos são comparados por igualdade, e a função é STRICT: valor nenhum, por mais
   * elaborado que seja, corresponde a outra identidade ou a mais de uma. O controle positivo é o
   * mesmo subject com o issuer certo.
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
   * O mesmo subject em outro issuer é outra identidade: a consulta nunca as junta. É isso que faz
   * de (issuer, subject), e não só do subject, a chave de uma identidade.
   */
  @Test
  void theSameSubjectUnderAnotherIssuerIsAnotherIdentity() throws SQLException {
    String subject = seedIdentity(ISSUER, List.of(new Membership(tenantA, "VIEWER", "ACTIVE")));
    seedIdentityWithSubject(OTHER_ISSUER, subject, new Membership(tenantB, "OWNER", "ACTIVE"));

    assertThat(lookup(ISSUER, subject)).containsExactly(new Row(tenantA, "VIEWER", "ACTIVE"));
    assertThat(lookup(OTHER_ISSUER, subject)).containsExactly(new Row(tenantB, "OWNER", "ACTIVE"));
  }

  /**
   * A função é a única porta: a role de runtime não consegue ler os cadastros de identidades e de
   * organizações, e não lê membership nenhuma sem um contexto de organização. Com um, lê só as
   * memberships daquela organização (o controle positivo).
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
   * A consulta não deixa contexto para trás, e um contexto não muda o que ela devolve: sequência A,
   * consulta, B, consulta, A numa conexão física só.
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
   * Chamada dentro de uma transação de tenant, a consulta ainda devolve as memberships da
   * identidade (ela não é restrita à organização, por desenho), e a organização da transação não é
   * tocada por ela, quer a transação confirme, quer seja desfeita.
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

  /** Uma chamada que falha na conexão compartilhada não deixa nada que mude as seguintes. */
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
   * Muitas identidades consultadas ao mesmo tempo, entrelaçadas com transações de tenant, num pool
   * menor que o número de threads: toda resposta pertence à identidade dela.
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
              // Escritas por extenso, não lidas da função testada; ordenadas como o PostgreSQL
              // ordena uuid, que é a ordem da forma em texto.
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
   * O search_path fixado e o corpo com nomes qualificados pelo schema tornam relações temporárias
   * irrelevantes: uma sessão que consegue criá-las (aqui, só um superusuário; a role de runtime não
   * tem TEMPORARY) e planta cópias forjadas ainda recebe a resposta verdadeira.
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

  /** A chamada como o resolvedor a faz: parâmetros ligados, nunca texto concatenado. */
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
   * Dados preparados pelo superusuário: sob FORCE, role nenhuma grava estas tabelas sem uma
   * organização, e o exemplo não traz os caminhos de escrita que a aplicação usa em produção.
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

  /** Os valores do exemplo são UUIDs gerados e constantes desta classe; nada vem de entrada. */
  private static void asSuperuser(String sql) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }
}
