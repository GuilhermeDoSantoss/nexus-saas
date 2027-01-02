package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A administração de membros por HTTP real ({@code ACC-02}): o login do BFF, o cookie de sessão, o
 * token de CSRF, o resolvedor de acesso à organização, a matriz de permissões e o banco, status a
 * status, com as linhas gravadas por trás de cada resposta e os campos que cada visão pode e não
 * pode levar.
 */
@IntegrationTest
class MemberHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantAccessScenario scenario;
  private TenantId organization;
  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private final Map<String, String> subjects = new HashMap<>();

  MemberHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /** Uma organização com dois OWNERs e um membro de cada outro papel, todos com a sessão aberta. */
  @BeforeEach
  void organizationWithEverySignedInRole() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    organization = scenario.organization("Equipe");
    join("ana", MembershipRole.OWNER);
    join("bruno", MembershipRole.OWNER);
    join("carla", MembershipRole.ADMIN);
    join("davi", MembershipRole.MANAGER);
    join("elisa", MembershipRole.MEMBER);
    join("fabio", MembershipRole.VIEWER);
  }

  // -------------------------------------------------------------------------------------- listagem

  @Test
  void theAdministrativeListCarriesRoleStatusAndDatesAndNothingAboutTheIdentityProvider() {
    HttpResponse<String> response = browser("ana").get(members(""));

    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode page = JSON.readTree(response.body());
    assertThat(page.get("items")).hasSize(6);
    assertThat(page.get("nextCursor").isNull()).isTrue();
    JsonNode carla = item(page, "carla");
    assertThat(fieldNames(carla))
        .containsExactlyInAnyOrder(
            "identityId", "displayName", "role", "status", "joinedAt", "revokedAt");
    assertThat(carla.get("role").asString()).isEqualTo("ADMIN");
    assertThat(carla.get("status").asString()).isEqualTo("ACTIVE");
    assertThat(carla.get("revokedAt").isNull()).isTrue();
    assertThat(carla.get("joinedAt").asString()).matches("\\d{4}-\\d{2}-\\d{2}T.*Z");
    assertNoIdentityProviderData(response.body());

    assertThat(browser("carla").get(members("")).statusCode()).isEqualTo(200);
    assertThat(browser("davi").get(members("")).statusCode()).isEqualTo(200);
  }

  @Test
  void aMemberReadsOnlyCollaboratorIdentifiersAndAViewerReadsNeitherList() {
    assertProblem(browser("elisa").get(members("")), 403, "authorization.permission_denied");

    HttpResponse<String> collaborators = browser("elisa").get(collaborators(""));
    assertThat(collaborators.statusCode()).isEqualTo(200);
    JsonNode page = JSON.readTree(collaborators.body());
    assertThat(page.get("items")).hasSize(6);
    page.get("items")
        .forEach(item -> assertThat(fieldNames(item)).containsExactly("identityId", "displayName"));
    assertThat(collaborators.body())
        .doesNotContain("OWNER", "ADMIN", "ACTIVE", "joinedAt", "role", "status");
    assertNoIdentityProviderData(collaborators.body());

    assertProblem(browser("fabio").get(members("")), 403, "authorization.permission_denied");
    assertProblem(browser("fabio").get(collaborators("")), 403, "authorization.permission_denied");
  }

  @Test
  void pagesAreBoundedAndChainedByAnOpaqueCursor() {
    List<String> seen = new ArrayList<>();
    String cursor = null;
    do {
      HttpResponse<String> response =
          browser("davi").get(members("?limit=4" + (cursor == null ? "" : "&cursor=" + cursor)));
      assertThat(response.statusCode()).isEqualTo(200);
      JsonNode page = JSON.readTree(response.body());
      assertThat(page.get("items").size()).isLessThanOrEqualTo(4);
      page.get("items").forEach(item -> seen.add(item.get("identityId").asString()));
      cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asString();
    } while (cursor != null);
    assertThat(seen).hasSize(6).doesNotHaveDuplicates();

    assertProblem(
        browser("davi").get(members("?cursor=" + seen.getFirst())),
        400,
        "organization.invalid_member_cursor");
    assertProblem(browser("davi").get(members("?limit=0")), 400, "request.validation_failed");
    assertProblem(browser("davi").get(members("?limit=101")), 400, "request.validation_failed");
    assertProblem(
        browser("davi").get(members("?status=DELETED")), 400, "request.invalid_parameter");
  }

  // -------------------------------------------------------------------------------------- mudanças

  @Test
  void anOwnerChangesARoleAndTheAnswerAndTheStoreAgree() throws SQLException {
    HttpResponse<String> response = patch("ana", "davi", "{\"role\":\"ADMIN\"}");

    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode body = JSON.readTree(response.body());
    assertThat(body.get("identityId").asString()).isEqualTo(people.get("davi").toString());
    assertThat(body.get("role").asString()).isEqualTo("ADMIN");
    assertThat(storedRole("davi")).isEqualTo("ADMIN");
    assertThat(
            count(
                "select count(*) from public.audit_events where tenant_id = ? and action ="
                    + " 'membership.role_changed' and previous_role = 'MANAGER' and new_role = 'ADMIN'",
                organization.value()))
        .isEqualTo(1);
  }

  @Test
  void escalationAndInvalidRequestsAreRefusedWithTheirCodes() throws SQLException {
    assertProblem(
        patch("carla", "ana", "{\"role\":\"MEMBER\"}"), 403, "authorization.permission_denied");
    assertProblem(
        patch("carla", "elisa", "{\"role\":\"OWNER\"}"), 403, "authorization.permission_denied");
    assertProblem(
        patch("elisa", "elisa", "{\"role\":\"OWNER\"}"), 403, "authorization.permission_denied");
    assertProblem(
        patch("davi", "fabio", "{\"role\":\"MEMBER\"}"), 403, "authorization.permission_denied");
    assertProblem(
        patch("ana", "elisa", "{\"role\":\"owner\"}"), 400, "organization.invalid_member_role");
    assertProblem(patch("ana", "elisa", "{}"), 400, "request.validation_failed");
    assertProblem(
        patchPath("ana", MemberAPI.MEMBERS_PATH + "/not-an-identifier", "{\"role\":\"MEMBER\"}"),
        400,
        "identity.invalid_identifier");
    assertProblem(
        patchPath("ana", memberPath(new IdentityId(UUID.randomUUID())), "{\"role\":\"MEMBER\"}"),
        404,
        "organization.member_not_found");

    assertThat(storedRole("ana")).isEqualTo("OWNER");
    assertThat(storedRole("elisa")).isEqualTo("MEMBER");
    assertThat(storedRole("fabio")).isEqualTo("VIEWER");
  }

  /** O último OWNER também é protegido por HTTP: 409, nada muda. */
  @Test
  void theLastOwnerCannotBeRemovedOrDemoted() throws SQLException {
    assertThat(delete("ana", "bruno").statusCode()).isEqualTo(204);

    assertProblem(patch("ana", "ana", "{\"role\":\"ADMIN\"}"), 409, "organization.last_owner");
    assertProblem(delete("ana", "ana"), 409, "organization.last_owner");
    assertThat(storedRole("ana")).isEqualTo("OWNER");
    assertThat(storedStatus("ana")).isEqualTo("ACTIVE");
  }

  /**
   * A sessão de um membro removido continua válida, e a próxima requisição dele à organização é um
   * 404; remover de novo é um conflito, e não um sucesso calado.
   */
  /**
   * Um papel mudado enquanto a pessoa está com a sessão aberta vale na próxima requisição dela
   * ({@code IAM-06}): a sessão não leva papel nenhum; toda requisição o resolve pela membership.
   */
  @Test
  void aRoleChangedDuringTheSessionAppliesToTheNextRequest() {
    assertThat(browser("davi").get(members("")).statusCode()).as("MANAGER lists").isEqualTo(200);

    assertThat(patch("ana", "davi", "{\"role\":\"VIEWER\"}").statusCode()).isEqualTo(200);

    assertProblem(browser("davi").get(members("")), 403, "authorization.permission_denied");
    assertThat(browser("davi").get(BrowserSession.SESSION_PATH).statusCode())
        .as("the session itself is still valid")
        .isEqualTo(200);
  }

  @Test
  void aRemovedMemberLosesAccessOnTheNextRequest() throws SQLException {
    assertThat(browser("elisa").get(collaborators("")).statusCode()).isEqualTo(200);

    HttpResponse<String> removed = delete("carla", "elisa");

    assertThat(removed.statusCode()).isEqualTo(204);
    assertThat(removed.body()).isEmpty();
    assertThat(storedStatus("elisa")).isEqualTo("REVOKED");
    assertProblem(browser("elisa").get(collaborators("")), 404, "tenant.not_found");
    assertThat(browser("elisa").get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    assertProblem(delete("carla", "elisa"), 409, "organization.membership_already_revoked");
    JsonNode history = JSON.readTree(browser("carla").get(members("?status=REVOKED")).body());
    assertThat(history.get("items"))
        .singleElement()
        .satisfies(item -> {
          assertThat(item.get("identityId").asString()).isEqualTo(people.get("elisa").toString());
          assertThat(item.get("revokedAt").isNull()).isFalse();
        });
  }

  @Test
  void anotherOrganizationIsNotFoundAndItsMembersAreNotFoundHere() throws SQLException {
    TenantId other = scenario.organization("Outra");
    IdentityId stranger = signIn("gil");
    scenario.grant(other, stranger, MembershipRole.OWNER);

    assertProblem(
        browser("ana").get(MemberAPI.MEMBERS_PATH.replace("{tenantId}", other.toString())),
        404,
        "tenant.not_found");
    assertProblem(
        patchPath("ana", memberPath(stranger), "{\"role\":\"VIEWER\"}"),
        404,
        "organization.member_not_found");
    assertThat(
            count(
                "select count(*) from public.memberships where tenant_id = ? and role = 'OWNER'",
                other.value()))
        .isEqualTo(1);
  }

  /** Cenários 19 e 20: sem uma sessão, e sem o token de CSRF, nada muda. */
  @Test
  void withoutASessionOrTheCsrfTokenNothingChanges() throws SQLException {
    BrowserSession anonymous = new BrowserSession(port);
    assertProblem(anonymous.get(members("")), 401, "auth.authentication_required");
    anonymous.get(BrowserSession.SESSION_PATH);
    assertProblem(
        anonymous.send(
            "DELETE",
            memberPath(people.get("elisa")),
            Map.of(
                BrowserSession.CSRF_HEADER,
                anonymous.cookie(BrowserSession.CSRF_COOKIE).orElseThrow())),
        401,
        "auth.authentication_required");
    assertProblem(
        browser("ana").send("DELETE", memberPath(people.get("elisa")), Map.of()),
        403,
        "auth.csrf_rejected");
    assertProblem(
        browser("ana")
            .send(
                "PATCH",
                memberPath(people.get("elisa")),
                Map.of("Content-Type", "application/json"),
                "{\"role\":\"ADMIN\"}"),
        403,
        "auth.csrf_rejected");

    assertThat(storedStatus("elisa")).isEqualTo("ACTIVE");
    assertThat(storedRole("elisa")).isEqualTo("MEMBER");
  }

  /**
   * Um token de integração nunca chega à administração de membros: nenhum service principal está
   * vinculado.
   */
  @Test
  void anIntegrationTokenReachesNoMemberData() {
    String token = identityProvider.tokenWithScope("projects:read");
    HttpProbe probe = new HttpProbe(port);

    HttpResponse<String> browserRoute = probe.getWithBearerToken(members(""), token);
    HttpResponse<String> integrationRoute =
        probe.getWithBearerToken("/api/v1/organizations/" + organization + "/members", token);

    for (HttpResponse<String> response : List.of(browserRoute, integrationRoute)) {
      assertThat(response.statusCode()).isBetween(400, 499);
      people.values().forEach(id -> assertThat(response.body()).doesNotContain(id.toString()));
    }
  }

  // --------------------------------------------------------------- convites na perda de autoridade

  /**
   * Por HTTP ({@code GOV-33}): rebaixar um ADMIN que emitiu um convite o revoga na mesma
   * requisição. A resposta da mudança de papel não muda; a listagem de convites mostra o convite
   * revogado; a mudança de papel e a revogação são dois eventos do mesmo identificador de
   * correlação, atribuídos ao OWNER que fez a mudança.
   */
  @Test
  void demotingAnAdminRevokesTheInvitationTheyCanNoLongerGrant() throws SQLException {
    BrowserSession carla = browser("carla");
    carla.get(BrowserSession.SESSION_PATH);
    HttpResponse<String> created =
        carla.send(
            "POST",
            InvitationAPI.INVITATIONS_PATH.replace("{tenantId}", organization.toString()),
            Map.of(
                BrowserSession.CSRF_HEADER, carla.cookie(BrowserSession.CSRF_COOKIE).orElseThrow()),
            "{\"email\":\"gov33-"
                + UUID.randomUUID().toString().substring(0, 8)
                + "@example.com\",\"role\":\"MEMBER\"}");
    assertThat(created.statusCode()).isEqualTo(201);
    String invitation = JSON.readTree(created.body()).get("id").asString();
    String correlation = "gov33-" + UUID.randomUUID();
    BrowserSession ana = browser("ana");
    ana.get(BrowserSession.SESSION_PATH);

    HttpResponse<String> changed =
        ana.send(
            "PATCH",
            memberPath(people.get("carla")),
            Map.of(
                BrowserSession.CSRF_HEADER,
                ana.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
                "X-Correlation-Id",
                correlation),
            "{\"role\":\"MEMBER\"}");

    assertThat(changed.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(changed.body()).get("role").asString()).isEqualTo("MEMBER");
    HttpResponse<String> listing =
        ana.get(InvitationAPI.INVITATIONS_PATH.replace("{tenantId}", organization.toString()));
    JsonNode revoked = null;
    for (JsonNode item : JSON.readTree(listing.body()).get("items")) {
      if (item.get("id").asString().equals(invitation)) {
        revoked = item;
      }
    }
    assertThat(revoked).isNotNull();
    assertThat(revoked.get("status").asString()).isEqualTo("REVOKED");
    assertThat(correlatedEvents(correlation))
        .containsExactlyInAnyOrder(
            people.get("ana") + " membership.role_changed " + people.get("carla"),
            people.get("ana") + " invitation.revoked_on_authority_loss " + invitation);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private List<String> correlatedEvents(String correlation) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select actor_identity_id || ' ' || action || ' ' || resource_id"
                    + " from public.audit_events where tenant_id = ? and correlation_id = ?")) {
      statement.setObject(1, organization.value());
      statement.setString(2, correlation);
      try (ResultSet result = statement.executeQuery()) {
        while (result.next()) {
          rows.add(result.getString(1));
        }
      }
    }
    return rows;
  }

  private void join(String label, MembershipRole role) {
    scenario.grant(organization, signIn(label), role);
  }

  private IdentityId signIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    String subject = label + "-" + UUID.randomUUID();
    assertThat(browser.signIn(identityProvider, subject).statusCode()).isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    browsers.put(label, browser);
    people.put(label, identity);
    subjects.put(label, subject);
    return identity;
  }

  private BrowserSession browser(String label) {
    return browsers.get(label);
  }

  private String members(String query) {
    return MemberAPI.MEMBERS_PATH.replace("{tenantId}", organization.toString()) + query;
  }

  private String collaborators(String query) {
    return MemberAPI.COLLABORATORS_PATH.replace("{tenantId}", organization.toString()) + query;
  }

  private String memberPath(IdentityId member) {
    return MemberAPI.MEMBER_PATH
        .replace("{tenantId}", organization.toString())
        .replace("{identityId}", member.toString());
  }

  private HttpResponse<String> patch(String actor, String target, String body) {
    return patchPath(actor, memberPath(people.get(target)), body);
  }

  private HttpResponse<String> patchPath(String actor, String path, String body) {
    BrowserSession browser = browser(actor);
    browser.get(BrowserSession.SESSION_PATH);
    return browser.send(
        "PATCH",
        path.replace("{tenantId}", organization.toString()),
        Map.of(
            BrowserSession.CSRF_HEADER,
            browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Content-Type",
            "application/json"),
        body);
  }

  private HttpResponse<String> delete(String actor, String target) {
    BrowserSession browser = browser(actor);
    browser.get(BrowserSession.SESSION_PATH);
    return browser.send(
        "DELETE",
        memberPath(people.get(target)),
        Map.of(
            BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow()));
  }

  private JsonNode item(JsonNode page, String label) {
    for (JsonNode item : page.get("items")) {
      if (item.get("identityId").asString().equals(people.get(label).toString())) {
        return item;
      }
    }
    throw new AssertionError(label + " is not in the page");
  }

  private static List<String> fieldNames(JsonNode node) {
    List<String> names = new ArrayList<>();
    node.propertyNames().forEach(names::add);
    return names;
  }

  private void assertNoIdentityProviderData(String body) {
    assertThat(body).doesNotContain(TestIdentityProvider.ISSUER, "issuer", "subject", "email");
    subjects.values().forEach(subject -> assertThat(body).doesNotContain(subject));
  }

  private static ProblemDocument assertProblem(
      HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("memberships");
    return problem;
  }

  private String storedRole(String label) throws SQLException {
    return text("role", label);
  }

  private String storedStatus(String label) throws SQLException {
    return text("status", label);
  }

  private String text(String column, String label) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select "
                    + column
                    + " from public.memberships where tenant_id = ? and identity_id = ?")) {
      statement.setObject(1, organization.value());
      statement.setObject(2, people.get(label).value());
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getString(1);
      }
    }
  }

  private static long count(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getLong(1);
      }
    }
  }
}
