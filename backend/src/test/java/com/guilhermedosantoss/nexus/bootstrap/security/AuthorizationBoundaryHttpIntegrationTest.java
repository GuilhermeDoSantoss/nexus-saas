package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.adapter.inbound.web.AuditAPI;
import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Action;
import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Caller;
import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Outcome;
import com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web.EntitlementAPI;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.InvitationAPI;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.MemberAPI;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.OrganizationAPI;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.inbound.web.PaymentAPI;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.OrganizationSummaryAPI;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.ProjectAPI;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.TaskAPI;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ServicePrincipalLinkRunbook;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.json.JsonMapper;

/**
 * The authorization boundary of the whole browser API, over HTTP, against the real application,
 * PostgreSQL and the test identity provider ({@code ACC-05}: privilege escalation, IDOR/BOLA,
 * horizontal and vertical access).
 *
 * <p><b>The matrix.</b> Every route of the product is called by every kind of caller: the five
 * roles of organization A; a member of B only; a revoked ADMIN of A; the OWNER of a suspended
 * organization; nobody; and three service principals (linked to A, unlinked, linked without the
 * scope). Each of the 372 cells is a test of its own, named after the expected answer, which comes
 * from {@link AuthorizationBoundaryExpectations}, written by hand from the approved decisions.
 * Every write acts on a fresh target, so a cell never depends on another; every refused cell reads
 * the target's persisted state before and after and requires it unchanged.
 *
 * <p><b>The scenarios.</b> The escalation and object-level attempts the matrix cannot express: an
 * ADMIN raising anyone to OWNER or acting on an OWNER, a role raising itself, the last OWNER
 * leaving, and identifiers of organization B used through organization A's routes.
 *
 * <p>Fixtures exist only here: organizations, memberships and links are created through the
 * repositories and the operator runbook, as earlier suites do; no production code knows about them.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthorizationBoundaryHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final List<Caller> ROLES_OF_A =
      List.of(Caller.OWNER, Caller.ADMIN, Caller.MANAGER, Caller.MEMBER, Caller.VIEWER);

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private CreateInvitationUseCase createInvitation;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private TenantId suspended;

  private IdentityId memberOfSuspended;
  private UUID invitationOfSuspended;
  private UUID invitationOfB;
  private final Map<Caller, BrowserSession> browsers = new EnumMap<>(Caller.class);
  private final Map<Caller, AuthenticatedIdentity> people = new EnumMap<>(Caller.class);
  private final Map<Caller, String> tokens = new EnumMap<>(Caller.class);
  private final Map<TenantId, AuthenticatedIdentity> owners = new HashMap<>();

  AuthorizationBoundaryHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /**
   * Organization A with one signed-in member of each role, organization B with one member, a
   * revoked ADMIN of A, a suspended organization whose OWNER is signed in (with a member and a
   * pending invitation created before the suspension), and three service principal tokens.
   */
  @BeforeAll
  void everyKindOfCaller() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Limites A");
    // A creates projects (PRJ-01), so it needs what provisioning gives every organization: the
    // FREE baseline and its usage counter. Three roles create one project each: well within 5.
    startFreePlan.execute(new TenantContext(a, new IdentityId(UUID.randomUUID())));
    b = scenario.organization("Limites B");
    suspended = scenario.organization("Limites S");
    for (Caller role : ROLES_OF_A) {
      join(a, role, MembershipRole.valueOf(role.name()));
    }
    owners.put(a, people.get(Caller.OWNER));
    join(b, Caller.OUTSIDER, MembershipRole.OWNER);
    owners.put(b, people.get(Caller.OUTSIDER));
    invitationOfB = invite(b, MembershipRole.MEMBER);
    join(a, Caller.REVOKED, MembershipRole.ADMIN);
    TenantAccessScenario.revoke(a, people.get(Caller.REVOKED).identityId());
    join(suspended, Caller.SUSPENDED, MembershipRole.OWNER);
    owners.put(suspended, people.get(Caller.SUSPENDED));
    memberOfSuspended = viewer(suspended);
    invitationOfSuspended = invite(suspended, MembershipRole.MEMBER);
    // Suspended by the operator procedure itself (ORG-04, GOV-35), as in production: a registered
    // operator with their own login; state, history and audit in one transaction. The suite then
    // proves every route refuses the organization.
    PlatformOperators.register().suspend(suspended.value(), "TERMS_VIOLATION", "OPS-ACC05-0001");
    browsers.put(Caller.ANONYMOUS, new BrowserSession(port));

    String linked = "acc05-linked-" + UUID.randomUUID();
    ServicePrincipalLinkRunbook.run(
        "link",
        Map.of("tenant_id", a.value(), "issuer", TestIdentityProvider.ISSUER, "subject", linked));
    tokens.put(
        Caller.SERVICE_PRINCIPAL_LINKED,
        identityProvider.tokenForServicePrincipal(linked, "projects:read", Map.of()));
    tokens.put(
        Caller.SERVICE_PRINCIPAL_UNLINKED,
        identityProvider.tokenForServicePrincipal(
            "acc05-unlinked-" + UUID.randomUUID(), "projects:read", Map.of()));
    tokens.put(
        Caller.SERVICE_PRINCIPAL_WITHOUT_SCOPE,
        identityProvider.tokenForServicePrincipal(linked, "", Map.of()));
  }

  // -------------------------------------------------------------------------------- the matrix

  /** One test per route and caller: 31 routes × 12 callers. */
  @TestFactory
  Stream<DynamicTest> everyRouteAnswersEveryCallerAsTheApprovedMatrixSays() {
    return Arrays.stream(Action.values())
        .flatMap(action ->
            Arrays.stream(Caller.values())
                .map(caller -> {
                  Outcome expected = AuthorizationBoundaryExpectations.expected(action, caller);
                  return DynamicTest.dynamicTest(
                      action + " × " + caller + " → " + expected.label(),
                      () -> check(action, caller, expected));
                }));
  }

  private void check(Action action, Caller caller, Outcome expected) throws Exception {
    TenantId tenant = caller == Caller.SUSPENDED ? suspended : a;
    Request request = prepare(action, caller, tenant);
    String before = request.state().read();

    HttpResponse<String> response = send(caller, request);

    String description = action.route() + " by " + caller + ": " + response.body();
    assertThat(response.statusCode()).as(description).isEqualTo(expected.status());
    if (expected.code() != null) {
      assertThat(ProblemDocument.of(response).code()).as(description).isEqualTo(expected.code());
    }
    if (expected.succeeds()) {
      request.afterSuccess().check(caller, response.body());
    } else {
      assertThat(request.state().read()).as("nothing changed: " + description).isEqualTo(before);
    }
  }

  /**
   * The request of one cell, with a fresh target where the action writes, a reading of the target's
   * persisted state, and what a success must also show (no other organization's data).
   */
  private Request prepare(Action action, Caller caller, TenantId tenant) throws SQLException {
    return switch (action) {
      case SESSION_READ -> Request.read(BrowserSession.SESSION_PATH);
      case ORGANIZATION_LIST ->
          Request.read(OrganizationAPI.PATH)
              .whenSucceeded((who, body) ->
                  assertThat(body.contains(a.toString()))
                      .as("A is listed only for its members")
                      .isEqualTo(ROLES_OF_A.contains(who)));
      case ORGANIZATION_CREATE -> {
        String slug = "acc05-" + UUID.randomUUID().toString().substring(0, 13);
        yield new Request(
            "POST",
            OrganizationAPI.PATH,
            Map.of("Idempotency-Key", UUID.randomUUID().toString()),
            "{\"name\":\"Limites nova\",\"slug\":\"" + slug + "\"}",
            () -> text("select count(*)::text from public.tenants where slug = ?", slug),
            Request.NO_CHECK);
      }
      case ORGANIZATION_READ -> Request.read(organization(tenant));
      case ORGANIZATION_UPDATE ->
          new Request(
              "PATCH",
              organization(tenant),
              // The tag of the caller's own representation, as its GET would answer: the
              // version and its role (API-04). Callers without a role send the OWNER's tag; they
              // are refused before any precondition is evaluated.
              Map.of(
                  "If-Match",
                  "\""
                      + text(
                          "select version::text from public.tenants where id = ?", tenant.value())
                      + "."
                      + (EnumSet.of(
                                  Caller.OWNER,
                                  Caller.ADMIN,
                                  Caller.MANAGER,
                                  Caller.MEMBER,
                                  Caller.VIEWER)
                              .contains(caller)
                          ? caller.name().toLowerCase(Locale.ROOT)
                          : "owner")
                      + "\""),
              "{\"name\":\"Limites " + UUID.randomUUID().toString().substring(0, 8) + "\"}",
              () ->
                  text(
                      "select name || ' ' || version from public.tenants where id = ?",
                      tenant.value()),
              Request.NO_CHECK);
      case MEMBER_LIST ->
          Request.read(path(MemberAPI.MEMBERS_PATH, tenant)).whenSucceeded(this::nothingOfB);
      case COLLABORATOR_LIST ->
          Request.read(path(MemberAPI.COLLABORATORS_PATH, tenant)).whenSucceeded(this::nothingOfB);
      case MEMBER_CHANGE_ROLE -> {
        IdentityId target = tenant.equals(suspended) ? memberOfSuspended : viewer(tenant);
        yield new Request(
            "PATCH",
            member(tenant, target),
            Map.of(),
            "{\"role\":\"MEMBER\"}",
            () -> membershipState(tenant, target),
            Request.NO_CHECK);
      }
      case MEMBER_REMOVE -> {
        IdentityId target = tenant.equals(suspended) ? memberOfSuspended : viewer(tenant);
        yield new Request(
            "DELETE",
            member(tenant, target),
            Map.of(),
            null,
            () -> membershipState(tenant, target),
            Request.NO_CHECK);
      }
      case INVITATION_CREATE -> {
        String email = "acc05-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        yield new Request(
            "POST",
            path(InvitationAPI.INVITATIONS_PATH, tenant),
            Map.of(),
            "{\"email\":\"" + email + "\",\"role\":\"MEMBER\"}",
            () ->
                text(
                    "select count(*)::text from public.invitations where tenant_id = ? and email = ?",
                    tenant.value(),
                    email),
            Request.NO_CHECK);
      }
      case PROJECT_CREATE -> {
        String name = "ACC-05 " + UUID.randomUUID().toString().substring(0, 8);
        yield new Request(
            "POST",
            path(ProjectAPI.PROJECTS_PATH, tenant),
            Map.of(),
            "{\"name\":\"" + name + "\"}",
            () ->
                text(
                    "select count(*)::text from public.projects where tenant_id = ? and name = ?",
                    tenant.value(),
                    name),
            Request.NO_CHECK);
      }
      case PROJECT_LIST -> Request.read(path(ProjectAPI.PROJECTS_PATH, tenant));
      case PROJECT_READ ->
          Request.read(
              path(ProjectAPI.PROJECT_PATH, tenant)
                  .replace("{projectId}", unassignedProject(tenant).toString()));
      case PROJECT_UPDATE -> {
        ProjectId target = unassignedProject(tenant);
        yield new Request(
            "PATCH",
            path(ProjectAPI.PROJECT_PATH, tenant).replace("{projectId}", target.toString()),
            Map.of("If-Match", "\"0\""),
            "{\"name\":\"Limites " + UUID.randomUUID().toString().substring(0, 8) + "\"}",
            () ->
                text(
                    "select name || ' ' || version from public.projects where id = ?",
                    target.value()),
            Request.NO_CHECK);
      }
      case PROJECT_ARCHIVE -> {
        // A project that holds its slot, as a real creation leaves it, so a release has a slot to
        // return; assigned to nobody, like the other project cells. The suspended organization has
        // no counter and is refused before any statement, so its target need not hold a slot.
        ProjectId target =
            tenant.equals(suspended)
                ? unassignedProject(tenant)
                : ProjectFixture.counted(
                    tenant, owners.get(tenant).identityId(), "Limites arquivo");
        yield new Request(
            "DELETE",
            path(ProjectAPI.PROJECT_PATH, tenant).replace("{projectId}", target.toString()),
            Map.of("If-Match", "\"0\""),
            null,
            () ->
                text(
                    "select status || ' ' || version from public.projects where id = ?",
                    target.value()),
            Request.NO_CHECK);
      }
      case PROJECT_MEMBER_LIST ->
          Request.read(
              path(ProjectAPI.MEMBERS_PATH, tenant)
                  .replace("{projectId}", unassignedProject(tenant).toString()));
      case PROJECT_MEMBER_ASSIGN, PROJECT_MEMBER_UNASSIGN -> {
        // The organization's OWNER, always an active member, on a project nobody is assigned to;
        // for the removal it is assigned first, so a success really removes a row.
        ProjectId target = unassignedProject(tenant);
        IdentityId assignee = owners.get(tenant).identityId();
        boolean removal = action == Action.PROJECT_MEMBER_UNASSIGN;
        if (removal) {
          ProjectFixture.assign(tenant, target, assignee);
        }
        yield new Request(
            removal ? "DELETE" : "PUT",
            path(ProjectAPI.MEMBER_PATH, tenant)
                .replace("{projectId}", target.toString())
                .replace("{identityId}", assignee.toString()),
            Map.of(),
            null,
            () ->
                text(
                    "select count(*)::text from public.project_members where project_id = ?",
                    target.value()),
            Request.NO_CHECK);
      }
      case TASK_CREATE -> {
        ProjectId target = unassignedProject(tenant);
        yield new Request(
            "POST",
            path(TaskAPI.TASKS_PATH, tenant).replace("{projectId}", target.toString()),
            Map.of(),
            "{\"title\":\"Limites tarefa\"}",
            () ->
                text(
                    "select count(*)::text from public.tasks where project_id = ?", target.value()),
            Request.NO_CHECK);
      }
      case TASK_LIST ->
          Request.read(
              path(TaskAPI.TASKS_PATH, tenant)
                  .replace("{projectId}", unassignedProject(tenant).toString()));
      case TASK_READ -> {
        ProjectId target = unassignedProject(tenant);
        UUID task = taskOf(tenant, target);
        yield Request.read(
            path(TaskAPI.TASK_PATH, tenant)
                .replace("{projectId}", target.toString())
                .replace("{taskId}", task.toString()));
      }
      case TASK_UPDATE -> {
        ProjectId target = unassignedProject(tenant);
        UUID task = taskOf(tenant, target);
        yield new Request(
            "PATCH",
            path(TaskAPI.TASK_PATH, tenant)
                .replace("{projectId}", target.toString())
                .replace("{taskId}", task.toString()),
            Map.of("If-Match", "\"0\""),
            "{\"title\":\"Limites alteração\"}",
            () -> text("select title || ' ' || version from public.tasks where id = ?", task),
            Request.NO_CHECK);
      }
      case SUMMARY_READ ->
          Request.read(path(OrganizationSummaryAPI.SUMMARY_PATH, tenant) + "?today=2026-12-28");
      case USAGE_READ -> Request.read(path(EntitlementAPI.USAGE_PATH, tenant));
      case SUBSCRIPTION_READ -> Request.read(path(EntitlementAPI.SUBSCRIPTION_PATH, tenant));
      case PAYMENT_CREATE -> {
        String key = "acc05-" + UUID.randomUUID();
        yield new Request(
            "POST",
            path(PaymentAPI.PAYMENTS_PATH, tenant),
            Map.of(PaymentAPI.IDEMPOTENCY_KEY_HEADER, key),
            "{\"plan\":\"PRO\",\"method\":\"PIX\"}",
            () ->
                text(
                    "select count(*)::text from public.payments"
                        + " where tenant_id = ? and idempotency_key = ?",
                    tenant.value(),
                    key),
            Request.NO_CHECK);
      }
      case PAYMENT_LIST -> {
        UUID ofTenant = PaymentFixture.declined(tenant, owners.get(tenant).identityId());
        UUID ofB = PaymentFixture.declined(b, owners.get(b).identityId());
        yield Request.read(path(PaymentAPI.PAYMENTS_PATH, tenant))
            .whenSucceeded((who, body) ->
                assertThat(body).contains(ofTenant.toString()).doesNotContain(ofB.toString()));
      }
      case PAYMENT_READ ->
          Request.read(
              path(PaymentAPI.PAYMENT_PATH, tenant)
                  .replace(
                      "{paymentId}",
                      PaymentFixture.declined(tenant, owners.get(tenant).identityId()).toString()));
      case AUDIT_LIST ->
          Request.read(path(AuditAPI.AUDIT_PATH, tenant))
              .whenSucceeded(
                  (who, body) -> assertThat(body).contains("\"items\"").doesNotContain("@"));
      case INVITATION_LIST ->
          Request.read(path(InvitationAPI.INVITATIONS_PATH, tenant))
              .whenSucceeded((who, body) ->
                  assertThat(body).doesNotContain(invitationOfB.toString()).isNotEmpty());
      case INVITATION_REVOKE -> {
        UUID target =
            tenant.equals(suspended)
                ? invitationOfSuspended
                : invite(tenant, MembershipRole.MEMBER);
        yield new Request(
            "DELETE",
            path(InvitationAPI.INVITATION_PATH, tenant)
                .replace("{invitationId}", target.toString()),
            Map.of(),
            null,
            () -> text("select status from public.invitations where id = ?", target),
            Request.NO_CHECK);
      }
    };
  }

  /**
   * A fresh project of {@code tenant}, created by its OWNER and assigned to nobody (a fixture:
   * assigning participants is PRJ-05), so the matrix decides by role alone: OWNER and ADMIN reach
   * it, MANAGER, MEMBER and VIEWER do not.
   */
  private ProjectId unassignedProject(TenantId tenant) throws SQLException {
    return ProjectFixture.project(
        tenant, owners.get(tenant).identityId(), "Limites projeto", Instant.now());
  }

  /** A task of {@code target}, created by the organization's OWNER, assigned to nobody. */
  private UUID taskOf(TenantId tenant, ProjectId target) throws SQLException {
    UUID task = UUID.randomUUID();
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "insert into public.tasks (tenant_id, id, project_id, title, created_by)"
                    + " values (?, ?, ?, 'Limites leitura', ?)")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, task);
      statement.setObject(3, target.value());
      statement.setObject(4, owners.get(tenant).identityId().value());
      statement.executeUpdate();
    }
    return task;
  }

  /** A listing of A never shows the member of B. */
  private void nothingOfB(Caller who, String body) {
    assertThat(body).doesNotContain(people.get(Caller.OUTSIDER).identityId().toString());
  }

  // ------------------------------------------------------------------------- vertical escalation

  /**
   * An ADMIN administers everyone but OWNERs: it can neither make anyone OWNER (itself included)
   * nor change, remove, invite or uninvite an OWNER. Nothing changes.
   */
  @Test
  void anAdminCanNeitherCreateAnOwnerNorActOnOne() throws SQLException {
    IdentityId admin = people.get(Caller.ADMIN).identityId();
    IdentityId owner = people.get(Caller.OWNER).identityId();
    IdentityId viewer = viewer(a);
    UUID ownerInvitation = invite(a, MembershipRole.OWNER);
    String before = organizationState(a) + invitationsOf(a);

    for (Request attempt :
        List.of(
            write("PATCH", member(a, admin), "{\"role\":\"OWNER\"}"),
            write("PATCH", member(a, viewer), "{\"role\":\"OWNER\"}"),
            write("PATCH", member(a, owner), "{\"role\":\"MEMBER\"}"),
            write("DELETE", member(a, owner), null),
            write(
                "POST",
                path(InvitationAPI.INVITATIONS_PATH, a),
                "{\"email\":\"acc05-dono@example.com\",\"role\":\"OWNER\"}"),
            write(
                "DELETE",
                path(InvitationAPI.INVITATION_PATH, a)
                    .replace("{invitationId}", ownerInvitation.toString()),
                null))) {
      assertRefused(send(Caller.ADMIN, attempt), 403, "authorization.permission_denied");
    }
    assertThat(organizationState(a) + invitationsOf(a)).isEqualTo(before);
  }

  /** No role below ADMIN raises itself, to ADMIN or OWNER. */
  @Test
  void noRoleBelowAdminRaisesItself() throws SQLException {
    for (Caller caller : List.of(Caller.MANAGER, Caller.MEMBER, Caller.VIEWER)) {
      IdentityId self = people.get(caller).identityId();
      for (String role : List.of("ADMIN", "OWNER")) {
        assertRefused(
            send(caller, write("PATCH", member(a, self), "{\"role\":\"" + role + "\"}")),
            403,
            "authorization.permission_denied");
      }
      assertThat(membershipState(a, self)).isEqualTo(caller.name() + " ACTIVE");
    }
  }

  /** The last OWNER can neither demote nor remove themself: the organization keeps an owner. */
  @Test
  void theLastOwnerCannotLeaveTheOrganizationWithoutOne() throws SQLException {
    TenantId alone = scenario.organization("Limites dono único");
    Caller owner = Caller.OUTSIDER;
    scenario.grant(alone, people.get(owner).identityId(), MembershipRole.OWNER);
    IdentityId self = people.get(owner).identityId();

    assertRefused(
        send(owner, write("PATCH", member(alone, self), "{\"role\":\"ADMIN\"}")),
        409,
        "organization.last_owner");
    assertRefused(
        send(owner, write("DELETE", member(alone, self), null)), 409, "organization.last_owner");
    assertThat(membershipState(alone, self)).isEqualTo("OWNER ACTIVE");
  }

  // --------------------------------------------------------------------------------- IDOR / BOLA

  /**
   * Identifiers of organization B used through organization A, by A's OWNER: a member of B is not a
   * member of A, an invitation of B is not an invitation of A, and B's own routes do not exist for
   * A's OWNER. Each answer is the not-found of the object or of the organization, and B is
   * unchanged.
   */
  @Test
  void objectsOfAnotherOrganizationAreNotFoundThroughThisOne() throws SQLException {
    IdentityId memberOfB = people.get(Caller.OUTSIDER).identityId();
    IdentityId memberOfA = people.get(Caller.VIEWER).identityId();
    String before = organizationState(b) + invitationsOf(b);

    assertRefused(
        send(Caller.OWNER, write("PATCH", member(a, memberOfB), "{\"role\":\"VIEWER\"}")),
        404,
        "organization.member_not_found");
    assertRefused(
        send(Caller.OWNER, write("DELETE", member(a, memberOfB), null)),
        404,
        "organization.member_not_found");
    assertRefused(
        send(
            Caller.OWNER,
            write(
                "DELETE",
                path(InvitationAPI.INVITATION_PATH, a)
                    .replace("{invitationId}", invitationOfB.toString()),
                null)),
        404,
        "invitation.not_found");
    for (Request attempt :
        List.of(
            Request.read(organization(b)),
            Request.read(path(MemberAPI.MEMBERS_PATH, b)),
            Request.read(path(InvitationAPI.INVITATIONS_PATH, b)),
            write("PATCH", member(b, memberOfB), "{\"role\":\"VIEWER\"}"),
            write("PATCH", member(b, memberOfA), "{\"role\":\"VIEWER\"}"),
            write(
                "DELETE",
                path(InvitationAPI.INVITATION_PATH, b)
                    .replace("{invitationId}", invitationOfB.toString()),
                null))) {
      assertRefused(send(Caller.OWNER, attempt), 404, "tenant.not_found");
    }
    assertThat(organizationState(b) + invitationsOf(b)).isEqualTo(before);
  }

  /**
   * Task identifiers used through the wrong route by A's OWNER ({@code TSK-04}): a task of B
   * through A's project, a task of A's other project through this one, and B's own routes. Each
   * answer is the not-found of the task, of the project or of the organization; assigning B's
   * member to A's task is refused as a non-participant; no task of A or B changes.
   */
  @Test
  void tasksOfAnotherOrganizationOrProjectAreNotFoundThroughThisOne() throws SQLException {
    ProjectId projectOfA = unassignedProject(a);
    ProjectId otherProjectOfA = unassignedProject(a);
    ProjectId projectOfB = unassignedProject(b);
    UUID taskOfA = taskOf(a, projectOfA);
    UUID taskOfOtherProject = taskOf(a, otherProjectOfA);
    UUID taskOfB = taskOf(b, projectOfB);
    String before = tasksState(taskOfA, taskOfOtherProject, taskOfB);

    for (UUID wrong : List.of(taskOfB, taskOfOtherProject)) {
      String path = task(a, projectOfA, wrong);
      assertRefused(send(Caller.OWNER, Request.read(path)), 404, "task.not_found");
      assertRefused(
          send(Caller.OWNER, patchTask(path, "{\"title\":\"Tomada\"}")), 404, "task.not_found");
    }
    assertRefused(
        send(
            Caller.OWNER,
            Request.read(
                path(TaskAPI.TASKS_PATH, a).replace("{projectId}", projectOfB.toString()))),
        404,
        "project.not_found");
    for (Request attempt :
        List.of(
            Request.read(task(b, projectOfB, taskOfB)),
            patchTask(task(b, projectOfB, taskOfB), "{\"title\":\"Tomada\"}"),
            write(
                "POST",
                path(TaskAPI.TASKS_PATH, b).replace("{projectId}", projectOfB.toString()),
                "{\"title\":\"Intrusa\"}"))) {
      assertRefused(send(Caller.OWNER, attempt), 404, "tenant.not_found");
    }
    assertRefused(
        send(
            Caller.OWNER,
            patchTask(
                task(a, projectOfA, taskOfA),
                "{\"assigneeId\":\"" + people.get(Caller.OUTSIDER).identityId() + "\"}")),
        422,
        "task.assignee_not_participant");

    assertThat(tasksState(taskOfA, taskOfOtherProject, taskOfB)).isEqualTo(before);
  }

  private String task(TenantId tenant, ProjectId project, UUID task) {
    return path(TaskAPI.TASK_PATH, tenant)
        .replace("{projectId}", project.toString())
        .replace("{taskId}", task.toString());
  }

  private static Request patchTask(String path, String body) {
    return new Request(
        "PATCH", path, Map.of("If-Match", "\"0\""), body, () -> "", Request.NO_CHECK);
  }

  private String tasksState(UUID... tasks) throws SQLException {
    StringBuilder state = new StringBuilder();
    for (UUID one : tasks) {
      state.append(
          text(
              "select title || ' ' || version || ' ' || coalesce(assignee_identity_id::text, '-')"
                  + " from public.tasks where id = ?",
              one));
    }
    return state.toString();
  }

  // ------------------------------------------------------------------------------------- helpers

  /** One HTTP request of the suite and how to read what it may change. */
  private record Request(
      String method,
      String path,
      Map<String, String> headers,
      String body,
      StateReader state,
      SuccessCheck afterSuccess) {

    static final SuccessCheck NO_CHECK = (who, body) -> {};

    static Request read(String path) {
      return new Request("GET", path, Map.of(), null, () -> "", NO_CHECK);
    }

    Request whenSucceeded(SuccessCheck check) {
      return new Request(method, path, headers, body, state, check);
    }
  }

  @FunctionalInterface
  private interface StateReader {
    String read() throws SQLException;
  }

  @FunctionalInterface
  private interface SuccessCheck {
    void check(Caller who, String body);
  }

  private static Request write(String method, String path, String body) {
    return new Request(method, path, Map.of(), body, () -> "", Request.NO_CHECK);
  }

  /**
   * Sends a request as the caller: people through their browser session, with the CSRF token on a
   * write when the session holds one; service principals with their bearer token and nothing else.
   */
  private HttpResponse<String> send(Caller caller, Request request) {
    Map<String, String> headers = new HashMap<>(request.headers());
    if (caller.isServicePrincipal()) {
      headers.put("Authorization", "Bearer " + tokens.get(caller));
      return new HttpProbe(port)
          .exchange(request.method(), request.path(), headers, request.body());
    }
    BrowserSession browser = browsers.get(caller);
    if (!request.method().equals("GET")) {
      browser.get(BrowserSession.SESSION_PATH);
      browser
          .cookie(BrowserSession.CSRF_COOKIE)
          .ifPresent(token -> headers.put(BrowserSession.CSRF_HEADER, token));
    }
    return browser.send(request.method(), request.path(), headers, request.body());
  }

  private static void assertRefused(HttpResponse<String> response, int status, String code) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    assertThat(ProblemDocument.of(response).code()).as(response.body()).isEqualTo(code);
  }

  private void join(TenantId tenant, Caller caller, MembershipRole role) {
    BrowserSession browser = new BrowserSession(port);
    String subject = "acc05-" + caller.name().toLowerCase() + "-" + UUID.randomUUID();
    assertThat(browser.signIn(identityProvider, subject).statusCode()).isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    scenario.grant(tenant, identity, role);
    browsers.put(caller, browser);
    people.put(caller, new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject));
  }

  /** A fresh identity made VIEWER of the organization: a target any administrator may act on. */
  private IdentityId viewer(TenantId tenant) {
    IdentityId identity =
        identities
            .register(
                new ExternalIdentity(
                    TestIdentityProvider.ISSUER, "acc05-target-" + UUID.randomUUID()))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.VIEWER);
    return identity;
  }

  /** A pending invitation created by the organization's OWNER through the real use case. */
  private UUID invite(TenantId tenant, MembershipRole role) {
    String email = "acc05-alvo-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    return createInvitation
        .execute(
            new CreateInvitationCommand(
                resolver.resolve(owners.get(tenant), tenant), InvitationEmail.of(email), role))
        .invitation()
        .id();
  }

  private static String organization(TenantId tenant) {
    return OrganizationAPI.ORGANIZATION_PATH.replace("{tenantId}", tenant.toString());
  }

  private static String path(String template, TenantId tenant) {
    return template.replace("{tenantId}", tenant.toString());
  }

  private static String member(TenantId tenant, IdentityId identity) {
    return path(MemberAPI.MEMBER_PATH, tenant).replace("{identityId}", identity.toString());
  }

  private static String membershipState(TenantId tenant, IdentityId identity) throws SQLException {
    return text(
        "select role || ' ' || status from public.memberships where tenant_id = ? and identity_id = ?",
        tenant.value(),
        identity.value());
  }

  /** Name, version and every membership of the organization, in a stable order. */
  private static String organizationState(TenantId tenant) throws SQLException {
    return text(
        "select t.name || ' ' || t.version || ' ' || string_agg("
            + "m.identity_id || ':' || m.role || ':' || m.status, ',' order by m.identity_id)"
            + " from public.tenants t join public.memberships m on m.tenant_id = t.id"
            + " where t.id = ? group by t.name, t.version",
        tenant.value());
  }

  private static String invitationsOf(TenantId tenant) throws SQLException {
    return text(
        "select coalesce(string_agg(id || ':' || status, ',' order by id), '')"
            + " from public.invitations where tenant_id = ?",
        tenant.value());
  }

  private static String text(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        return rows.next() ? String.valueOf(rows.getString(1)) : "none";
      }
    }
  }
}
