package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog;
import com.guilhermedosantoss.nexus.testsupport.TenantRootDeclaration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A consulta de memberships de produção, {@code lookup.memberships_of_principal}, nas tabelas reais
 * ({@code ORG-06}, completa {@code ISO-03}).
 *
 * <p>O cenário, todo sintético: organizações A e B ativas, C suspensa.
 *
 * <ul>
 *   <li>Pessoa 1: OWNER de A, MEMBER de B.
 *   <li>Pessoa 2: ADMIN de A, MANAGER de C (organização suspensa); nada em B.
 *   <li>Pessoa 3: VIEWER de B; membership revogada em C.
 *   <li>Pessoa 4: registrada, sem membership nenhuma.
 * </ul>
 *
 * <p>As linhas são preparadas pelo superusuário (preparação, e não o que se testa). Toda chamada da
 * função é feita como a role de runtime, {@code nexus_app}, a única que pode executá-la. O que
 * prova: cada pessoa descobre exatamente as memberships ativas dela, com o papel e a situação da
 * organização e mais nada; memberships revogadas e inexistentes não concedem nada; um principal
 * desconhecido não fica sabendo de nada; uma organização suspensa é relatada como tal, para o
 * resolvedor de acesso recusar ({@code ISO-06}, GOV-15); e a role de runtime continua sem poder ler
 * as tabelas diretamente.
 */
@IntegrationTest
class MembershipLookupIntegrationTest {

  private static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  private static final String CALL = "select * from lookup.memberships_of_principal(?, ?)";

  private static UUID organizationA;
  private static UUID organizationB;
  private static UUID organizationC;
  private static String[] subjects;

