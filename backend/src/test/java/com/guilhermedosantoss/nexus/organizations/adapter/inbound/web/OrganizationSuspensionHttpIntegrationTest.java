package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.OperatorRunbook;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.ServicePrincipalLinkRunbook;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a suspension does to the people and integrations of an organization ({@code ORG-04}, {@code
 * GOV-21}), over real HTTP, with the suspension and reactivation made by the operator runbook
 * against PostgreSQL.
 *
 * <p>Organization A on FREE: an OWNER, a MEMBER, a former member whose membership was revoked, one
 * project with one task, a pending invitation and a linked integration client. Organization B,
 * active, belongs to someone else. Every session is opened before the suspension.
 */
@IntegrationTest
class OrganizationSuspensionHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final OperatorRunbook RUNBOOK =
      new OperatorRunbook("docs/operations/runbooks/organization-suspension.md");

  private final int port;
  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantId a;
  private TenantId b;
  private BrowserSession owner;
  private BrowserSession member;
  private BrowserSession former;
  private BrowserSession ownerOfB;
  private IdentityId memberId;
  private ProjectId project;
  private UUID task;
  private String invitationToken;
  private String inviteeEmail;
  private String subject;
  private UUID operator;

  OrganizationSuspensionHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.http = new HttpProbe(port);
  }

  @BeforeEach
  void anActiveOrganizationWithPeopleWorkAndAnIntegration() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Suspensa HTTP");
    b = quota.organizationOnFree("Ativa HTTP");
    owner = signIn("owner@example.com");
    member = signIn("member@example.com");
    former = signIn("former@example.com");
    ownerOfB = signIn("owner-b@example.com");
    IdentityId ownerId = identity(owner);
    memberId = identity(member);
    scenario.grant(a, ownerId, MembershipRole.OWNER);
    scenario.grant(a, memberId, MembershipRole.MEMBER);
    scenario.grant(a, identity(former), MembershipRole.MEMBER);
    TenantAccessScenario.revoke(a, identity(former));
    scenario.grant(b, identity(ownerOfB), MembershipRole.OWNER);

    project = ProjectFixture.counted(a, ownerId, "Site");
    ProjectFixture.assign(a, project, memberId);
    task = UUID.randomUUID();
    superuser(
        "insert into public.tasks (tenant_id, id, project_id, title, assignee_identity_id,"
            + " created_by) values (?, ?, ?, 'Revisar', ?, ?)",
        a.value(),
        task,
        project.value(),
        memberId.value(),
        ownerId.value());

    inviteeEmail = "convidada-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    invitationToken = invite(inviteeEmail);

    subject = "service-account-" + UUID.randomUUID();
    ServicePrincipalLinkRunbook.run(
        "link",
        Map.of("tenant_id", a.value(), "issuer", TestIdentityProvider.ISSUER, "subject", subject));

    String row =
        RUNBOOK
            .query(
                "register-operator",
                Map.of("handle", "op-" + UUID.randomUUID().toString().substring(0, 8)))
            .getFirst();
    operator = UUID.fromString(row.substring(0, row.indexOf(' ')));
  }

  /**
   * Every business operation of open sessions and of the integration is refused, the organization
   * stays listed as SUSPENDED, nothing is written, and B is unaffected.
   */
  @Test
  void aSuspensionRefusesEveryBusinessOperationOfOpenSessionsAndIntegrations() throws SQLException {
    suspend();
    // Taken after the suspension, which writes its own audit event: what follows must write
    // nothing.
    Map<String, Long> before = footprint(a);

    HttpResponse<String> listed = owner.get(OrganizationAPI.PATH);
    assertThat(listed.statusCode()).isEqualTo(200);
    assertThat(listed.body()).contains(a.toString()).contains("\"status\":\"SUSPENDED\"");

    String org = OrganizationAPI.PATH + "/" + a;
    String projects = org + "/projects";
    String projectPath = projects + "/" + project;
    String tasks = projectPath + "/tasks";
    List<HttpResponse<String>> refused = new ArrayList<>();
    refused.add(owner.get(org));
    refused.add(owner.get(projects));
    refused.add(owner.get(org + "/usage"));
    refused.add(owner.get(org + "/audit"));
    refused.add(owner.get(org + "/members"));
    refused.add(member.get(tasks + "/" + task));
    refused.add(write(owner, "PATCH", org, "{\"name\":\"Novo nome\"}", "\"0\""));
    refused.add(write(owner, "POST", projects, "{\"name\":\"Novo\"}", null));
    refused.add(write(owner, "PATCH", projectPath, "{\"name\":\"Outro\"}", "\"0\""));
    refused.add(write(owner, "DELETE", projectPath, null, "\"0\""));
    refused.add(write(owner, "POST", tasks, "{\"title\":\"Nova\"}", null));
    refused.add(
        write(member, "PATCH", tasks + "/" + task, "{\"status\":\"IN_PROGRESS\"}", "\"0\""));
    refused.add(write(owner, "PATCH", org + "/members/" + memberId, "{\"role\":\"VIEWER\"}", null));
    refused.add(write(owner, "DELETE", org + "/members/" + memberId, null, null));
    refused.add(
        write(
            owner,
            "POST",
            org + "/invitations",
            "{\"email\":\"x@example.com\",\"role\":\"MEMBER\"}",
            null));
    refused.add(
        http.getWithBearerToken(
            "/api/v1/organizations/" + a + "/projects",
            identityProvider.tokenForServicePrincipal(subject, "projects:read", Map.of())));
    for (HttpResponse<String> response : refused) {
      assertProblem(response, 403, "tenant.suspended");
    }

    assertThat(footprint(a)).as("nothing written during the suspension").isEqualTo(before);
    assertThat(ownerOfB.get(OrganizationAPI.PATH + "/" + b).statusCode()).isEqualTo(200);
    assertThat(
            write(
                    ownerOfB,
                    "POST",
                    OrganizationAPI.PATH + "/" + b + "/projects",
                    "{\"name\":\"De B\"}",
                    null)
                .statusCode())
        .isEqualTo(201);
  }

  /** An invitation cannot be accepted while suspended, and still can after the reactivation. */
  @Test
  void anInvitationWaitsForTheReactivation() throws SQLException {
    BrowserSession invitee = signIn(inviteeEmail);
    suspend();

    assertProblem(accept(invitee), 403, "tenant.suspended");
    assertThat(count("select count(*) from public.memberships where tenant_id = ?", a.value()))
        .isEqualTo(3);

    reactivate();
    HttpResponse<String> accepted = accept(invitee);
    assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
  }

  /**
   * The reactivation gives back exactly the access each person had: the same sessions work again,
   * the former member stays out, roles are unchanged, the integration reads again.
   */
  @Test
  void theReactivationRestoresTheSameAccessAndNothingMore() throws SQLException {
    suspend();
    reactivate();

    assertThat(owner.get(OrganizationAPI.PATH + "/" + a).statusCode()).isEqualTo(200);
    assertThat(
            member
                .get(OrganizationAPI.PATH + "/" + a + "/projects/" + project + "/tasks")
                .statusCode())
        .isEqualTo(200);
    assertProblem(former.get(OrganizationAPI.PATH + "/" + a), 404, "tenant.not_found");
    assertProblem(
        write(
            member, "POST", OrganizationAPI.PATH + "/" + a + "/projects", "{\"name\":\"X\"}", null),
        403,
        "authorization.permission_denied");
    assertThat(
            http.getWithBearerToken(
                    "/api/v1/organizations/" + a + "/projects",
                    identityProvider.tokenForServicePrincipal(subject, "projects:read", Map.of()))
                .statusCode())
        .isEqualTo(200);

    // The owner reads both changes in the trail, done by the platform's operator team: the kind
    // is said, and the operator's own identifier and name are not shown.
    JsonNode items =
        JSON.readTree(
                owner
                    .get(OrganizationAPI.PATH + "/" + a + "/audit?resourceType=organization")
                    .body())
            .get("items");
    List<String> lifecycle = new ArrayList<>();
    for (JsonNode item : items) {
      if (Set.of("organization.suspended", "organization.reactivated")
          .contains(item.get("action").asString())) {
        JsonNode actor = item.get("actor");
        lifecycle.add(
            item.get("action").asString()
                + " "
                + actor.get("kind").asString()
                + " "
                + actor.get("identityId").isNull()
                + " "
                + actor.get("currentDisplayName").isNull());
      }
    }
    assertThat(lifecycle)
        .containsExactly(
            "organization.reactivated PLATFORM_OPERATOR true true",
            "organization.suspended PLATFORM_OPERATOR true true");
  }

  /**
   * The PRO period runs by the calendar during the suspension: the suspension does not touch the
   * subscription, and an organization whose PRO ended while suspended comes back on FREE.
   */
  @Test
  void aProPeriodEndedDuringTheSuspensionComesBackOnFree() throws SQLException {
    Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(1, ChronoUnit.DAYS), now.plus(30, ChronoUnit.DAYS));
    assertThat(owner.get(OrganizationAPI.PATH + "/" + a + "/usage").body())
        .contains("\"plan\":\"PRO\"");
    String subscriptionsBefore = subscriptions(a);

    suspend();
    assertThat(subscriptions(a))
        .as("the suspension does not touch the subscription")
        .isEqualTo(subscriptionsBefore);
    // The calendar passes while the organization is suspended: the PRO period ends.
    superuser(
        "update public.subscriptions set ends_at = ? where tenant_id = ? and plan_code = 'PRO'",
        Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
        a.value());
    reactivate();

    assertThat(owner.get(OrganizationAPI.PATH + "/" + a + "/usage").body())
        .contains("\"plan\":\"FREE\"");
  }

  /**
   * Project creations racing a suspension: each answer is a creation, the quota limit or the
   * suspension; the counter always equals the active projects; every request sent after the
   * suspension committed is refused.
   */
  @Test
  void creationsRacingASuspensionLeaveTheQuotaConsistent() throws Exception {
    String projects = OrganizationAPI.PATH + "/" + a + "/projects";
    // One immutable copy of the owner's cookies and CSRF token for every racing request: the
    // browser helper's cookie store is not meant for concurrent use.
    owner.get(BrowserSession.SESSION_PATH);
    String csrf = owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    Map<String, String> headers =
        Map.of(
            "Cookie",
            "NEXUS_SESSION="
                + owner.cookie("NEXUS_SESSION").orElseThrow()
                + "; "
                + BrowserSession.CSRF_COOKIE
                + "="
                + csrf,
            BrowserSession.CSRF_HEADER,
            csrf,
            "Content-Type",
            "application/json");
    ExecutorService pool = Executors.newFixedThreadPool(9);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<Integer>> creations = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        int index = i;
        creations.add(
            pool.submit(() -> {
              start.await();
              return http.exchange(
                      "POST", projects, headers, "{\"name\":\"Corrida " + index + "\"}")
                  .statusCode();
            }));
      }
      Future<?> suspension =
          pool.submit(() -> {
            start.await();
            suspend();
            return null;
          });
      start.countDown();
      suspension.get(30, TimeUnit.SECONDS);
      Set<Integer> answers = new HashSet<>();
      for (Future<Integer> creation : creations) {
        answers.add(creation.get(30, TimeUnit.SECONDS));
      }
      assertThat(answers).isSubsetOf(201, 403, 409);
    } finally {
      pool.shutdownNow();
    }

    assertProblem(
        write(owner, "POST", projects, "{\"name\":\"Depois\"}", null), 403, "tenant.suspended");
    assertThat(count("select active_projects from public.usage where tenant_id = ?", a.value()))
        .isEqualTo(
            count(
                "select count(*) from public.projects where tenant_id = ? and status = 'ACTIVE'",
                a.value()));
  }

  // ------------------------------------------------------------------------------ helpers

  private void suspend() throws SQLException {
    RUNBOOK.query("suspend", operation("TERMS_VIOLATION"));
  }

  private void reactivate() throws SQLException {
    RUNBOOK.query("reactivate", operation("ISSUE_RESOLVED"));
  }

  private Map<String, Object> operation(String reason) {
    return Map.of(
        "operator_id",
        operator,
        "tenant_id",
        a.value(),
        "reason",
        reason,
        "reference",
        "OPS-HTTP-0001");
  }

  private BrowserSession signIn(String email) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(
            browser
                .signInWithEmail(identityProvider, "pessoa-" + UUID.randomUUID(), email, true)
                .statusCode())
        .isEqualTo(302);
    return browser;
  }

  private static IdentityId identity(BrowserSession browser) {
    return new IdentityId(
        UUID.fromString(
            JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                .get("identityId")
                .asString()));
  }

  private String invite(String email) {
    HttpResponse<String> created =
        write(
            owner,
            "POST",
            InvitationAPI.INVITATIONS_PATH.replace("{tenantId}", a.toString()),
            "{\"email\":\"" + email + "\",\"role\":\"MEMBER\"}",
            null);
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return JSON.readTree(created.body()).get("token").asString();
  }

  private HttpResponse<String> accept(BrowserSession invitee) {
    return write(
        invitee,
        "POST",
        InvitationAPI.ACCEPT_PATH,
        "{\"token\":\"" + invitationToken + "\"}",
        null);
  }

  // A change with the session's CSRF token, an optional JSON body and an optional If-Match.
  private static HttpResponse<String> write(
      BrowserSession browser, String method, String path, String body, String ifMatch) {
    if (browser.cookie(BrowserSession.CSRF_COOKIE).isEmpty()) {
      browser.get(BrowserSession.SESSION_PATH);
    }
    String csrf = browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    Map<String, String> headers = new HashMap<>();
    headers.put(BrowserSession.CSRF_HEADER, csrf);
    if (ifMatch != null) {
      headers.put("If-Match", ifMatch);
    }
    return browser.send(method, path, headers, body);
  }

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.uri() + " " + response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.uri() + " " + response.body()).isEqualTo(code);
  }

  private static String subscriptions(TenantId tenant) throws SQLException {
    StringBuilder rows = new StringBuilder();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            admin.prepareStatement(
                "select s::text from public.subscriptions s where tenant_id = ? order by id")) {
      statement.setObject(1, tenant.value());
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          rows.append(row.getString(1)).append('\n');
        }
      }
    }
    return rows.toString();
  }

  // One fixed statement over every table the suspension must leave untouched: row count and a
  // checksum of the content per table, the organization bound once per table as a parameter.
  private static final String FOOTPRINT =
      "select 'memberships', count(*), coalesce(sum(hashtext(t::text)), 0) from public.memberships t where t.tenant_id = ?"
          + " union all select 'invitations', count(*), coalesce(sum(hashtext(t::text)), 0) from public.invitations t where t.tenant_id = ?"
          + " union all select 'projects', count(*), coalesce(sum(hashtext(t::text)), 0) from public.projects t where t.tenant_id = ?"
          + " union all select 'project_members', count(*), coalesce(sum(hashtext(t::text)), 0) from public.project_members t where t.tenant_id = ?"
          + " union all select 'tasks', count(*), coalesce(sum(hashtext(t::text)), 0) from public.tasks t where t.tenant_id = ?"
          + " union all select 'usage', count(*), coalesce(sum(hashtext(t::text)), 0) from public.usage t where t.tenant_id = ?"
          + " union all select 'audit_events', count(*), coalesce(sum(hashtext(t::text)), 0) from public.audit_events t where t.tenant_id = ?";

  private static Map<String, Long> footprint(TenantId tenant) throws SQLException {
    Map<String, Long> counts = new TreeMap<>();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(FOOTPRINT)) {
      for (int index = 1; index <= 7; index++) {
        statement.setObject(index, tenant.value());
      }
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          counts.put(row.getString(1), row.getLong(2) + row.getLong(3));
        }
      }
    }
    return counts;
  }

  private static long count(String sql, Object parameter) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(sql)) {
      statement.setObject(1, parameter);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getLong(1);
      }
    }
  }

  private static void superuser(String sql, Object... parameters) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }
}
