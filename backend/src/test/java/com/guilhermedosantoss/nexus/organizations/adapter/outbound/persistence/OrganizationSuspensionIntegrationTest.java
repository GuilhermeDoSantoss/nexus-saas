package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.AuditTrailFault;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators.Operator;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A suspensão e a reativação de uma organização ({@code ORG-04}, {@code GOV-21}, {@code GOV-35})
 * pelo runbook do operador, executado ao pé da letra no PostgreSQL: o administrador registra os
 * operadores, e cada operador age conectado com o próprio login.
 *
 * <p>O que prova: cada mudança grava estado, histórico e auditoria numa transação só, com o
 * operador identificado pelo login da sessão; ninguém pode agir como outro operador nem sem ser um
 * registrado e ativo; um operador não pode tocar as tabelas diretamente; uma repetição, uma
 * organização desconhecida, um motivo errado ou uma inserção de auditoria que falha não muda nada;
 * nenhuma outra linha da organização é tocada; a role de runtime não tem poder sobre nada disso;
 * outra organização não é afetada; mudanças simultâneas, uma desativação durante uma mudança e uma
 * transação de negócio que segura a linha da organização são todas serializadas, em vez de travarem
 * em deadlock.
 */
@IntegrationTest
class OrganizationSuspensionIntegrationTest {

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId a;
  private TenantId b;
  private Operator operator;
  // Lê o estado e o histórico com os blocos do runbook; nunca é desativado por um teste.
  private Operator reader;

