package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateTaskUseCase;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators.PaymentOperator;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * Adversarial isolation over the business tables that exist ({@code ISO-05}, the slice unblocked by
 * {@code ORG-02}): two organizations provisioned through the real use case, then every way the
 * runtime role could reach the other one, on a pool of exactly one connection so that every
 * transaction reuses the connection of the previous one.
 *
 * <p>Tables covered: {@code tenants}, {@code memberships}, {@code subscriptions}, {@code usage},
 * {@code audit_events}, {@code provisioning_requests}, and since {@code PRJ-01} {@code projects}
 * and {@code project_members}, since {@code TSK-04} {@code tasks}, and since {@code PAY-02} {@code
 * payments}, {@code payment_status_changes} and {@code payment_divergences}, and since {@code
 * PAY-06} {@code payment_checks}, since {@code PAY-10} {@code payment_treatments}, and since {@code
 * PAY-05} {@code payment_notifications}.
 */
@IntegrationTest
class BusinessTablesIsolationIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String FOREIGN_KEY_VIOLATION = "23503";

  private static HikariDataSource pool;
  private static JdbcClient runtime;
  private static JdbcTenantTransactionRunner runner;
  private static TenantContext a;
  private static TenantContext b;
  private static AuthenticatedIdentity ana;
  private static AuthenticatedIdentity bruno;
  private static String keyOfAna;

  /** Two people, each OWNER of one organization created by the provisioning use case. */
  @BeforeAll
  static void provisionTwoOrganizations(
      @Autowired DataSource migratedApplicationDatabase,
      @Autowired CreateOrganizationUseCase createOrganization,
      @Autowired IdentityRegistry identities) {
    pool = TenantIsolationProbe.runtimePool("business-tables-isolation", 1);
    runtime = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);
    ana = register(identities, "ana");
    bruno = register(identities, "bruno");
    keyOfAna = UUID.randomUUID().toString();
    a =
        new TenantContext(
            createOrganization
                .execute(new CreateOrganizationInput(ana, keyOfAna, "Empresa A", slug()))
                .id(),
            ana.identityId());
    b =
        new TenantContext(
            createOrganization
                .execute(
                    new CreateOrganizationInput(
                        bruno, UUID.randomUUID().toString(), "Empresa B", slug()))
                .id(),
            bruno.identityId());
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  @Test
  void eachOrganizationReadsOnlyItselfAndItsOwnMembers() {
    assertThat(visibleOrganizations(a)).containsExactly(a.tenantId().value());
    assertThat(visibleOrganizations(b)).containsExactly(b.tenantId().value());
    assertThat(visibleMemberships(a)).containsExactly(ana.identityId().value());
    assertThat(visibleMemberships(b)).containsExactly(bruno.identityId().value());
  }

  /** Reading B's rows by identifier from A's transaction finds nothing: the row does not exist. */
  @Test
  void aCannotReadBByIdentifier() {
    assertThat(
            runner.read(
                a,
                () ->
                    runtime
                        .sql("select count(*) from public.tenants where id = :b")
                        .param("b", b.tenantId().value())
                        .query(Long.class)
                        .single()))
        .isZero();
    assertThat(
            runner.read(
                a,
                () ->
                    runtime
                        .sql("select count(*) from public.memberships where tenant_id = :b")
                        .param("b", b.tenantId().value())
                        .query(Long.class)
                        .single()))
        .isZero();
  }

  /**
   * Associating anything with B from A's transaction is refused by the policy's WITH CHECK, in
   * every table the runtime role may write.
   */
  @Test
  void aCannotAttachAnythingToB() {
    UUID other = b.tenantId().value();
    UUID person = ana.identityId().value();
    for (String statement :
        List.of(
            "insert into public.memberships (tenant_id, identity_id, role) values ('"
                + other
                + "', '"
                + person
                + "', 'OWNER')",
            "insert into public.subscriptions (tenant_id, id, plan_code) values ('"
                + other
                + "', gen_random_uuid(), 'FREE')",
            "insert into public.subscriptions"
                + " (tenant_id, id, plan_code, payment_id, starts_at, ends_at) values ('"
                + other
                + "', gen_random_uuid(), 'PRO', gen_random_uuid(), now(),"
                + " now() + interval '30 days')",
            "insert into public.usage (tenant_id) values ('" + other + "')",
            "insert into public.audit_events (tenant_id, id, actor_identity_id, action,"
                + " resource_type, resource_id) values ('"
                + other
                + "', gen_random_uuid(), '"
                + person
                + "', 'organization.provisioned', 'organization', 'x')",
            "insert into public.provisioning_requests (identity_id, operation, idempotency_key,"
                + " payload_hash, organization_id) values ('"
                + person
                + "', 'organization.create', '"
                + UUID.randomUUID()
                + "', '"
                + "0".repeat(64)
                + "', '"
                + other
                + "')",
            "insert into public.tenants (id, slug, name) values ('"
                + UUID.randomUUID()
                + "', '"
                + slug()
                + "', 'Intrusa')")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(visibleMemberships(b)).containsExactly(bruno.identityId().value());
  }

  /**
   * Projects ({@code PRJ-01} to {@code PRJ-03}, {@code ENT-02}): from A's transaction, B's
   * projects, assignments and quota are invisible and unchangeable, even with the counter, name and
   * description privileges; a project cannot be created in B; the columns that are not editable
   * (status, creator, organization, version, dates) refuse any update; and the composite foreign
   * keys refuse what the policy alone would not, a creator or member from B and a project of B
   * attached to A. Without a context nothing is written.
   */
  @Test
  void aReachesNoneOfBsProjectsAndCannotMixThemWithItsOwn(
      @Autowired CreateProjectUseCase create, @Autowired TenantAccessResolver resolver) {
    CreatedProject ofB =
        create.execute(
            new CreateProjectCommand(resolver.resolve(bruno, b.tenantId()), "Projeto de B", null));
    CreatedProject ofA =
        create.execute(
            new CreateProjectCommand(resolver.resolve(ana, a.tenantId()), "Projeto de A", null));
    int counterOfB = runner.read(b, () -> counterHere());

    assertThat(
            runner.read(
                a,
                () ->
                    runtime
                        .sql("select id from public.projects where tenant_id = :b")
                        .param("b", b.tenantId().value())
                        .query(UUID.class)
                        .list()))
        .isEmpty();
    assertThat(
            runner.read(
                a, () -> runtime.sql("select id from public.projects").query(UUID.class).list()))
        .contains(ofA.id().value())
        .doesNotContain(ofB.id().value());
    assertThat(
            runner.execute(
                a,
                () ->
                    runtime
                        .sql("update public.usage set active_projects = 0 where tenant_id = :b")
                        .param("b", b.tenantId().value())
                        .update()))
        .as("the counter privilege reaches no row of B")
        .isZero();
    assertThat(
            runner.execute(
                a,
                () ->
                    runtime
                        .sql("update public.projects set name = 'Tomado' where id = :b")
                        .param("b", ofB.id().value())
                        .update()))
        .as("the name privilege reaches no row of B")
        .isZero();
    assertThat(
            runner.execute(
                a,
                () ->
                    runtime
                        .sql("update public.projects set status = 'ARCHIVED' where id = :b")
                        .param("b", ofB.id().value())
                        .update()))
        .as("the status privilege reaches no row of B")
        .isZero();
    assertThat(
            runner.execute(
                a,
                () ->
                    runtime
                        .sql("delete from public.project_members where tenant_id = :b")
                        .param("b", b.tenantId().value())
                        .update()))
        .as("the assignment delete privilege (PRJ-05) reaches no row of B")
        .isZero();
    assertThat(
            runner.read(
                a,
                () ->
                    runtime
                        .sql("select project_id from public.project_members where tenant_id = :b")
                        .param("b", b.tenantId().value())
                        .query(UUID.class)
                        .list()))
        .as("B's assignments are invisible from A")
        .isEmpty();

    UUID other = b.tenantId().value();
    for (String statement :
        List.of(
            "insert into public.projects (tenant_id, id, name, created_by) values ('"
                + other
                + "', gen_random_uuid(), 'Intruso', '"
                + bruno.identityId()
                + "')",
            "update public.projects set status = 'ARCHIVED', archived_at = now()",
            "update public.projects set created_by = '" + bruno.identityId() + "'",
            "update public.projects set tenant_id = '" + other + "'",
            "update public.projects set version = 0, updated_at = now()",
            "update public.project_members set identity_id = identity_id",
            "delete from public.projects",
            "insert into public.project_members (tenant_id, project_id, identity_id) values ('"
                + other
                + "', '"
                + ofB.id()
                + "', '"
                + ana.identityId()
                + "')")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    UUID own = a.tenantId().value();
    for (String statement :
        List.of(
            "insert into public.projects (tenant_id, id, name, created_by) values ('"
                + own
                + "', gen_random_uuid(), 'Criador de B', '"
                + bruno.identityId()
                + "')",
            "insert into public.project_members (tenant_id, project_id, identity_id) values ('"
                + own
                + "', '"
                + ofA.id()
                + "', '"
                + bruno.identityId()
                + "')",
            "insert into public.project_members (tenant_id, project_id, identity_id) values ('"
                + own
                + "', '"
                + ofB.id()
                + "', '"
                + ana.identityId()
                + "')")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(FOREIGN_KEY_VIOLATION);
    }
    Throwable withoutContext =
        catchThrowable(() ->
            runtime
                .sql(
                    "insert into public.projects (tenant_id, id, name, created_by) values ('"
                        + own
                        + "', gen_random_uuid(), 'Sem contexto', '"
                        + ana.identityId()
                        + "')")
                .update());
    assertThat(sqlState(withoutContext)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runner.read(b, () -> counterHere())).isEqualTo(counterOfB);
  }

  /**
   * Tasks ({@code TSK-04}): from A's transaction, B's tasks are invisible and unreachable by every
   * privilege the runtime role has on {@code tasks}; the columns it may not write (organization,
   * project, creator, version, dates) and {@code DELETE} are refused outright; an insert for B is
   * refused by the policy; and A cannot point its own task at B's project, at a creator or an
   * assignee from B. Every statement is constant with its identifiers bound as parameters.
   */
  @Test
  void aReachesNoneOfBsTasksAndCannotMixThemWithItsOwn(
      @Autowired CreateProjectUseCase createProject,
      @Autowired CreateTaskUseCase createTask,
      @Autowired TenantAccessResolver resolver) {
    TenantAccess inA = resolver.resolve(ana, a.tenantId());
    TenantAccess inB = resolver.resolve(bruno, b.tenantId());
    ProjectId projectOfA =
        createProject.execute(new CreateProjectCommand(inA, "Tarefas de A", null)).id();
    ProjectId projectOfB =
        createProject.execute(new CreateProjectCommand(inB, "Tarefas de B", null)).id();
    TaskId taskOfA =
        createTask
            .execute(
                new CreateTaskCommand(
                    inA, projectOfA, "De A", null, Optional.of(ana.identityId()), Optional.empty()))
            .id();
    TaskId taskOfB =
        createTask
            .execute(
                new CreateTaskCommand(
                    inB,
                    projectOfB,
                    "De B",
                    null,
                    Optional.of(bruno.identityId()),
                    Optional.empty()))
            .id();
    String stateOfB = runner.read(b, () -> taskState(taskOfB));
    Map<String, Object> ids =
        Map.of(
            "a", a.tenantId().value(),
            "b", b.tenantId().value(),
            "taskOfA", taskOfA.value(),
            "taskOfB", taskOfB.value(),
            "projectOfA", projectOfA.value(),
            "projectOfB", projectOfB.value(),
            "ana", ana.identityId().value(),
            "bruno", bruno.identityId().value());

    assertThat(
            runner.read(
                a,
                () ->
                    runtime
                        .sql("select id from public.tasks where tenant_id = :b")
                        .params(ids)
                        .query(UUID.class)
                        .list()))
        .isEmpty();
    assertThat(
            runner.read(
                a, () -> runtime.sql("select id from public.tasks").query(UUID.class).list()))
        .contains(taskOfA.value())
        .doesNotContain(taskOfB.value());
    for (String reaching :
        List.of(
            "update public.tasks set title = 'Tomada' where id = :taskOfB",
            "update public.tasks set status = 'CANCELED' where tenant_id = :b",
            "update public.tasks set assignee_identity_id = null where tenant_id = :b",
            "update public.tasks set due_date = null, description = null where id = :taskOfB")) {
      assertThat(runner.execute(a, () -> runtime.sql(reaching).params(ids).update()))
          .as(reaching)
          .isZero();
    }
    for (String refused :
        List.of(
            "insert into public.tasks (tenant_id, id, project_id, title, created_by)"
                + " values (:b, gen_random_uuid(), :projectOfB, 'Intrusa', :bruno)",
            "update public.tasks set tenant_id = :b where id = :taskOfA",
            "update public.tasks set project_id = :projectOfB where id = :taskOfA",
            "update public.tasks set created_by = :bruno where id = :taskOfA",
            "update public.tasks set version = 0, updated_at = now() where id = :taskOfA",
            "delete from public.tasks where id = :taskOfA",
            "delete from public.tasks where id = :taskOfB")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(refused).params(ids).update()));
      assertThat(sqlState(failure)).as(refused).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    for (String dangling :
        List.of(
            "insert into public.tasks (tenant_id, id, project_id, title, created_by)"
                + " values (:a, gen_random_uuid(), :projectOfB, 'Projeto de B', :ana)",
            "insert into public.tasks (tenant_id, id, project_id, title, created_by)"
                + " values (:a, gen_random_uuid(), :projectOfA, 'Criador de B', :bruno)",
            "update public.tasks set assignee_identity_id = :bruno where id = :taskOfA")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(dangling).params(ids).update()));
      assertThat(sqlState(failure)).as(dangling).isEqualTo(FOREIGN_KEY_VIOLATION);
    }
    Throwable withoutContext =
        catchThrowable(() ->
            runtime
                .sql(
                    "insert into public.tasks (tenant_id, id, project_id, title, created_by)"
                        + " values (:a, gen_random_uuid(), :projectOfA, 'Sem contexto', :ana)")
                .params(ids)
                .update());
    assertThat(sqlState(withoutContext)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runner.read(b, () -> taskState(taskOfB))).isEqualTo(stateOfB);
  }

  /**
   * Payments ({@code PAY-02}): from A's transaction, B's payments are invisible and unreachable by
   * every privilege the runtime role has on them; nothing can be written into B's payments, history
   * or divergences; A cannot ask in the name of a person from B, nor record a divergence on B's
   * payment as if it were its own; and an open payment of B does not get in the way of A's.
   */
  @Test
  void aReachesNoneOfBsPaymentsAndCannotMixThemWithItsOwn() {
    UUID paymentOfA = UUID.randomUUID();
    UUID paymentOfB = UUID.randomUUID();
    Map<String, Object> ids =
        Map.of(
            "a", a.tenantId().value(),
            "b", b.tenantId().value(),
            "paymentOfA", paymentOfA,
            "paymentOfB", paymentOfB,
            "ana", ana.identityId().value(),
            "bruno", bruno.identityId().value());
    String insert =
        "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
            + " amount_cents, currency, method, provider, idempotency_key, payload_hash) values"
            + " (%s, %s, %s, 'PRO', 30, 4990, 'BRL', 'CREDIT_CARD', 'SIMULATED',"
            + " gen_random_uuid()::text, repeat('0', 64))";
    String divergence =
        "insert into public.payment_divergences (tenant_id, id, payment_id, provider_reference,"
            + " amount_cents, currency, reason)"
            + " values (%s, gen_random_uuid(), %s, 'SIM-1', 4990, 'BRL', 'LATE_PAYMENT')";
    String ofB = insert.formatted(":b", ":paymentOfB", ":bruno");
    String ofA = insert.formatted(":a", ":paymentOfA", ":ana");
    assertThat(runner.execute(b, () -> runtime.sql(ofB).params(ids).update())).isEqualTo(1);
    assertThat(runner.execute(a, () -> runtime.sql(ofA).params(ids).update())).isEqualTo(1);
    String stateOfB = runner.read(b, () -> paymentState(paymentOfB));

    assertThat(
            runner.read(
                a, () -> runtime.sql("select id from public.payments").query(UUID.class).list()))
        .containsExactly(paymentOfA);
    for (String reaching :
        List.of(
            "update public.payments set status = 'CANCELED' where id = :paymentOfB",
            "update public.payments set provider_reference = 'SIM-1' where tenant_id = :b",
            "update public.payments set status = 'CONFIRMED', provider_reference = 'SIM-1',"
                + " confirmed_at = now() where id = :paymentOfB")) {
      assertThat(runner.execute(a, () -> runtime.sql(reaching).params(ids).update()))
          .as(reaching)
          .isZero();
    }
    for (String refused :
        List.of(
            insert.formatted(":b", "gen_random_uuid()", ":bruno"),
            divergence.formatted(":b", ":paymentOfB"),
            "insert into public.payment_status_changes (tenant_id, payment_id, version,"
                + " from_status, to_status, changed_at)"
                + " values (:b, :paymentOfB, 1, 'CREATED', 'CONFIRMED', now())",
            "update public.payments set tenant_id = :b where id = :paymentOfA",
            "delete from public.payments where id = :paymentOfB")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(refused).params(ids).update()));
      assertThat(sqlState(failure)).as(refused).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    for (String dangling :
        List.of(
            insert.formatted(":a", "gen_random_uuid()", ":bruno"),
            divergence.formatted(":a", ":paymentOfB"))) {
      Throwable failure =
          catchThrowable(() ->
              runner.run(
                  a,
                  () -> {
                    // A's own payment is finished first: the open one would be refused before the
                    // reference to the person from B is looked at.
                    runtime
                        .sql(
                            "update public.payments set status = 'CANCELED' where id = :paymentOfA")
                        .params(ids)
                        .update();
                    runtime.sql(dangling).params(ids).update();
                  }));
      assertThat(sqlState(failure)).as(dangling).isEqualTo(FOREIGN_KEY_VIOLATION);
    }
    for (String withoutContext : List.of(ofA, divergence.formatted(":a", ":paymentOfA"))) {
      Throwable failure = catchThrowable(() -> runtime.sql(withoutContext).params(ids).update());
      assertThat(sqlState(failure)).as(withoutContext).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(runner.read(b, () -> paymentState(paymentOfB))).isEqualTo(stateOfB);
  }

  /**
   * When the payments of B are asked about at the provider ({@code PAY-06}) is not A's to see or to
   * decide: postponing a check would leave B waiting for what it has already paid. The one place
   * where both appear is the lookup of the routine, which tells the two identifiers and nothing
   * else.
   */
  @Test
  void aNeitherSeesNorMovesTheChecksOfBsPayments() {
    UUID paymentOfB = UUID.randomUUID();
    Map<String, Object> ids =
        Map.of(
            "a", a.tenantId().value(),
            "b", b.tenantId().value(),
            "paymentOfB", paymentOfB,
            "bruno", bruno.identityId().value());
    runner.run(
        b,
        () -> {
          runtime
              .sql(
                  "update public.payments set status = 'CANCELED' where status in ('CREATED',"
                      + " 'AWAITING_PAYMENT', 'PROCESSING')")
              .update();
          runtime
              .sql(
                  "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
                      + " amount_cents, currency, method, provider, idempotency_key, payload_hash)"
                      + " values (:b, :paymentOfB, :bruno, 'PRO', 30, 4990, 'BRL', 'CREDIT_CARD',"
                      + " 'SIMULATED', gen_random_uuid()::text, repeat('0', 64))")
              .params(ids)
              .update();
        });
    String check =
        "select next_check_at::text from public.payment_checks where payment_id = :paymentOfB";
    String nextOfB =
        runner.read(b, () -> runtime.sql(check).params(ids).query(String.class).single());

    assertThat(runner.read(a, () -> runtime.sql(check).params(ids).query(String.class).list()))
        .isEmpty();
    for (String reaching :
        List.of(
            "update public.payment_checks set next_check_at = null where payment_id = :paymentOfB",
            "update public.payment_checks set checked_at = now() where tenant_id = :b")) {
      assertThat(runner.execute(a, () -> runtime.sql(reaching).params(ids).update()))
          .as(reaching)
          .isZero();
    }
    for (String refused :
        List.of(
            "insert into public.payment_checks (tenant_id, payment_id) values (:b, :paymentOfB)",
            "update public.payment_checks set tenant_id = :b",
            "delete from public.payment_checks where payment_id = :paymentOfB")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(refused).params(ids).update()));
      assertThat(sqlState(failure)).as(refused).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    Throwable dangling =
        catchThrowable(() ->
            runner.run(
                a,
                () ->
                    runtime
                        .sql(
                            "insert into public.payment_checks (tenant_id, payment_id)"
                                + " values (:a, :paymentOfB)")
                        .params(ids)
                        .update()));
    assertThat(sqlState(dangling)).isEqualTo(FOREIGN_KEY_VIOLATION);
    assertThat(runtime.sql(check).params(ids).query(String.class).list())
        .as("no tenant context, no rows")
        .isEmpty();
    assertThat(runner.read(b, () -> runtime.sql(check).params(ids).query(String.class).single()))
        .isEqualTo(nextOfB);
  }

  /**
   * What the provider announced about B's payments ({@code PAY-05}) is not A's to read, to answer
   * or to add to: an announcement written into another organization would decide what is asked
   * about its money. Nobody removes one, not even its own.
   */
  @Test
  void aReachesNothingOfWhatWasAnnouncedAboutThePaymentsOfB() throws SQLException {
    UUID paymentOfB = PaymentFixture.confirmed(b.tenantId(), Instant.now());
    Map<String, Object> ids =
        Map.of("a", a.tenantId().value(), "b", b.tenantId().value(), "paymentOfB", paymentOfB);
    runner.run(
        b,
        () ->
            runtime
                .sql(
                    "insert into public.payment_notifications (tenant_id, payment_id,"
                        + " provider_reference) values (:b, :paymentOfB, 'ORDE_OF_B')")
                .params(ids)
                .update());
    String announced =
        "select answered_at is null from public.payment_notifications"
            + " where payment_id = :paymentOfB";

    assertThat(runner.read(a, () -> runtime.sql(announced).params(ids).query().listOfRows()))
        .isEmpty();
    for (String reaching :
        List.of(
            "update public.payment_notifications set answered_at = now()"
                + " where payment_id = :paymentOfB",
            "update public.payment_notifications set received_at = now() where tenant_id = :b")) {
      assertThat(runner.execute(a, () -> runtime.sql(reaching).params(ids).update()))
          .as(reaching)
          .isZero();
    }
    for (String refused :
        List.of(
            "insert into public.payment_notifications (tenant_id, payment_id, provider_reference)"
                + " values (:b, :paymentOfB, 'ORDE_OF_A')",
            "update public.payment_notifications set tenant_id = :b",
            "update public.payment_notifications set provider_reference = 'ORDE_OF_A'")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(refused).params(ids).update()));
      assertThat(sqlState(failure)).as(refused).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    Throwable dangling =
        catchThrowable(() ->
            runner.run(
                a,
                () ->
                    runtime
                        .sql(
                            "insert into public.payment_notifications (tenant_id, payment_id,"
                                + " provider_reference) values (:a, :paymentOfB, 'ORDE_OF_A')")
                        .params(ids)
                        .update()));
    assertThat(sqlState(dangling)).isEqualTo(FOREIGN_KEY_VIOLATION);
    Throwable removed =
        catchThrowable(() ->
            runner.run(b, () -> runtime.sql("delete from public.payment_notifications").update()));
    assertThat(sqlState(removed)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runtime.sql(announced).params(ids).query().listOfRows())
        .as("no tenant context, no rows")
        .isEmpty();
    assertThat(
            runner.read(b, () -> runtime.sql(announced).params(ids).query(Boolean.class).single()))
        .isTrue();
  }

  /**
   * What happened to the money of B ({@code PAY-10}) is B's to know: from A's transaction its
   * divergences and treatments are invisible, also when they are asked for by payment, and so are
   * everybody's without a tenant context. What the organization is not told, the charge at the
   * provider, the operator and the request, is refused even about A's own.
   */
  @Test
  void aReadsNothingOfWhatHappenedToTheMoneyOfB() throws SQLException {
    PaymentOperator operator = PaymentOperators.register();
    Map<TenantContext, UUID> payments = new HashMap<>();
    for (TenantContext owner : List.of(a, b)) {
      TenantId tenant = owner.tenantId();
      UUID payment = PaymentFixture.confirmed(tenant, Instant.now());
      operator.treat(
          tenant, PaymentFixture.diverged(tenant, payment), "MONEY_RETURNED", "PAG-TEST-0012");
      operator.reverse(tenant, new PaymentId(payment), "REFUND", "PAG-TEST-0012");
      payments.put(owner, payment);
    }

    Map<String, Integer> rowsOfAPayment = Map.of("payment_divergences", 1, "payment_treatments", 2);
    for (Map.Entry<String, Integer> table : rowsOfAPayment.entrySet()) {
      String all = "select payment_id from public." + table.getKey();
      String ofB = all + " where payment_id = :paymentOfB";
      Map<String, UUID> paymentOfB = Map.of("paymentOfB", payments.get(b));
      assertThat(runner.read(a, () -> runtime.sql(all).query(UUID.class).list()))
          .as(all)
          .hasSize(table.getValue())
          .containsOnly(payments.get(a));
      assertThat(runner.read(a, () -> runtime.sql(ofB).params(paymentOfB).query(UUID.class).list()))
          .as(ofB)
          .isEmpty();
      assertThat(runner.read(b, () -> runtime.sql(ofB).params(paymentOfB).query(UUID.class).list()))
          .as(ofB)
          .hasSize(table.getValue());
      assertThat(runtime.sql(all).query(UUID.class).list()).as("no tenant context").isEmpty();
    }
    for (String refused :
        List.of(
            "select provider_reference from public.payment_divergences",
            "select provider_reference from public.payment_treatments",
            "select operator_id from public.payment_treatments",
            "select reference from public.payment_treatments",
            "select * from public.payment_treatments")) {
      Throwable failure =
          catchThrowable(() -> runner.read(a, () -> runtime.sql(refused).query().listOfRows()));
      assertThat(sqlState(failure)).as(refused).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  private static String paymentState(UUID payment) {
    return runtime
        .sql(
            "select status || '|' || coalesce(provider_reference, '-') || '|' || version"
                + " from public.payments where id = :id")
        .param("id", payment)
        .query(String.class)
        .single();
  }

  private static String taskState(TaskId task) {
    return runtime
        .sql(
            "select title || '|' || status || '|' || coalesce(assignee_identity_id::text, '-')"
                + " || '|' || version from public.tasks where id = :id")
        .param("id", task.value())
        .query(String.class)
        .single();
  }

  private static int counterHere() {
    return runtime.sql("select active_projects from public.usage").query(Integer.class).single();
  }

  /** Changing or removing B's rows is impossible from A, and for most tables from anywhere. */
  @Test
  void aCannotChangeOrRemoveBsRows() {
    for (String statement :
        List.of(
            "update public.tenants set slug = 'tomada' where id = '" + b.tenantId() + "'",
            "delete from public.tenants where id = '" + b.tenantId() + "'",
            "update public.memberships set tenant_id = '" + a.tenantId() + "'",
            "delete from public.memberships where tenant_id = '" + b.tenantId() + "'",
            "update public.subscriptions set plan_code = 'PRO'",
            "delete from public.usage",
            "delete from public.audit_events",
            "delete from public.provisioning_requests")) {
      Throwable failure =
          catchThrowable(() -> runner.run(a, () -> runtime.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(visibleOrganizations(b)).containsExactly(b.tenantId().value());
  }

  /**
   * Organization settings ({@code ORG-03}) let the runtime role change the name and version of an
   * organization. From A's transaction the canonical policy hides B's row: the update changes zero
   * rows and B keeps its name and version.
   */
  @Test
  void aRenamesNoneOfBsOrganizationWithTheSettingsPrivilege() {
    String before =
        runner.read(
            b,
            () ->
                runtime
                    .sql("select name || ' ' || version from public.tenants")
                    .query(String.class)
                    .single());
    int changed =
        runner.execute(
            a,
            () ->
                runtime
                    .sql(
                        "update public.tenants set name = 'Tomada', version = version + 1 where id = ?")
                    .param(b.tenantId().value())
                    .update());

    assertThat(changed).isZero();
    assertThat(
            runner.read(
                b,
                () ->
                    runtime
                        .sql("select name || ' ' || version from public.tenants")
                        .query(String.class)
                        .single()))
        .isEqualTo(before);
  }

  /**
   * Member administration ({@code ACC-02}) lets the runtime role change the role and status of a
   * membership. That privilege never reaches B: from A's transaction the canonical policy hides B's
   * rows, so an update aimed at them changes zero rows, and B's members keep their roles.
   */
  @Test
  void aChangesNoneOfBsMembershipsWithTheRoleAndStatusPrivilege() {
    List<UUID> membersOfB = visibleMemberships(b);
    int changed =
        runner.execute(
            a,
            () ->
                runtime
                    .sql(
                        "update public.memberships set role = 'VIEWER', status = 'REVOKED'"
                            + " where tenant_id = ?")
                    .param(b.tenantId().value())
                    .update());

    assertThat(changed).isZero();
    assertThat(visibleMemberships(b)).containsExactlyElementsOf(membersOfB);
    assertThat(
            runner.read(
                b,
                () ->
                    runtime
                        .sql(
                            "select count(*) from public.memberships"
                                + " where role = 'OWNER' and status = 'ACTIVE'")
                        .query(Long.class)
                        .single()))
        .isEqualTo(1);
  }

  /** A → B → A on the same connection: no context, row or setting carries over. */
  @Test
  void switchingOrganizationsOnTheSameConnectionLeavesNothingBehind() {
    for (int round = 0; round < 3; round++) {
      assertThat(visibleOrganizations(a)).containsExactly(a.tenantId().value());
      assertThat(visibleOrganizations(b)).containsExactly(b.tenantId().value());
    }
    assertThat(
            runtime
                .sql("select coalesce(current_setting('app.tenant_id', true), '')")
                .query(String.class)
                .single())
        .as("after the transactions, the pooled connection has no tenant")
        .isEmpty();
    assertThat(runtime.sql("select count(*) from public.tenants").query(Long.class).single())
        .isZero();
  }

  /** A transaction of A that fails leaves the connection clean for the next one. */
  @Test
  void aRolledBackTransactionDoesNotContaminateTheNext() {
    Throwable failure =
        catchThrowable(() ->
            runner.run(
                a,
                () -> {
                  runtime.sql("select 1 from public.tenants").query().listOfRows();
                  throw new IllegalStateException("business failure");
                }));
    assertThat(failure).isInstanceOf(IllegalStateException.class);

    assertThat(visibleOrganizations(b)).containsExactly(b.tenantId().value());
    assertThat(runtime.sql("select count(*) from public.memberships").query(Long.class).single())
        .isZero();
  }

  /** The runtime role cannot switch Row-Level Security off or take another role. */
  @Test
  void theRuntimeRoleCannotStepAroundThePolicies() {
    Throwable rowSecurityOff =
        catchThrowable(() ->
            runner.read(
                a,
                () -> {
                  runtime.sql("set local row_security = off").update();
                  return runtime
                      .sql("select count(*) from public.tenants")
                      .query(Long.class)
                      .single();
                }));
    assertThat(sqlState(rowSecurityOff))
        .as("with row_security off, a query subject to a policy fails instead of seeing all rows")
        .isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(rowSecurityOff)
        .hasRootCauseMessage(
            "ERROR: query would be affected by row-level security policy for table \"tenants\"");
    for (String role : List.of("nexus_migrator", "nexus_lookup", "postgres")) {
      Throwable switched = catchThrowable(() -> runtime.sql("set role " + role).update());
      assertThat(sqlState(switched)).as(role).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  @Test
  void withoutAContextNothingIsVisibleOrWritable() {
    assertThat(runtime.sql("select count(*) from public.tenants").query(Long.class).single())
        .isZero();
    assertThat(runtime.sql("select count(*) from public.memberships").query(Long.class).single())
        .isZero();
    Throwable write =
        catchThrowable(() ->
            runtime
                .sql("insert into public.usage (tenant_id) values ('" + a.tenantId() + "')")
                .update());
    assertThat(sqlState(write)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  /**
   * Identities get nothing they were not given: Bruno resolves his own organization and is told
   * Ana's does not exist; the idempotency lookup tells him nothing about Ana's key.
   */
  @Test
  void anIdentityReachesOnlyWhatItsMembershipsGrant(@Autowired TenantAccessResolver resolver) {
    assertThat(resolver.resolve(bruno, b.tenantId()).context().tenantId()).isEqualTo(b.tenantId());
    assertThat(catchThrowable(() -> resolver.resolve(bruno, a.tenantId())))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(
            runtime
                .sql(
                    "select count(*) from lookup.provisioning_result(:identity,"
                        + " 'organization.create', :key)")
                .param("identity", bruno.identityId().value())
                .param("key", keyOfAna)
                .query(Long.class)
                .single())
        .isZero();
  }

  private static List<UUID> visibleOrganizations(TenantContext context) {
    return runner.read(
        context, () -> runtime.sql("select id from public.tenants").query(UUID.class).list());
  }

  private static List<UUID> visibleMemberships(TenantContext context) {
    return runner.read(
        context,
        () -> runtime.sql("select identity_id from public.memberships").query(UUID.class).list());
  }

  private static AuthenticatedIdentity register(IdentityRegistry identities, String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static String slug() {
    return "iso-" + UUID.randomUUID().toString().substring(0, 13);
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
