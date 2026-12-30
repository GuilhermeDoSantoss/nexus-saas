package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code EXPLAIN (ANALYZE, BUFFERS)} of the runtime statements on the tables that exist, executed
 * the way production executes them ({@code ISO-05}): as the runtime role, inside a transaction
 * bound to one organization, so the Row-Level Security predicate is part of every plan.
 *
 * <p>The dataset mixes organization sizes: 1,000 organizations, one with 2,000 members (50 of them
 * removed), one with 3, and 298 with 60: 19,883 memberships. Projects and tasks follow the same
 * sizes: 40 projects (half of them archived) of 100 tasks, one of 3 tasks, and two of 50 tasks in
 * each medium organization: 33,803 tasks. Payments are more than any real organization will have:
 * 500 in the large one and 5 in each of the others with members, 1,995 in all, one of them open in
 * each organization. Statistics are collected before planning.
 *
 * <p>The assertions do not name plan nodes or indexes. Each one bounds the rows a statement
 * <em>examines</em> on the table (rows produced plus rows removed by filters, over all loops): a
 * statement of one organization must never examine rows of other organizations. That property is
 * what the tenant-leading keys exist for, and it fails for a sequential scan of a large table, a
 * policy predicate the planner cannot use, or a missing key, whatever the plan is called. Tiny
 * tables (the two-row plan catalog) are measured and logged without a bound: a sequential scan is
 * the right plan there. For the same reason a bounded table needs enough rows of other
 * organizations, whatever the other suites left in the shared database: while the measured
 * organization held a quarter of the memberships and all the participations, reading the whole
 * table was a sensible plan, and two bounds passed or failed with the order of the suites. Timings
 * and buffers are logged for the record, never asserted: they are laboratory figures from a test
 * container, not production numbers.
 */
