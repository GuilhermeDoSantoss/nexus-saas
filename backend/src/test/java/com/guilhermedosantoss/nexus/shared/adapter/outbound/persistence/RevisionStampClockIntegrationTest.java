package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Os instantes de mudança de tarefas, projetos, memberships e pagamentos são tomados quando a linha
 * muda, não quando a transação que a muda começou; assim, uma transação que esperou por um lock
 * pode mudar uma linha criada depois de ela começar.
 *
 * <p>O defeito contra o qual isto protege: os quatro triggers que gravam o instante usavam {@code
 * now()}, o início da transação. A remoção de um membro que começou, esperou pela linha do membro
 * enquanto uma tarefa era criada para ele e depois deixou a tarefa sem responsável gravava {@code
 * updated_at} antes de {@code created_at}; {@code tasks_updated_after_created} recusava a remoção
 * inteira, e a tarefa continuava com a pessoa que saía. {@code
 * TaskCreationConcurrencyIntegrationTest} o mostrava de vez em quando; este teste o mostra sempre,
 * sem threads: a transação mais antiga executa um comando (fixando o {@code now()} dela), a mais
 * nova cria e confirma a linha, e a mais antiga então a muda. Antes da correção, cada caso falhava
 * na constraint da tabela.
 */
@IntegrationTest
class RevisionStampClockIntegrationTest {

  private UUID tenant;
  private UUID owner;
  private UUID project;