  @BeforeEach
  void twoOrganizationsAndAnOperator() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Suspensão A");
    b = scenario.organization("Suspensão B");
    operator = PlatformOperators.register();
    reader = PlatformOperators.register();
  }

  @Test
  void suspensionAndReactivationWriteStateHistoryAndAuditTogether() throws SQLException {
    assertThat(suspend(a, "SECURITY_INCIDENT").getFirst()).contains("SUSPENDED 1");
    assertThat(status(a)).startsWith("SUSPENDED SECURITY_INCIDENT ").endsWith(" 1");
    assertThat(history(a)).hasSize(1);
    assertThat(history(a).getFirst())
        .contains("ACTIVE SUSPENDED SECURITY_INCIDENT " + operator.handle() + " OPS-TEST-0001");
    assertThat(audit(a))
        .containsExactly(
            "organization.suspended PLATFORM_OPERATOR "
                + operator.id()
                + " "
                + a
                + " OPS-TEST-0001");

    assertThat(reactivate(a, "ISSUE_RESOLVED").getFirst()).contains("ACTIVE 2");
    assertThat(status(a)).isEqualTo("ACTIVE null null 2");
    assertThat(history(a)).hasSize(2);
    assertThat(history(a).getLast()).contains("SUSPENDED ACTIVE ISSUE_RESOLVED");
    assertThat(audit(a))
        .containsExactly(
            "organization.suspended PLATFORM_OPERATOR "
                + operator.id()
                + " "
                + a
                + " OPS-TEST-0001",
            "organization.reactivated PLATFORM_OPERATOR "
                + operator.id()
                + " "
                + a
                + " OPS-TEST-0001");
  }

  /**
   * O histórico não pode ser reescrito, nem pelo administrador, e uma organização ativa não pode
   * guardar uma data ou um motivo de suspensão que sobrou: cada coluna é amarrada à situação por
   * si.
   */
  @Test
  void theHistoryIsAppendOnlyAndAnActiveOrganizationKeepsNoSuspension() throws SQLException {
    suspend(a, "TERMS_VIOLATION");
    reactivate(a, "SUSPENDED_IN_ERROR");

    for (String sql :
        List.of(
            "update public.organization_status_changes set reason = 'LEGAL_REQUEST'"
                + " where tenant_id = ?",
            "delete from public.organization_status_changes where tenant_id = ?")) {
      assertRefused(() -> asAdministrator(sql, a.value()), "42501");
    }
    assertRefused(() -> asAdministrator("truncate public.organization_status_changes"), "42501");
    assertThat(history(a)).hasSize(2);

    assertRefused(
        () ->
            asAdministrator(
                "update public.tenants set suspension_reason = 'TERMS_VIOLATION' where id = ?",
                a.value()),
        "23514");
    assertRefused(
        () ->
            asAdministrator(
                "update public.tenants set suspended_at = now() where id = ?", a.value()),
        "23514");
    assertThat(status(a)).isEqualTo("ACTIVE null null 2");
  }

  /** Um destino que não é uma situação é um argumento errado, e não uma repetição. */
  @Test
  void aTargetOtherThanActiveOrSuspendedIsRefusedAsAWrongArgument() throws SQLException {
    assertRefused(
        () ->
            asOperator(
                operator,
                "select * from public.change_organization_status(?, 'DELETED',"
                    + " 'TERMS_VIOLATION', 'OPS-TEST-0001')",
                a.value()),
        "NXO04");
    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
  }

  /**
   * A regra do domínio: mudar para o estado que já se tem é um conflito, e não uma operação sem
   * efeito.
   */
  @Test
  void aRepetitionIsRefusedAndChangesNothing() throws SQLException {
    suspend(a, "CUSTOMER_REQUEST");

    assertRefused(() -> suspend(a, "CUSTOMER_REQUEST"), "NXO03");
    assertThat(status(a)).endsWith(" 1");
    assertThat(history(a)).hasSize(1);

    reactivate(a, "CUSTOMER_REQUEST");
    assertRefused(() -> reactivate(a, "CUSTOMER_REQUEST"), "NXO03");
    assertThat(status(a)).isEqualTo("ACTIVE null null 2");
    assertThat(history(a)).hasSize(2);
    assertThat(audit(a)).hasSize(2);
  }

  @Test
  void anUnknownOrganizationReasonOrReferenceChangesNothing() throws SQLException {
    TenantId unknown = new TenantId(UUID.randomUUID());
    assertRefused(() -> suspend(unknown, "TERMS_VIOLATION"), "NXO02");
    // Um motivo de reativação para uma suspensão, e um motivo desconhecido.
    assertRefused(() -> suspend(a, "ISSUE_RESOLVED"), "NXO04");
    assertRefused(() -> suspend(a, "BECAUSE"), "NXO04");
    assertRefused(() -> operator.suspend(a.value(), "LEGAL_REQUEST", "x"), "23514");

    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
    assertThat(audit(a)).isEmpty();
  }

  /**
   * O operador é o login da sessão, nunca um argumento: um membro do grupo de operadores que não
   * está registrado, um operador registrado e marcado como desativado, e um login desativado pelo
   * runbook não podem agir. Nem o administrador pode tomar emprestada a role de um operador com SET
   * ROLE: isso muda {@code current_user}, e não {@code session_user}, e o administrador não é
   * operador.
   */
  @Test
  void onlyTheSessionLoginOfAnActiveRegisteredOperatorActs() throws SQLException {
    Operator unregistered = PlatformOperators.register();
    asAdministrator("delete from public.platform_operators where id = ?", unregistered.id());
    assertRefused(
        () -> unregistered.suspend(a.value(), "TERMS_VIOLATION", "OPS-TEST-0001"), "NXO01");
    assertRefused(() -> unregistered.run("status", Map.of("tenant_id", a.value())), "NXO01");

    Operator marked = PlatformOperators.register();
    asAdministrator(
        "update public.platform_operators set status = 'DISABLED' where id = ?", marked.id());
    assertRefused(() -> marked.suspend(a.value(), "TERMS_VIOLATION", "OPS-TEST-0001"), "NXO01");

    Operator disabled = PlatformOperators.register();
    PlatformOperators.disable(disabled);
    assertThatThrownBy(() -> disabled.suspend(a.value(), "TERMS_VIOLATION", "OPS-TEST-0001"))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("not permitted to log in");

    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser()) {
      admin.setAutoCommit(false);
      try (PreparedStatement borrow =
          admin.prepareStatement("select set_config('role', ?, true)")) {
        borrow.setString(1, operator.login());
        borrow.execute();
      }
      try (PreparedStatement change =
          admin.prepareStatement(
              "select * from public.change_organization_status(?, 'SUSPENDED',"
                  + " 'TERMS_VIOLATION', 'OPS-TEST-0001')")) {
        change.setObject(1, a.value());
        assertThatThrownBy(change::executeQuery)
            .isInstanceOf(SQLException.class)
            .satisfies(
                failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo("NXO01"));
      }
      admin.rollback();
    }

    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
  }

  /**
   * Um operador não tem nada além de EXECUTE nas funções do ciclo de vida: nenhuma tabela pode ser
   * lida ou mudada diretamente, e nenhum objeto temporário pode ser criado para se passar por uma.
   */
  @Test
  void anOperatorCannotTouchTheTablesDirectly() throws SQLException {
    for (String sql :
        List.of(
            "select count(*) from public.tenants",
            "update public.tenants set status = 'SUSPENDED' where id = ?",
            "select count(*) from public.platform_operators",
            "select count(*) from public.organization_status_changes",
            "select count(*) from public.audit_events",
            "create temporary table tenants (id uuid)")) {
      Object[] values = sql.contains("?") ? new Object[] {a.value()} : new Object[0];
      assertThatThrownBy(() -> asOperator(operator, sql, values))
          .as(sql)
          .isInstanceOf(SQLException.class)
          .satisfies(
              failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo("42501"));
    }
    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
  }

  /**
   * Dois operadores suspendendo a mesma organização ao mesmo tempo: o segundo espera o primeiro,
   * depois vê a suspensão e é recusado como repetição. Uma mudança, uma linha de histórico, um
   * evento.
   */
  @Test
  void concurrentChangesOfTwoOperatorsSerialize() throws Exception {
    Operator other = PlatformOperators.register();
    try (Connection first = connectAs(operator)) {
      first.setAutoCommit(false);
      change(first, a.value(), "SUSPENDED", "TERMS_VIOLATION");

      CompletableFuture<Void> second =
          CompletableFuture.runAsync(() -> {
            try {
              other.suspend(a.value(), "LEGAL_REQUEST", "OPS-TEST-0002");
            } catch (SQLException failure) {
              throw new IllegalStateException(failure);
            }
          });
      Thread.sleep(500);
      assertThat(second).as("waits for the first change").isNotDone();

      first.commit();
      assertThatThrownBy(() -> second.get(10, TimeUnit.SECONDS))
          .hasRootCauseInstanceOf(SQLException.class)
          .rootCause()
          .satisfies(
              failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo("NXO03"));
    }
    assertThat(status(a)).startsWith("SUSPENDED TERMS_VIOLATION").endsWith(" 1");
    assertThat(history(a)).hasSize(1);
    assertThat(audit(a)).hasSize(1);
  }

  /**
   * Desativar um operador com uma mudança dele em andamento: a desativação espera a mudança (a
   * linha do operador é travada com FOR SHARE), a mudança é confirmada, e o operador não pode mais
   * agir.
   */
  @Test
  void aDisableDuringAChangeWaitsForItAndThenStopsTheOperator() throws Exception {
    try (Connection inFlight = connectAs(operator)) {
      inFlight.setAutoCommit(false);
      change(inFlight, a.value(), "SUSPENDED", "SECURITY_INCIDENT");

      CompletableFuture<Void> disable =
          CompletableFuture.runAsync(() -> {
            try {
              PlatformOperators.disable(operator);
            } catch (SQLException failure) {
              throw new IllegalStateException(failure);
            }
          });
      Thread.sleep(500);
      assertThat(disable).as("waits for the change in flight").isNotDone();

      inFlight.commit();
      disable.get(10, TimeUnit.SECONDS);
    }
    assertThat(status(a)).startsWith("SUSPENDED SECURITY_INCIDENT").endsWith(" 1");
    assertThatThrownBy(() -> operator.reactivate(a.value(), "ISSUE_RESOLVED", "OPS-TEST-0003"))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("not permitted to log in");
  }

  /**
   * Nenhuma mudança de estado sem o evento de auditoria dela: uma inserção de auditoria que falha
   * desfaz tudo.
   */
  @Test
  void aFailingAuditInsertRollsBackTheWholeChange() throws SQLException {
    AuditTrailFault.during(
        a,
        () ->
            assertThatThrownBy(() -> suspend(a, "TERMS_VIOLATION"))
                .hasMessageContaining(AuditTrailFault.MESSAGE));

    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
    assertThat(audit(a)).isEmpty();
  }

  /** Nada da organização é apagado ou mudado por uma suspensão e uma reativação. */
  @Test
  void suspensionAndReactivationTouchNothingElse() throws SQLException {
    Map<String, Long> before = footprint(a);

    suspend(a, "TERMS_VIOLATION");
    assertThat(footprint(a)).isEqualTo(before);
    reactivate(a, "SUSPENDED_IN_ERROR");

    assertThat(footprint(a)).isEqualTo(before);
  }

  @Test
  void anotherOrganizationIsUnaffected() throws SQLException {
    suspend(a, "TERMS_VIOLATION");

    assertThat(status(b)).isEqualTo("ACTIVE null null 0");
    assertThat(history(b)).isEmpty();
    assertThat(audit(b)).isEmpty();
  }

  /** A aplicação não pode rodar o procedimento nem ler ou gravar o que ele muda. */
  @Test
  void theRuntimeRoleHasNoPowerOverTheLifecycle() throws SQLException {
    try (Connection runtime =
        DriverManager.getConnection(
            PostgresTestDatabase.shared().jdbcUrl(),
            PostgresTestDatabase.RUNTIME_ROLE,
            PostgresTestDatabase.shared().runtimePassword())) {
      // Todo valor é um parâmetro ligado; os próprios comandos são texto fixo.
      Map<String, List<Object>> statements =
          Map.of(
              "select * from public.change_organization_status(?, 'SUSPENDED',"
                  + " 'TERMS_VIOLATION', 'OPS-TEST-0001')",
              List.of(a.value()),
              "select * from public.organization_lifecycle_status(?)",
              List.of(a.value()),
              "select * from public.organization_lifecycle_history(?)",
              List.of(a.value()),
              "select count(*) from public.platform_operators",
              List.of(),
              "select count(*) from public.organization_status_changes",
              List.of(),
              "update public.tenants set status = 'SUSPENDED' where id = ?",
              List.of(a.value()));
      for (Map.Entry<String, List<Object>> entry : statements.entrySet()) {
        try (PreparedStatement statement = runtime.prepareStatement(entry.getKey())) {
          for (int index = 0; index < entry.getValue().size(); index++) {
            statement.setObject(index + 1, entry.getValue().get(index));
          }
          assertThatThrownBy(statement::execute)
              .as(entry.getKey())
              .hasMessageContaining("permission denied");
        }
      }
    }
    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
  }

  /**
   * Uma transação de negócio que segura a linha da organização (a mudança de configurações a trava)
   * faz a suspensão esperar, e depois ela se aplica: em série, sem deadlock, sem mudança perdida.
   */
  @Test
  void aTransactionHoldingTheOrganizationRowSerializesWithTheSuspension() throws Exception {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("update public.tenants set version = version + 1 where id = ?")) {
        lock.setObject(1, a.value());
        lock.executeUpdate();
      }

      CompletableFuture<List<String>> suspension =
          CompletableFuture.supplyAsync(() -> {
            try {
              return suspend(a, "TERMS_VIOLATION");
            } catch (SQLException failure) {
              throw new IllegalStateException(failure);
            }
          });
      Thread.sleep(500);
      assertThat(suspension).as("waits for the row lock").isNotDone();

      holder.commit();
      assertThat(suspension.get(10, TimeUnit.SECONDS).getFirst()).contains("SUSPENDED 2");
    }
    assertThat(status(a)).startsWith("SUSPENDED TERMS_VIOLATION").endsWith(" 2");
  }

  private List<String> suspend(TenantId tenant, String reason) throws SQLException {
    return operator.suspend(tenant.value(), reason, "OPS-TEST-0001");
  }

  private List<String> reactivate(TenantId tenant, String reason) throws SQLException {
    return operator.reactivate(tenant.value(), reason, "OPS-TEST-0001");
  }

  private static Connection connectAs(Operator operator) throws SQLException {
    return DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(), operator.login(), operator.password());
  }

  // Uma mudança na transação aberta de quem chama, para um teste poder segurar os locks dela.
  private static void change(Connection connection, UUID tenant, String target, String reason)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "select * from public.change_organization_status(?, ?, ?, 'OPS-TEST-0001')")) {
      statement.setObject(1, tenant);
      statement.setString(2, target);
      statement.setString(3, reason);
      statement.executeQuery().close();
    }
  }

  // Um comando fixo executado com o login do próprio operador, com todo valor ligado como
  // parâmetro.
  private static void asOperator(Operator operator, String sql, Object... values)
      throws SQLException {
    try (Connection connection = connectAs(operator);
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setObject(index + 1, values[index]);
      }
      statement.execute();
    }
  }

  // Situação, motivo, presença do instante da suspensão e versão, lidos com o próprio bloco de
  // estado do runbook. A linha é "id status reason suspended_at version"; um instante presente é
  // impresso como data e hora.
  private String status(TenantId tenant) throws SQLException {
    String row = reader.run("status", Map.of("tenant_id", tenant.value())).getFirst();
    String[] parts = row.split(" ");
    String suspendedAt = parts.length > 5 ? "present" : parts[3];
    return parts[1] + " " + parts[2] + " " + suspendedAt + " " + parts[parts.length - 1];
  }

  private List<String> history(TenantId tenant) throws SQLException {
    return reader.run("history", Map.of("tenant_id", tenant.value()));
  }

  private static List<String> audit(TenantId tenant) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            admin.prepareStatement(
                "select action, actor_kind, actor_identity_id, resource_id, correlation_id"
                    + " from public.audit_events where tenant_id = ?"
                    + " and action in ('organization.suspended', 'organization.reactivated')"
                    + " order by occurred_at, id")) {
      statement.setObject(1, tenant.value());
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          rows.add(
              row.getString(1)
                  + " "
                  + row.getString(2)
                  + " "
                  + row.getString(3)
                  + " "
                  + row.getString(4)
                  + " "
                  + row.getString(5));
        }
      }
    }
    return rows;
  }

  // Um comando fixo sobre toda tabela da organização: o número de linhas e um checksum do conteúdo
  // por tabela, com a organização ligada uma vez por tabela como parâmetro.
  private static final String FOOTPRINT =
      "select 'memberships', count(*), coalesce(sum(hashtext(t::text)), 0) from public.memberships t where t.tenant_id = ?"
          + " union all select 'invitations', count(*), coalesce(sum(hashtext(t::text)), 0) from public.invitations t where t.tenant_id = ?"
          + " union all select 'projects', count(*), coalesce(sum(hashtext(t::text)), 0) from public.projects t where t.tenant_id = ?"
          + " union all select 'project_members', count(*), coalesce(sum(hashtext(t::text)), 0) from public.project_members t where t.tenant_id = ?"
          + " union all select 'tasks', count(*), coalesce(sum(hashtext(t::text)), 0) from public.tasks t where t.tenant_id = ?"
          + " union all select 'subscriptions', count(*), coalesce(sum(hashtext(t::text)), 0) from public.subscriptions t where t.tenant_id = ?"
          + " union all select 'usage', count(*), coalesce(sum(hashtext(t::text)), 0) from public.usage t where t.tenant_id = ?"
          + " union all select 'service_principal_links', count(*), coalesce(sum(hashtext(t::text)), 0) from public.service_principal_links t where t.tenant_id = ?";

  private static Map<String, Long> footprint(TenantId tenant) throws SQLException {
    Map<String, Long> counts = new TreeMap<>();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(FOOTPRINT)) {
      for (int index = 1; index <= 8; index++) {
        statement.setObject(index, tenant.value());
      }
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          counts.put(row.getString(1) + ".rows", row.getLong(2));
          counts.put(row.getString(1) + ".content", row.getLong(3));
        }
      }
    }
    return counts;
  }

  // Um comando fixo executado pelo administrador, com todo valor ligado como parâmetro.
  private static void asAdministrator(String sql, Object... values) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setObject(index + 1, values[index]);
      }
      statement.execute();
    }
  }

  private static void assertRefused(ThrowingCall call, String sqlState) {
    assertThatThrownBy(call::run)
        .isInstanceOf(SQLException.class)
        .satisfies(
            failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo(sqlState));
  }

  @FunctionalInterface
  private interface ThrowingCall {
    void run() throws Exception;
  }
}
