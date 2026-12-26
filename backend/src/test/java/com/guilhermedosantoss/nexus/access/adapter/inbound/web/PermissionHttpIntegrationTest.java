package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/**
 * Authentication, tenant resolution and the permission matrix together, over HTTP, with the real
 * browser login and real memberships ({@code ACC-01} on {@code ISO-06}).
 *
 * <p>Two fixture routes, present only in this test's application context, exercise the matrix
 * through the HTTP edge independently of the business routes: reading the audit trail ({@code
 * AUDIT_READ}, OWNER and ADMIN) and changing the organization's settings ({@code
 * ORGANIZATION_UPDATE_SETTINGS}, OWNER only). Each handler receives the resolved {@link
 * TenantAccess} and asks the production {@link PermissionGuard}, exactly as a use case will.
 *
 * <p>Scenario: person 1 is OWNER of A, MEMBER of B, revoked ADMIN of C, without membership in D and
 * MEMBER of a suspended organization; person 2 is ADMIN of A and VIEWER of B.
 *
 * <p>The answers this proves: {@code 401} without a session; {@code 404} without an active
 * membership; {@code 403 tenant.suspended} in a suspended organization; {@code 403
 * authorization.permission_denied} for a member whose role does not allow the action, with nothing
 * in the document that names a role; and the CSRF check before any of it on a write.
 */