  @BeforeEach
  void anOrganizationWithAnOwnerAndAProject() throws SQLException {
    tenant = UUID.randomUUID();
    owner = UUID.randomUUID();
    project = UUID.randomUUID();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          admin,
          "insert into public.tenants (id, slug, name) values (?::uuid, ?, 'Relógio')",
          tenant,
          "relogio-" + tenant.toString().substring(0, 8));
      identity(admin, owner);
      execute(
          admin,
          "insert into public.memberships (tenant_id, identity_id, role)"
              + " values (?::uuid, ?::uuid, 'OWNER')",
          tenant,
          owner);
      execute(
          admin,
          "insert into public.projects (tenant_id, id, name, created_by)"
              + " values (?::uuid, ?::uuid, 'Projeto do relógio', ?::uuid)",
          tenant,
          project,
          owner);
      execute(
          admin,
          "insert into public.project_members (tenant_id, project_id, identity_id)"
              + " values (?::uuid, ?::uuid, ?::uuid)",
          tenant,
          project,
          owner);
    }
  }

  /**
   * Uma tarefa criada depois de a transação que a muda começar: a mudança tem instante posterior à
   * criação.
   */
  @Test
  void aTaskCreatedAfterTheChangingTransactionBeganCanBeChanged() throws Exception {
    UUID task = UUID.randomUUID();
    try (Connection older = olderTransaction();
        Connection newer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          newer,
          "insert into public.tasks (tenant_id, id, project_id, title, assignee_identity_id,"
              + " created_by) values (?::uuid, ?::uuid, ?::uuid, 'Tarefa nova', ?::uuid, ?::uuid)",
          tenant,
          task,
          project,
          owner,
          owner);

      execute(
          older,
          "update public.tasks set assignee_identity_id = null"
              + " where tenant_id = ?::uuid and id = ?::uuid",
          tenant,
          task);
      older.commit();
    }
    assertThat(stampedAfterCreation("tasks", "updated_at", "id", task)).isTrue();
  }

  /**
   * Um projeto criado depois de a transação que o muda começar: mudança e arquivamento têm instante
   * posterior.
   */
  @Test
  void aProjectCreatedAfterTheChangingTransactionBeganCanBeChangedAndArchived() throws Exception {
    UUID late = UUID.randomUUID();
    try (Connection older = olderTransaction();
        Connection newer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          newer,
          "insert into public.projects (tenant_id, id, name, created_by)"
              + " values (?::uuid, ?::uuid, 'Projeto novo', ?::uuid)",
          tenant,
          late,
          owner);

      execute(
          older,
          "update public.projects set name = 'Projeto renomeado', status = 'ARCHIVED'"
              + " where tenant_id = ?::uuid and id = ?::uuid",
          tenant,
          late);
      older.commit();
    }
    assertThat(stampedAfterCreation("projects", "updated_at", "id", late)).isTrue();
    assertThat(stampedAfterCreation("projects", "archived_at", "id", late)).isTrue();
  }

  /**
   * Uma membership criada depois de a transação que a revoga começar: o fim dela tem instante
   * posterior.
   */
  @Test
  void aMembershipCreatedAfterTheRevokingTransactionBeganCanBeRevoked() throws Exception {
    UUID member = UUID.randomUUID();
    try (Connection setup = PostgresTestDatabase.shared().connectAsSuperuser()) {
      identity(setup, member);
    }
    try (Connection older = olderTransaction();
        Connection newer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          newer,
          "insert into public.memberships (tenant_id, identity_id, role)"
              + " values (?::uuid, ?::uuid, 'MEMBER')",
          tenant,
          member);

      execute(
          older,
          "update public.memberships set status = 'REVOKED'"
              + " where tenant_id = ?::uuid and identity_id = ?::uuid",
          tenant,
          member);
      older.commit();
    }
    assertThat(stampedAfterCreation("memberships", "revoked_at", "identity_id", member)).isTrue();
  }

  /**
   * Um pagamento criado depois de a transação que o muda começar ({@code PAY-02}): a mudança, e a
   * linha de histórico que ela grava, têm instante posterior à criação. Nenhuma constraint exige
   * isso ali, então, sem o relógio certo, o histórico seria lido fora de ordem em silêncio.
   */
  @Test
  void aPaymentCreatedAfterTheChangingTransactionBeganKeepsItsHistoryInOrder() throws Exception {
    UUID payment = UUID.randomUUID();
    try (Connection older = olderTransaction();
        Connection newer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          newer,
          "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
              + " amount_cents, currency, method, provider, idempotency_key, payload_hash)"
              + " values (?::uuid, ?::uuid, ?::uuid, 'PRO', 30, 4990, 'BRL', 'CREDIT_CARD',"
              + " 'SIMULATED', ?, repeat('0', 64))",
          tenant,
          payment,
          owner,
          UUID.randomUUID());

      execute(
          older,
          "update public.payments set status = 'DECLINED'"
              + " where tenant_id = ?::uuid and id = ?::uuid",
          tenant,
          payment);
      older.commit();
    }
    assertThat(stampedAfterCreation("payments", "updated_at", "id", payment)).isTrue();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            admin.prepareStatement(
                "select string_agg(to_status, ' ' order by changed_at)"
                    + " from public.payment_status_changes where payment_id = ?::uuid")) {
      statement.setString(1, payment.toString());
      try (ResultSet result = statement.executeQuery()) {
        result.next();
        assertThat(result.getString(1)).isEqualTo("CREATED DECLINED");
      }
    }
  }

  // Uma transação cujo now() é fixado por um primeiro comando e que depois fica aberta enquanto a
  // mais nova roda; a pausa torna o início da mais nova estritamente posterior.
  private static Connection olderTransaction() throws SQLException, InterruptedException {
    Connection older = PostgresTestDatabase.shared().connectAsSuperuser();
    older.setAutoCommit(false);
    try (Statement statement = older.createStatement()) {
      statement.execute("select now()");
    }
    Thread.sleep(20);
    return older;
  }

  // Tabela, coluna do instante e chave são constantes desta classe; só os identificadores são
  // ligados.
  private boolean stampedAfterCreation(String table, String stamp, String key, UUID id)
      throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            admin.prepareStatement(
                "select "
                    + stamp
                    + " >= created_at from public."
                    + table
                    + " where tenant_id = ?::uuid and "
                    + key
                    + " = ?::uuid")) {
      statement.setString(1, tenant.toString());
      statement.setString(2, id.toString());
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).as(table + " row").isTrue();
        return result.getBoolean(1);
      }
    }
  }

  private static void identity(Connection admin, UUID id) throws SQLException {
    execute(
        admin,
        "insert into public.identities (id, issuer, subject)"
            + " values (?::uuid, 'https://id.example.test/realms/nexus', ?)",
        id,
        "clock-" + id);
  }

  private static void execute(Connection connection, String sql, Object... values)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setString(index + 1, values[index].toString());
      }
      statement.executeUpdate();
    }
  }
}
