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
 * A tabela {@code identities} como a role de runtime a encontra ({@code IAM-04}, {@code ISO-04}).
 *
 * <p>O que prova, cada coisa ao lado de um controle positivo: a role de runtime pode registrar uma
 * identidade e resolver exatamente essa pela consulta restrita, e não pode fazer mais nada com a
 * tabela (nem ler, nem mudar, nem apagar, nem contornar as constraints). A tabela guarda só o que o
 * blueprint exige e o nome de exibição decidido depois, então um dado pessoal não entra sem uma
 * mudança visível neste teste.
 *
 * <p>Todo comando roda como {@code nexus_app}, a role da aplicação, nunca como a dona ou o
 * superusuário: só isso prova o que a aplicação pode fazer.
 */
@IntegrationTest
class GlobalIdentityTableIntegrationTest {

  private static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String CHECK_VIOLATION = "23514";
  private static final String UNIQUE_VIOLATION = "23505";

  /**
   * O controle positivo de tudo o que vem abaixo: registrar e depois resolver o mesmo
   * identificador.
   */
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

  /** Nenhuma listagem, busca, mudança ou remoção: para a aplicação, a tabela é só de registro. */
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

  /** O invariante da tabela vale mesmo para quem grava sem ON CONFLICT. */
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

  /** O banco recusa o que o domínio recusa, para quem grava contornando o domínio. */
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
   * Minimização de dados: a tabela tem as colunas do blueprint e, desde a GOV-27, o nome de
   * exibição, e mais nada. O e-mail não é guardado; qualquer outro dado pessoal precisa de uma
   * decisão própria e de uma mudança visível aqui.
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

  /** Os comandos são constantes desta classe; nada vem da entrada. */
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