@IntegrationTest
@Import(PermissionHttpIntegrationTest.Fixture.class)
class PermissionHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String AUDIT = "/app/api/v1/fixtures/organizations/%s/audit";
  private static final String SETTINGS = "/app/api/v1/fixtures/organizations/%s/settings";

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId organizationA;
  private TenantId organizationB;
  private TenantId organizationC;
  private TenantId organizationD;
  private TenantId suspended;
  private BrowserSession person1;
  private BrowserSession person2;
  private IdentityId identity2;

  PermissionHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Fixture {
    @Bean
    GuardedFixtureController guardedFixtureController(PermissionGuard guard) {
      return new GuardedFixtureController(guard);
    }
  }

  /** Two actions of future capabilities, each guarded as their use cases will be. */
  @RestController
  static class GuardedFixtureController {

    private final PermissionGuard guard;

    GuardedFixtureController(PermissionGuard guard) {
      this.guard = guard;
    }

    @GetMapping("/app/api/v1/fixtures/organizations/{tenantId}/audit")
    Map<String, String> audit(TenantAccess access) {
      guard.require(access, Permission.AUDIT_READ, ResourceFacts.none());
      return Map.of("tenantId", access.context().tenantId().toString());
    }

    @PutMapping("/app/api/v1/fixtures/organizations/{tenantId}/settings")
    ResponseEntity<Void> settings(TenantAccess access) {
      guard.require(access, Permission.ORGANIZATION_UPDATE_SETTINGS, ResourceFacts.none());
      return ResponseEntity.noContent().build();
    }
  }

  @BeforeEach
  void signInAndBuildTheScenario() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    organizationA = scenario.organization("Organização A");
    organizationB = scenario.organization("Organização B");
    organizationC = scenario.organization("Organização C");
    organizationD = scenario.organization("Organização D");
    suspended = scenario.organization("Organização suspensa");

    person1 = new BrowserSession(port);
    person2 = new BrowserSession(port);
    IdentityId identity1 = signIn(person1, "person-1");
    identity2 = signIn(person2, "person-2");

    scenario.grant(organizationA, identity1, MembershipRole.OWNER);
    scenario.grant(organizationB, identity1, MembershipRole.MEMBER);
    scenario.grant(organizationC, identity1, MembershipRole.ADMIN);
    TenantAccessScenario.revoke(organizationC, identity1);
    scenario.grant(suspended, identity1, MembershipRole.MEMBER);
    TenantAccessScenario.suspend(suspended);
    scenario.grant(organizationA, identity2, MembershipRole.ADMIN);
    scenario.grant(organizationB, identity2, MembershipRole.VIEWER);
  }

  /** The OWNER of A changes A's settings; as a MEMBER of B the same person cannot change B's. */
  @Test
  void ownerActionsWorkOnlyWhereThePersonIsOwner() {
    assertThat(put(person1, SETTINGS, organizationA).statusCode()).isEqualTo(204);

    assertDenied(put(person1, SETTINGS, organizationB));
    assertThat(put(person1, SETTINGS, organizationA).statusCode())
        .as("back to A, nothing of B carried over")
        .isEqualTo(204);
  }

  /** The ADMIN reads the audit trail and still cannot change settings reserved to the OWNER. */
  @Test
  void anAdminReadsTheAuditTrailButCannotActAsOwner() {
    assertThat(person2.get(String.format(AUDIT, organizationA)).statusCode()).isEqualTo(200);
    assertDenied(put(person2, SETTINGS, organizationA));
  }

  /** MEMBER and VIEWER: no audit, no writes. */
  @Test
  void membersAndViewersNeitherReadTheAuditTrailNorWrite() {
    assertDenied(person1.get(String.format(AUDIT, organizationB)));
    assertDenied(person2.get(String.format(AUDIT, organizationB)));
    assertDenied(put(person2, SETTINGS, organizationB));
  }

  /** Before any permission: no membership is 404, a suspended organization is its own 403. */
  @Test
  void withoutAnActiveMembershipTheMatrixIsNeverReached() {
    for (TenantId absent : List.of(organizationC, organizationD, new TenantId(UUID.randomUUID()))) {
      ProblemDocument problem = ProblemDocument.of(person1.get(String.format(AUDIT, absent)));
      assertThat(problem.status()).isEqualTo(404);
      assertThat(problem.code()).isEqualTo("tenant.not_found");
    }
    ProblemDocument suspension = ProblemDocument.of(put(person1, SETTINGS, suspended));
    assertThat(suspension.status()).isEqualTo(403);
    assertThat(suspension.code()).isEqualTo("tenant.suspended");
  }

  /** A promotion and a demotion made between two requests apply to the next request. */
  @Test
  void aRoleChangedBetweenRequestsAppliesToTheNextRequest() throws SQLException {
    assertDenied(person2.get(String.format(AUDIT, organizationB)));

    TenantAccessScenario.changeRole(organizationB, identity2, "ADMIN");
    assertThat(person2.get(String.format(AUDIT, organizationB)).statusCode()).isEqualTo(200);

    TenantAccessScenario.changeRole(organizationB, identity2, "VIEWER");
    assertDenied(person2.get(String.format(AUDIT, organizationB)));
  }

  @Test
  void withoutASessionTheAnswerIsUnauthenticated() {
    assertThat(
            ProblemDocument.of(new HttpProbe(port).get(String.format(AUDIT, organizationA)))
                .status())
        .isEqualTo(401);
  }

  /** CSRF protection answers first: an OWNER's write without the token never reaches the matrix. */
  @Test
  void aWriteWithoutTheCsrfTokenIsRefusedBeforeAnyPermission() {
    ProblemDocument problem =
        ProblemDocument.of(person1.send("PUT", String.format(SETTINGS, organizationA), Map.of()));

    assertThat(problem.status()).isEqualTo(403);
    assertThat(problem.code()).isEqualTo("auth.csrf_rejected");
  }

  private void assertDenied(HttpResponse<String> response) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).isEqualTo(403);
    assertThat(problem.code()).isEqualTo("authorization.permission_denied");
    assertThat(response.body()).doesNotContain("OWNER", "ADMIN", "MANAGER", "MEMBER", "VIEWER");
  }

  private HttpResponse<String> put(BrowserSession person, String route, TenantId tenant) {
    person.get(String.format(AUDIT, tenant));
    String token = person.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    return person.send(
        "PUT", String.format(route, tenant), Map.of(BrowserSession.CSRF_HEADER, token));
  }

  private IdentityId signIn(BrowserSession browser, String label) {
    HttpResponse<String> callback =
        browser.signIn(identityProvider, label + "-" + UUID.randomUUID());
    assertThat(callback.statusCode()).isEqualTo(302);
    return new IdentityId(
        UUID.fromString(
            JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                .get("identityId")
                .asString()));
  }
}