  /** O parâmetro inicia antes o contexto da aplicação, para as tabelas e a função existirem. */
  @BeforeAll
  static void prepareOrganizationsPeopleAndMemberships(
      @Autowired DataSource migratedApplicationDatabase) throws SQLException {
    organizationA = UUID.randomUUID();
    organizationB = UUID.randomUUID();
    organizationC = UUID.randomUUID();
    subjects = new String[5];
    UUID[] people = new UUID[5];
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      for (UUID organization : List.of(organizationA, organizationB, organizationC)) {
        execute(
            superuser,
            "insert into public.tenants (id, slug, name) values (?, ?, 'Organização sintética')",
            organization,
            "lookup-" + organization.toString().substring(0, 13));
      }
      execute(
          superuser,
          "update public.tenants set status = 'SUSPENDED', suspended_at = now(),"
              + " suspension_reason = 'TERMS_VIOLATION' where id = ?",
          organizationC);
      for (int person = 1; person <= 4; person++) {
        people[person] = UUID.randomUUID();
        subjects[person] = "lookup-person-" + person + "-" + people[person];
        execute(
            superuser,
            "insert into public.identities (id, issuer, subject) values (?, ?, ?)",
            people[person],
            ISSUER,
            subjects[person]);
      }
      member(superuser, organizationA, people[1], "OWNER");
      member(superuser, organizationB, people[1], "MEMBER");
      member(superuser, organizationA, people[2], "ADMIN");
      member(superuser, organizationC, people[2], "MANAGER");
      member(superuser, organizationB, people[3], "VIEWER");
      member(superuser, organizationC, people[3], "MEMBER");
      execute(
          superuser,
          "update public.memberships set status = 'REVOKED', revoked_at = now()"
              + " where tenant_id = ? and identity_id = ?",
          organizationC,
          people[3]);
    }
  }

  @Test
  void aPersonDiscoversEachActiveMembershipWithItsOwnRole() throws SQLException {
    assertThat(lookup(subjects[1]))
        .containsExactlyInAnyOrder(
            organizationA + "|OWNER|ACTIVE", organizationB + "|MEMBER|ACTIVE");
  }

  /** Um papel numa organização não diz nada sobre outra: a pessoa 2 não é nada em B. */
  @Test
  void aRoleNeverReachesAnotherOrganization() throws SQLException {
    assertThat(lookup(subjects[2]))
        .containsExactlyInAnyOrder(
            organizationA + "|ADMIN|ACTIVE", organizationC + "|MANAGER|SUSPENDED")
        .noneMatch(row -> row.startsWith(organizationB.toString()));
  }

  /**
   * A situação da organização é relatada, e não filtrada: o resolvedor tem de responder
   * "organização suspensa" de um jeito diferente de "não é membro" (GOV-15), e só ele pode decidir.
   */
  @Test
  void aSuspendedOrganizationIsReportedWithItsStatus() throws SQLException {
    assertThat(lookup(subjects[2])).contains(organizationC + "|MANAGER|SUSPENDED");
  }

  @Test
  void aRevokedMembershipGrantsNothing() throws SQLException {
    assertThat(lookup(subjects[3])).containsExactly(organizationB + "|VIEWER|ACTIVE");
  }

  @Test
  void aPersonWithoutMembershipsDiscoversNoOrganization() throws SQLException {
    assertThat(lookup(subjects[4])).isEmpty();
  }

  /** Só correspondência exata: sem padrão, sem ignorar maiúsculas, sem outro emissor, sem NULL. */
  @Test
  void anUnknownOrApproximatePrincipalLearnsNothing() throws SQLException {
    assertThat(lookup("nobody-" + UUID.randomUUID())).isEmpty();
    assertThat(lookup(subjects[1].toUpperCase())).isEmpty();
    assertThat(lookup("%")).isEmpty();
    assertThat(lookup(ISSUER + "/", subjects[1])).isEmpty();
    assertThat(lookup(ISSUER, null)).isEmpty();
  }

  /** Três colunas e mais nada: nem nome, slug, data, outra identidade ou permissão. */
  @Test
  void theResultCarriesOnlyOrganizationRoleAndOrganizationStatus() throws SQLException {
    try (Connection runtime = runtime();
        PreparedStatement statement = runtime.prepareStatement(CALL)) {
      statement.setString(1, ISSUER);
      statement.setString(2, subjects[1]);
      try (ResultSet rows = statement.executeQuery()) {
        ResultSetMetaData columns = rows.getMetaData();
        List<String> names = new ArrayList<>();
        for (int index = 1; index <= columns.getColumnCount(); index++) {
          names.add(columns.getColumnName(index));
        }
        assertThat(names).containsExactly("tenant_id", "role", "tenant_status");
      }
    }
  }

  /**
   * A função é o único caminho entre organizações: a role de runtime continua sem ver membership
   * nenhuma sem um contexto de tenant e não pode ler de jeito nenhum as identidades por trás delas.
   */
  @Test
  void theRuntimeRoleCannotReadTheTablesDirectly() throws SQLException {
    try (Connection runtime = runtime()) {
      assertThat(single(runtime, "select count(*) from public.memberships")).isEqualTo("0");
      assertThat(single(runtime, "select count(*) from public.tenants")).isEqualTo("0");
      assertThat(stateOf(runtime, "select subject from public.identities")).isEqualTo("42501");
    }
  }

  /**
   * O schema migrado só é aceito porque a função e as leituras estão declaradas: só com a
   * declaração da consulta de identidade, o mesmo catálogo é apontado pelas duas conferências.
   */
  @Test
  void theLookupIsAcceptedOnlyThroughItsDeclaration() throws SQLException {
    ApprovedLookupAccess identityLookupOnly =
        new ApprovedLookupAccess(
            Map.of("lookup.identity_of_principal(text, text)", "uuid"),
            Map.of("identities", Set.of("id", "issuer", "subject")));
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  migrator, "lookup", "public", ApprovedLookupAccess.APPLICATION))
          .isEmpty();
      assertThat(
              RestrictedLookupCatalog.violations(migrator, "lookup", "public", identityLookupOnly))
          .extracting(RestrictedLookupCatalog.Violation::rule)
          .contains(
              RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_READ_NOT_APPROVED);
      assertThat(
              TenantIsolationCatalog.violations(
                  migrator,
                  "public",
                  GlobalTableDeclaration.APPLICATION.keySet(),
                  identityLookupOnly,
                  TenantRootDeclaration.APPLICATION))
          .extracting(TenantIsolationCatalog.Violation::relation)
          .contains("memberships", "tenants");
    }
  }

  private static List<String> lookup(String subject) throws SQLException {
    return lookup(ISSUER, subject);
  }

  private static List<String> lookup(String issuer, String subject) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection runtime = runtime();
        PreparedStatement statement = runtime.prepareStatement(CALL)) {
      statement.setString(1, issuer);
      statement.setString(2, subject);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          rows.add(row.getString(1) + "|" + row.getString(2) + "|" + row.getString(3));
        }
      }
    }
    return rows;
  }

  private static void member(Connection superuser, UUID tenant, UUID identity, String role)
      throws SQLException {
    execute(
        superuser,
        "insert into public.memberships (tenant_id, identity_id, role) values (?, ?, ?)",
        tenant,
        identity,
        role);
  }

  private static void execute(Connection connection, String sql, Object... parameters)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }

  private static String single(Connection connection, String sql) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet row = statement.executeQuery()) {
      row.next();
      return row.getString(1);
    }
  }

  private static String stateOf(Connection connection, String sql) {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.executeQuery().close();
      return "00000";
    } catch (SQLException failure) {
      return failure.getSQLState();
    }
  }

  private static Connection runtime() throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    return DriverManager.getConnection(
        database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
  }
}