@IntegrationTest
class RuntimeQueryPlansIntegrationTest {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(RuntimeQueryPlansIntegrationTest.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String ISSUER = "https://plan.test.invalid/realms/runtime";

  private static final int ORGANIZATIONS = 1_000;
  private static final int LARGE_MEMBERS = 2_000;
  private static final int LARGE_REMOVED = 50;
  private static final int MEDIUM_ORGANIZATIONS = 298;
  private static final int MEDIUM_MEMBERS = 60;
  private static final int LARGE_INVITATIONS = 3_000;
  private static final int MEDIUM_INVITATIONS = 5;
  private static final int LARGE_ACTIVE_PROJECTS = 20;
  private static final int LARGE_PROJECT_TASKS = 100;
  private static final int SMALL_PROJECT_TASKS = 3;

  /** Members of the large organization who participate in all of its projects. */
  private static final int LARGE_PARTICIPANTS = 5;

  /** Members of each medium organization who participate in all of its projects. */
  private static final int MEDIUM_PARTICIPANTS = 20;

  /**
   * The large organization's projects in which its last member participates, half of them active.
   */
  private static final int ASSIGNED_PROJECTS = 4;

  private static final int MEDIUM_PROJECT_TASKS = 50;
  private static final int LARGE_PAYMENTS = 500;
  private static final int OTHER_PAYMENTS = 5;

  private static UUID large;
  private static UUID small;
  private static UUID ownerOfLarge;
  private static UUID participantOfLarge;

  /**
   * Seeded by the superuser, analyzed by the owner of the tables. The data source parameter makes
   * the application context (and therefore the migrations) start before the seed.
   */
  @BeforeAll
  static void seedOrganizationsOfDifferentSizes(@Autowired DataSource migratedApplicationDatabase)
      throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      statement.execute(
          "create temporary table plan_org (n int primary key, id uuid not null default"
              + " gen_random_uuid())");
      statement.execute(
          "insert into plan_org (n) select n from generate_series(1, " + ORGANIZATIONS + ") n");
      statement.execute(
          "insert into public.tenants (id, slug, name) select id, 'plan-runtime-' || n || '-'"
              + " || substr(id::text, 1, 8), 'Plano ' || n from plan_org");
      // Organization 1 is large, 2 is small, 3 to 300 are medium, the rest have no member.
      statement.execute(
          "create temporary table plan_member (org int not null, n int not null, id uuid not null"
              + " default gen_random_uuid())");
      statement.execute(
          "insert into plan_member (org, n) select 1, n from generate_series(1, "
              + LARGE_MEMBERS
              + ") n");
      statement.execute(
          "insert into plan_member (org, n) select 2, n from generate_series(1, 3) n");
      statement.execute(
          "insert into plan_member (org, n) select o, n from generate_series(3, "
              + (2 + MEDIUM_ORGANIZATIONS)
              + ") o, generate_series(1, "
              + MEDIUM_MEMBERS
              + ") n");
      statement.execute(
          "insert into public.identities (id, issuer, subject) select id, '"
              + ISSUER
              + "', 'plan-runtime-' || id from plan_member");
      statement.execute(
          "insert into public.memberships (tenant_id, identity_id, role) select o.id, m.id,"
              + " case when m.n = 1 then 'OWNER' else 'MEMBER' end"
              + " from plan_member m join plan_org o on o.n = m.org");
      statement.execute(
          "update public.memberships set status = 'REVOKED', revoked_at = now()"
              + " where tenant_id = (select id from plan_org where n = 1) and identity_id in"
              + " (select id from plan_member where org = 1 and n between 2 and "
              + (LARGE_REMOVED + 1)
              + ")");
      statement.execute(
          "insert into public.provisioning_requests (identity_id, operation, idempotency_key,"
              + " payload_hash, organization_id) select m.id, 'organization.create',"
              + " gen_random_uuid()::text, repeat('0', 64), o.id"
              + " from plan_member m join plan_org o on o.n = m.org where m.n = 1");
      // Invitations (ACC-03): many in the large organization, a few in each medium one, two in the
      // small one; one minute apart, each sent by the organization's owner, every address distinct.
      statement.execute(
          "insert into public.invitations (tenant_id, id, email, role, token_hash, created_at,"
              + " expires_at, invited_by)"
              + " select o.id, gen_random_uuid(), 'p' || i || '-' || o.n || '@example.com', 'MEMBER',"
              + " decode(md5(random()::text) || md5(random()::text), 'hex'),"
              + " timestamptz '2026-01-01 00:00:00+00' + i * interval '1 minute',"
              + " timestamptz '2026-01-01 00:00:00+00' + i * interval '1 minute'"
              + " + interval '168 hours', m.id"
              + " from plan_org o join plan_member m on m.org = o.n and m.n = 1,"
              + " generate_series(1, case when o.n = 1 then "
              + LARGE_INVITATIONS
              + " when o.n = 2 then 2 else "
              + MEDIUM_INVITATIONS
              + " end) i");
      // Projects and tasks (WEB-05): odd projects of the large organization are active, even ones
      // archived; every status in turn, a due date on one task in three.
      statement.execute(
          "create temporary table plan_project (org int not null, n int not null, tasks int not"
              + " null, id uuid not null default gen_random_uuid())");
      statement.execute(
          "insert into plan_project (org, n, tasks) select o.n, p, case when o.n = 1 then "
              + LARGE_PROJECT_TASKS
              + " when o.n = 2 then "
              + SMALL_PROJECT_TASKS
              + " else "
              + MEDIUM_PROJECT_TASKS
              + " end from plan_org o, generate_series(1, case when o.n = 1 then "
              + 2 * LARGE_ACTIVE_PROJECTS
              + " when o.n = 2 then 1 else 2 end) p where o.n <= "
              + (2 + MEDIUM_ORGANIZATIONS));
      statement.execute(
          "insert into public.projects (tenant_id, id, name, status, archived_at, created_by)"
              + " select o.id, p.id, 'Plano ' || p.n,"
              + " case when o.n = 1 and p.n % 2 = 0 then 'ARCHIVED' else 'ACTIVE' end,"
              + " case when o.n = 1 and p.n % 2 = 0 then now() end, m.id"
              + " from plan_project p join plan_org o on o.n = p.org"
              + " join plan_member m on m.org = p.org and m.n = 1");
      statement.execute(
          "insert into public.tasks (tenant_id, id, project_id, title, status, due_date,"
              + " created_by, created_at) select o.id, gen_random_uuid(), p.id, 'Plano ' || t,"
              + " (array['TODO','IN_PROGRESS','BLOCKED','DONE','CANCELED'])[1 + t % 5],"
              + " case when t % 3 = 0 then date '2026-12-01' + t end, m.id,"
              + " timestamptz '2026-01-01 00:00:00+00' + t * interval '1 minute'"
              + " from plan_project p join plan_org o on o.n = p.org"
              + " join plan_member m on m.org = p.org and m.n = 1, generate_series(1, p.tasks) t");
      // Payments (PAY-02): the first of each organization is open, the others were declined.
      statement.execute(
          "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
              + " amount_cents, currency, method, status, provider, provider_reference,"
              + " idempotency_key, payload_hash, created_at)"
              + " select o.id, gen_random_uuid(), m.id, 'PRO', 30, 4990,"
              + " 'BRL', 'CREDIT_CARD', case when p = 1 then 'PROCESSING' else 'DECLINED' end,"
              + " 'SIMULATED', 'plan-runtime-charge-' || o.n || '-' || p,"
              + " 'plan-runtime-payment-' || p, repeat('0', 64),"
              + " timestamptz '2026-01-01 00:00:00+00' + p * interval '1 minute'"
              + " from plan_org o join plan_member m on m.org = o.n and m.n = 1,"
              + " generate_series(1, case when o.n = 1 then "
              + LARGE_PAYMENTS
              + " else "
              + OTHER_PAYMENTS
              + " end) p");
      // In the large organization, the last member participates in the first projects and the ones
      // before them in every project; in the medium ones, the first members in every project.
      statement.execute(
          "insert into public.project_members (tenant_id, project_id, identity_id)"
              + " select o.id, p.id, m.id from plan_project p"
              + " join plan_org o on o.n = p.org"
              + " join plan_member m on m.org = p.org and (p.org > 2 and m.n <= "
              + MEDIUM_PARTICIPANTS
              + " or p.org = 1 and (m.n = "
              + LARGE_MEMBERS
              + " and p.n <= "
              + ASSIGNED_PROJECTS
              + " or m.n between "
              + (LARGE_MEMBERS - LARGE_PARTICIPANTS)
              + " and "
              + (LARGE_MEMBERS - 1)
              + "))");
      try (ResultSet row =
          statement.executeQuery(
              "select (select id from plan_org where n = 1), (select id from plan_org where n = 2),"
                  + " (select id from plan_member where org = 1 and n = 1),"
                  + " (select id from plan_member where org = 1 and n = "
                  + LARGE_MEMBERS
                  + ")")) {
        row.next();
        large = row.getObject(1, UUID.class);
        small = row.getObject(2, UUID.class);
        ownerOfLarge = row.getObject(3, UUID.class);
        participantOfLarge = row.getObject(4, UUID.class);
      }
    }
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement()) {
      statement.execute(
          "analyze public.tenants, public.memberships, public.identities,"
              + " public.provisioning_requests, public.invitations, public.projects,"
              + " public.project_members, public.tasks, public.payments,"
              + " public.payment_checks");
    }
    LOGGER.info("PostgreSQL under test: {}", serverVersion());
  }

  /** Reading one organization ({@code ORG-03}) examines its own row only. */
  @Test
  void readingAnOrganizationExaminesItsOwnRow() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "select id, slug, name, status, version from public.tenants where id = ?",
            large);

    assertThat(plan.examined("tenants")).isEqualTo(1);
  }

  /** Renaming ({@code ORG-03}): the guarded update reaches one row; rolled back afterwards. */
  @Test
  void renamingAnOrganizationExaminesItsOwnRow() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "update public.tenants set name = 'Renomeada', version = version + 1"
                + " where id = ? and version = 0 and status = 'ACTIVE' returning version",
            large);

    assertThat(plan.examined("tenants")).isEqualTo(1);
  }

  /**
   * The collaboration view ({@code ACC-02}): a page of 51 rows for the large organization, all
   * three rows of the small one, and never a row of another organization.
   */
  @Test
  void aPageOfCollaboratorsExaminesOnlyThatPageOfItsOrganization() throws SQLException {
    String firstPage =
        "select identity_id from public.memberships where tenant_id = ? and status = 'ACTIVE'"
            + " order by identity_id limit 51";

    Plan ofLarge = asRuntime(large, firstPage, large);
    Plan ofSmall = asRuntime(small, firstPage, small);

    assertThat(ofLarge.returned()).isEqualTo(51);
    assertThat(ofLarge.examined("memberships")).isLessThanOrEqualTo(51 + LARGE_REMOVED);
    assertThat(ofSmall.returned()).isEqualTo(3);
    assertThat(ofSmall.examined("memberships")).isEqualTo(3);
  }

  /**
   * The history of removed members ({@code ACC-02}) filters the status inside the organization's
   * key range: it examines up to every membership of that organization, never another's. Measured
   * on the largest organization of the dataset, this is the known cost recorded in the
   * documentation; a status index would only be justified by far larger organizations.
   */
  @Test
  void theHistoryOfRemovedMembersStaysInsideTheOrganization() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "select identity_id, role, status, created_at, revoked_at from public.memberships"
                + " where tenant_id = ? and status = 'REVOKED' order by identity_id limit 51",
            large);

    assertThat(plan.returned()).isEqualTo(LARGE_REMOVED);
    assertThat(plan.examined("memberships")).isLessThanOrEqualTo(LARGE_MEMBERS);
  }

  /**
   * The size of the collaboration view ({@code WEB-05}): counting walks the memberships of the
   * organization, removed ones included, and none of another.
   */
  @Test
  void countingTheActiveMembersStaysInsideTheOrganization() throws SQLException {
    String count =
        "select count(*) from public.memberships where tenant_id = ? and status = 'ACTIVE'";

    assertThat(asRuntime(large, count, large).examined("memberships"))
        .isLessThanOrEqualTo(LARGE_MEMBERS);
    assertThat(asRuntime(small, count, small).examined("memberships")).isEqualTo(3);
  }

  /**
   * The indicators of the summary ({@code WEB-05}) examine the projects of the organization and, at
   * worst, all of its tasks: PostgreSQL chooses between walking the active projects one by one and
   * reading the tasks of the organization at once. Never a row of another organization, which is
   * why no index of their own was created for them.
   */
  @Test
  void theIndicatorsStayInsideTheOrganization() throws SQLException {
    String indicators = indicatorsOf("");

    Plan ofLarge = asRuntime(large, indicators, large, large);
    Plan ofSmall = asRuntime(small, indicators, small, small);

    assertThat(ofLarge.returned()).isEqualTo(1);
    assertThat(ofLarge.examined("projects")).isEqualTo(2 * LARGE_ACTIVE_PROJECTS);
    assertThat(ofLarge.examined("tasks"))
        .isBetween(
            (long) LARGE_ACTIVE_PROJECTS * LARGE_PROJECT_TASKS,
            2L * LARGE_ACTIVE_PROJECTS * LARGE_PROJECT_TASKS);
    assertThat(ofSmall.examined("projects")).isEqualTo(1);
    assertThat(ofSmall.examined("tasks")).isEqualTo(SMALL_PROJECT_TASKS);
  }

  /**
   * The same indicators for whoever reads only the projects they participate in, which is what
   * three of the five roles are answered: the participation is one more condition on the projects,
   * and it never makes the statement leave the organization.
   */
  @Test
  void theIndicatorsOfAParticipantStayInsideTheOrganization() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            indicatorsOf(
                " and exists (select 1 from public.project_members pm where pm.tenant_id ="
                    + " p.tenant_id and pm.project_id = p.id and pm.identity_id = ?)"),
            large,
            participantOfLarge,
            large);

    int projects = 2 * LARGE_ACTIVE_PROJECTS;
    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("project_members"))
        .isBetween(
            (long) ASSIGNED_PROJECTS, (long) LARGE_PARTICIPANTS * projects + ASSIGNED_PROJECTS);
    assertThat(plan.examined("projects")).isBetween((long) ASSIGNED_PROJECTS, (long) projects);
    assertThat(plan.examined("tasks"))
        .isBetween(
            (long) ASSIGNED_PROJECTS / 2 * LARGE_PROJECT_TASKS,
            (long) projects * LARGE_PROJECT_TASKS);
  }

  /** The statement of the summary, with {@code readable} as the condition on the projects. */
  private static String indicatorsOf(String readable) {
    return """
    with visible as (select p.id, p.status from public.projects p where p.tenant_id = ?%s)
    select (select count(*) from visible where status = 'ACTIVE') as active_projects,
           (select count(*) from visible where status = 'ARCHIVED') as archived_projects,
           count(*) filter (where t.status = 'TODO') as todo,
           count(*) filter (where t.status = 'IN_PROGRESS') as in_progress,
           count(*) filter (where t.status = 'BLOCKED') as blocked,
           count(*) filter (where t.status = 'DONE') as done,
           count(*) filter (where t.status = 'CANCELED') as canceled,
           count(*) filter (where t.due_date < date '2026-12-28'
                              and t.status in ('TODO', 'IN_PROGRESS', 'BLOCKED')) as overdue
      from visible v
      join public.tasks t on t.tenant_id = ? and t.project_id = v.id
     where v.status = 'ACTIVE'
    """
        .formatted(readable);
  }

  /** The plan catalog ({@code ENT-01}) has two rows: measured, not bounded. */
  @Test
  void thePlanCatalogIsReadByCode() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "select code, active_project_limit, requires_payment from public.plans where code = ?",
            "FREE");

    assertThat(plan.returned()).isEqualTo(1);
  }

  /**
   * The idempotency lookup ({@code ORG-02}) as the role that executes it inside the security
   * definer function: one row of a thousand, through the unique key.
   */
  @Test
  void theIdempotencyLookupExaminesOneRecord() throws SQLException {
    String key;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select idempotency_key from public.provisioning_requests where identity_id = ?")) {
      statement.setObject(1, ownerOfLarge);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        key = row.getString(1);
      }
    }

    Plan plan =
        asLookupRole(
            "select r.payload_hash, r.organization_id from public.provisioning_requests r"
                + " where r.identity_id = ? and r.operation = 'organization.create'"
                + " and r.idempotency_key = ?",
            ownerOfLarge,
            key);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("provisioning_requests")).isEqualTo(1);
  }

  /**
   * A page of invitations ({@code ACC-03}), newest first, examines only that page of its
   * organization, on the first page and after a cursor: the statements are the repository's own.
   */
  @Test
  void aPageOfInvitationsExaminesOnlyThatPageOfItsOrganization() throws SQLException {
    String firstPage =
        "select tenant_id, id, email, role, status, invited_by, created_at, expires_at"
            + " from public.invitations where tenant_id = ?"
            + " order by created_at desc, id desc limit 51";
    String nextPage =
        "select tenant_id, id, email, role, status, invited_by, created_at, expires_at"
            + " from public.invitations where tenant_id = ? and (created_at, id) < (?, ?)"
            + " order by created_at desc, id desc limit 51";

    Plan ofLarge = asRuntime(large, firstPage, large);
    Plan ofSmall = asRuntime(small, firstPage, small);
    Plan afterCursor =
        asRuntime(
            large,
            nextPage,
            large,
            OffsetDateTime.parse("2026-01-02T00:00:00Z"),
            UUID.fromString("ffffffff-ffff-4fff-bfff-ffffffffffff"));

    assertThat(ofLarge.returned()).isEqualTo(51);
    assertThat(ofLarge.examined("invitations")).isLessThanOrEqualTo(51);
    assertThat(ofSmall.returned()).isEqualTo(2);
    assertThat(ofSmall.examined("invitations")).isEqualTo(2);
    assertThat(afterCursor.returned()).isEqualTo(51);
    assertThat(afterCursor.examined("invitations")).isLessThanOrEqualTo(51);
  }

  /**
   * Freeing an address whose pending invitation expired ({@code ACC-03}) examines at most that one
   * row, through the one-pending-per-address index, whatever the size of the organization.
   */
  @Test
  void freeingAnExpiredAddressExaminesOneInvitation() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "update public.invitations set status = 'EXPIRED' where tenant_id = ? and email = ?"
                + " and status = 'PENDING' and expires_at <= ?",
            large,
            "p1500-1@example.com",
            OffsetDateTime.parse("2027-01-01T00:00:00Z"));

    assertThat(plan.examined("invitations")).isLessThanOrEqualTo(1);
  }

  /**
   * What a purchase looks for before and after it inserts ({@code PAY-02}): the payment of a key
   * and the open payment of the organization, each one row through its own unique index, however
   * many payments the organization has had.
   */
  @Test
  void thePaymentOfAKeyAndTheOpenPaymentAreOneRowEach() throws SQLException {
    Plan ofKey =
        asRuntime(
            large,
            "select id, status, payload_hash from public.payments"
                + " where tenant_id = ? and idempotency_key = ?",
            large,
            "plan-runtime-payment-250");
    Plan open =
        asRuntime(
            large,
            "select id, status, version from public.payments where tenant_id = ?"
                + " and status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')",
            large);

    assertThat(ofKey.returned()).isEqualTo(1);
    assertThat(ofKey.examined("payments")).isEqualTo(1);
    assertThat(open.returned()).isEqualTo(1);
    assertThat(open.examined("payments")).isEqualTo(1);
  }

  /**
   * The payment history ({@code PAY-10}): the first page and one in the middle read, in the order
   * of the index, the rows that they show and the one that says whether there is another page,
   * however many payments the organization has had.
   */
  @Test
  void aPageOfThePaymentHistoryReadsOnlyThatPage() throws SQLException {
    String history =
        "select id, plan_code, method, status, amount_cents, currency, period_days, expires_at,"
            + " confirmed_at, created_at from public.payments where tenant_id = ?%s"
            + " order by created_at desc, id desc limit 51";
    Plan first = asRuntime(large, history.formatted(""), large);
    Plan middle =
        asRuntime(
            large,
            history.formatted(" and (created_at, id) < (?, ?)"),
            large,
            OffsetDateTime.parse("2026-01-01T04:10:00Z"),
            UUID.fromString("00000000-0000-4000-8000-000000000000"));

    for (Plan page : List.of(first, middle)) {
      assertThat(page.returned()).isEqualTo(51);
      assertThat(page.examined("payments")).isEqualTo(51);
    }
  }

  /**
   * What happened to the money of a page ({@code PAY-10}): with a divergence, its treatment and a
   * refund in every payment of every organization, which no platform will see, only the rows of the
   * payments of the page are read.
   */
  @Test
  void whatHappenedToTheMoneyOfAPageReadsOnlyThatPage() throws SQLException {
    String everyPaymentDiverged =
        """
        insert into public.payment_divergences (tenant_id, id, payment_id, provider_reference,
                                                amount_cents, currency, reason)
          select tenant_id, gen_random_uuid(), id, 'PLAN-1', 4990, 'BRL', 'LATE_PAYMENT'
            from public.payments where idempotency_key like 'plan-runtime-payment-%';
        insert into public.platform_operators (id, handle, db_login)
          values (gen_random_uuid(), 'plan-operator', 'plan_operator');
        insert into public.payment_treatments (tenant_id, id, payment_id, kind, divergence_id,
                                               outcome, operator_id, reference, treated_at)
          select d.tenant_id, gen_random_uuid(), d.payment_id, k.kind,
                 case when k.kind = 'DIVERGENCE' then d.id end,
                 case when k.kind = 'DIVERGENCE' then 'MONEY_RETURNED' end,
                 (select id from public.platform_operators where handle = 'plan-operator'),
                 'PLAN-TEST-1', now()
            from public.payment_divergences d,
                 (values ('DIVERGENCE'), ('REFUND'), ('NOT_CHARGED')) k (kind)
           where d.provider_reference = 'PLAN-1';
        analyze public.payment_divergences, public.payment_treatments
        """;
    List<Object> page = new ArrayList<>(List.of(large));
    page.addAll(paymentsOfLarge(51));
    String inPage = " in (" + String.join(", ", Collections.nCopies(51, "?")) + ")";

    Plan divergences =
        asRuntimeAfter(
            everyPaymentDiverged,
            large,
            "select d.payment_id, d.reason, d.amount_cents, d.currency, d.detected_at, t.outcome,"
                + " t.treated_at from public.payment_divergences d"
                + " left join public.payment_treatments t"
                + " on t.tenant_id = d.tenant_id and t.divergence_id = d.id"
                + " where d.tenant_id = ? and d.payment_id"
                + inPage
                + " order by d.detected_at, d.id",
            page.toArray());
    Plan reversals =
        asRuntimeAfter(
            everyPaymentDiverged,
            large,
            "select payment_id, kind, treated_at from public.payment_treatments"
                + " where tenant_id = ? and payment_id"
                + inPage
                + " and kind in ('REFUND', 'CHARGEBACK') order by treated_at, kind",
            page.toArray());

    assertThat(divergences.returned()).isEqualTo(51);
    assertThat(divergences.examined("payment_divergences")).isEqualTo(51);
    assertThat(divergences.examined("payment_treatments")).isEqualTo(51);
    assertThat(reversals.returned()).isEqualTo(51);
    assertThat(reversals.examined("payment_treatments")).isEqualTo(51);
  }

  /** Changing a payment ({@code PAY-02}) examines its own row only; rolled back afterwards. */
  @Test
  void changingAPaymentExaminesItsOwnRow() throws SQLException {
    UUID payment = openPaymentOfLarge();

    Plan plan =
        asRuntime(
            large,
            "update public.payments set status = 'CANCELED', pix_code = null"
                + " where tenant_id = ? and id = ? and version = 0 returning version",
            large,
            payment);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("payments")).isEqualTo(1);
  }

  /**
   * What the reconciliation asks every ten seconds ({@code PAY-06}), of all the organizations at
   * once: only the checks it will return are read, in the order of the index, among many more that
   * are due and all the ones that are not.
   */
  @Test
  void findingThePaymentsToAskAboutReadsOnlyTheOnesReturned() throws SQLException {
    Plan plan =
        asLookupRoleAfter(
            "update public.payment_checks c set next_check_at = case"
                + " when p.status = 'PROCESSING' then now() - interval '1 minute' end"
                + " from public.payments p"
                + " where (p.tenant_id, p.id) = (c.tenant_id, c.payment_id)",
            "select c.tenant_id, c.payment_id from public.payment_checks c"
                + " where c.next_check_at <= statement_timestamp()"
                + " order by c.next_check_at limit least(?, 100)",
            20);

    assertThat(plan.returned()).isEqualTo(20);
    assertThat(plan.examined("payment_checks")).isEqualTo(20);
  }

  /**
   * How many payments have no outcome for too long ({@code PAY-06}): the ones that are still open
   * are read, at most one for each organization, however many payments were ever made.
   */
  @Test
  void countingTheOverduePaymentsReadsOnlyTheOpenOnes() throws SQLException {
    long open;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row =
            statement.executeQuery(
                "select count(*) from public.payments"
                    + " where status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')")) {
      row.next();
      open = row.getLong(1);
    }

    Plan plan =
        asLookupRole(
            "select count(*) from public.payments p"
                + " where p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')"
                + " and coalesce(p.expires_at, p.created_at)"
                + " < statement_timestamp() - interval '15 minutes'");

    assertThat(plan.examined("payments")).isEqualTo(open);
  }

  /**
   * What the record of the plans that ended asks every minute ({@code PAY-06}), of all the
   * organizations at once: only the periods it answers with are read, in the order of the index.
   * The FREE baselines, the periods that still run and the history are not in the way.
   */
  @Test
  void findingThePlansThatEndedReadsOnlyTheOnesReturned() throws SQLException {
    Plan plan =
        asLookupRoleAfter(
            """
            insert into public.subscriptions (tenant_id, id, plan_code)
              select id, gen_random_uuid(), 'FREE' from public.tenants
               where slug like 'plan-runtime-%';
            insert into public.subscriptions
                (tenant_id, id, plan_code, payment_id, starts_at, ends_at, expiration_recorded_at)
              select tenant_id, gen_random_uuid(), 'PRO', id, created_at,
                     case when status = 'PROCESSING' and id::text < '8' then now() + interval '9 days'
                          else created_at + interval '30 days' end,
                     case when status = 'DECLINED' then created_at + interval '31 days' end
                from public.payments where idempotency_key like 'plan-runtime-payment-%';
            analyze public.subscriptions
            """,
            "select s.tenant_id from public.subscriptions s"
                + " where s.status = 'ACTIVE' and s.expiration_recorded_at is null"
                + " and s.ends_at <= statement_timestamp()"
                + " order by s.ends_at limit least(?, 100)",
            100);

    assertThat(plan.returned()).isEqualTo(100);
    assertThat(plan.examined("subscriptions")).isEqualTo(100);
  }

  /**
   * What each notification of the provider asks ({@code PAY-05}), by the charge and by our own
   * identifier: one payment is read, among the payments of all the organizations. The provider
   * decides how often this happens; whoever cannot prove to be it does not get here.
   *
   * <p>What the bound does not see: without an index that begins with the identifier, PostgreSQL
   * walks the whole primary key and still reports one row. That index is proven by what else it
   * does, which is to refuse the same identifier twice ({@code
   * PaymentNotificationIntegrationTest}).
   */
  @Test
  void findingThePaymentOfANotificationExaminesOneRow() throws SQLException {
    UUID payment = openPaymentOfLarge();

    Plan byCharge =
        asLookupRole(
            "select p.tenant_id, p.id from public.payments p"
                + " where p.provider = ? and p.provider_reference = ?",
            "SIMULATED",
            "plan-runtime-charge-1-1");
    Plan byIdentifier =
        asLookupRole(
            "select p.tenant_id, p.id from public.payments p where p.id = ? and p.provider = ?",
            payment,
            "SIMULATED");

    for (Plan plan : List.of(byCharge, byIdentifier)) {
      assertThat(plan.returned()).isEqualTo(1);
      assertThat(plan.examined("payments")).isEqualTo(1);
    }
  }

  /** Taking the check of a payment ({@code PAY-06}) examines its own row only. */
  @Test
  void takingTheCheckOfAPaymentExaminesItsOwnRow() throws SQLException {
    UUID payment = openPaymentOfLarge();

    Plan plan =
        asRuntime(
            large,
            "select payment_id from public.payment_checks where tenant_id = ? and payment_id = ?"
                + " for update skip locked",
            large,
            payment);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("payment_checks")).isEqualTo(1);
  }

  /**
   * The acceptance lookup ({@code ACC-04}) finds one invitation by the SHA-256 of its token through
   * the unique index, as the role that runs the function's body, among all the invitations of all
   * organizations.
   */
  @Test
  void theAcceptanceLookupExaminesOneInvitation() throws SQLException {
    byte[] hash;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select token_hash from public.invitations where tenant_id = ? limit 1")) {
      statement.setObject(1, large);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        hash = row.getBytes(1);
      }
    }

    Plan plan =
        asLookupRole(
            "select i.tenant_id, i.id from public.invitations i where i.token_hash = ?", hash);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("invitations")).isEqualTo(1);
  }

  /** The last {@code count} payments of the large organization, as its history shows them. */
  private static List<UUID> paymentsOfLarge(int count) throws SQLException {
    return PaymentFixture.texts(
            "select id from public.payments where tenant_id = ?"
                + " order by created_at desc, id desc limit ?",
            large,
            count)
        .stream()
        .map(UUID::fromString)
        .toList();
  }

  /** The only payment of the large organization that has no outcome. */
  private static UUID openPaymentOfLarge() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select id from public.payments where tenant_id = ? and status = 'PROCESSING'")) {
      statement.setObject(1, large);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getObject(1, UUID.class);
      }
    }
  }

  /**
   * {@code EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)} as the runtime role, in a transaction bound to
   * {@code organization} and rolled back: the update measured above changes nothing.
   */
  private static Plan asRuntime(UUID organization, String sql, Object... parameters)
      throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    try (Connection runtime =
        DriverManager.getConnection(
            database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword())) {
      runtime.setAutoCommit(false);
      try (PreparedStatement bind =
          runtime.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
        bind.setString(1, organization.toString());
        bind.executeQuery().close();
      }
      Plan plan = explain(runtime, sql, parameters);
      runtime.rollback();
      return plan;
    }
  }

  /** The same, over data that only this transaction sees: no other test finds it changed. */
  private static Plan asRuntimeAfter(
      String preparation, UUID organization, String sql, Object... parameters) throws SQLException {
    return asRoleAfter(
        preparation + ";\nselect set_config('app.tenant_id', '%s', true)".formatted(organization),
        PostgresTestDatabase.RUNTIME_ROLE,
        sql,
        parameters);
  }

  /** As the lookup role, which executes the body of the security definer functions. */
  private static Plan asLookupRole(String sql, Object... parameters) throws SQLException {
    return asLookupRoleAfter("select 1", sql, parameters);
  }

  /** The same, over data that only this transaction sees. */
  private static Plan asLookupRoleAfter(String preparation, String sql, Object... parameters)
      throws SQLException {
    return asRoleAfter(preparation, PostgresTestDatabase.LOOKUP_ROLE, sql, parameters);
  }

  private static Plan asRoleAfter(
      String preparation, String asRole, String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      superuser.setAutoCommit(false);
      try (Statement role = superuser.createStatement()) {
        role.execute(preparation);
        role.execute("set local role " + asRole);
      }
      Plan plan = explain(superuser, sql, parameters);
      superuser.rollback();
      return plan;
    }
  }

  private static Plan explain(Connection connection, String sql, Object... parameters)
      throws SQLException {
    try (PreparedStatement explain =
        connection.prepareStatement("explain (analyze, buffers, format json) " + sql)) {
      for (int index = 0; index < parameters.length; index++) {
        explain.setObject(index + 1, parameters[index]);
      }
      try (ResultSet row = explain.executeQuery()) {
        row.next();
        JsonNode root = JSON.readTree(row.getString(1)).get(0);
        LOGGER.info("Plan of [{}]:\n{}", sql, root.toPrettyString());
        return new Plan(root.get("Plan"));
      }
    }
  }

  private static String serverVersion() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row = statement.executeQuery("select version()")) {
      row.next();
      return row.getString(1);
    }
  }

  /** An executed plan, read from PostgreSQL's JSON output. */
  private record Plan(JsonNode top) {

    /** Rows produced by the top node, once per loop. */
    long returned() {
      return top.get("Actual Rows").asLong() * top.get("Actual Loops").asLong();
    }

    /**
     * Rows a scan of {@code table} looked at: produced plus removed by a filter or an index
     * recheck, over all loops, summed over every scan of that table in the plan.
     */
    long examined(String table) {
      return examined(top, table);
    }

    private static long examined(JsonNode node, String table) {
      long total = 0;
      // Only scan nodes look at rows; a ModifyTable node names the table too but only writes.
      if (node.path("Node Type").asString("").endsWith("Scan")
          && node.has("Relation Name")
          && table.equals(node.get("Relation Name").asString())) {
        long perLoop =
            node.get("Actual Rows").asLong()
                + node.path("Rows Removed by Filter").asLong(0)
                + node.path("Rows Removed by Index Recheck").asLong(0);
        total += perLoop * node.get("Actual Loops").asLong();
      }
      for (JsonNode child : node.path("Plans")) {
        total += examined(child, table);
      }
      return total;
    }
  }
}
