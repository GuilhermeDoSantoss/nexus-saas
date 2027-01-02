package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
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
 * Os endpoints de convites ({@code ACC-03}) de ponta a ponta: sessão do navegador, CSRF, resolução
 * do tenant pelo caminho, a matriz de permissões, o PostgreSQL com Row-Level Security e o contrato
 * de problem details. Confere os campos exatos da resposta, então um token ou um hash acrescentado
 * a uma listagem falha aqui.
 */
@IntegrationTest
class InvitationHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantAccessScenario scenario;
  private TenantId organization;
  private TenantId other;
  private final Map<String, BrowserSession> browsers = new HashMap<>();

  InvitationHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizationWithSignedInRoles() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    organization = scenario.organization("Convites HTTP");
    other = scenario.organization("Outra HTTP");
    scenario.grant(organization, signIn("ana"), MembershipRole.OWNER);
    scenario.grant(organization, signIn("carla"), MembershipRole.ADMIN);
    scenario.grant(organization, signIn("elisa"), MembershipRole.MEMBER);
    scenario.grant(other, signIn("gabriel"), MembershipRole.OWNER);
  }

  /** A criação responde 201, Location, no-store e o token uma única vez; a listagem nunca o tem. */
  @Test
  void createdOnceWithTheTokenThenListedWithoutIt() throws SQLException {
    HttpResponse<String> created =
        post("ana", organization, "{\"email\":\" Nova.Pessoa@Example.com \",\"role\":\"ADMIN\"}");

    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    JsonNode body = JSON.readTree(created.body());
    String id = body.get("id").asString();
    String token = body.get("token").asString();
    assertThat(fieldNames(body))
        .containsExactly("id", "email", "role", "status", "createdAt", "expiresAt", "token");
    assertThat(body.get("email").asString()).isEqualTo("nova.pessoa@example.com");
    assertThat(body.get("status").asString()).isEqualTo("PENDING");
    assertThat(token).matches("[A-Za-z0-9_-]{43}");
    assertThat(created.headers().firstValue("Cache-Control")).hasValue("no-store");
    assertThat(created.headers().firstValue("Location"))
        .hasValue(
            InvitationAPI.INVITATIONS_PATH.replace("{tenantId}", organization.toString())
                + "/"
                + id);

    HttpResponse<String> listed = browser("carla").get(invitations(organization, ""));
    assertThat(listed.statusCode()).isEqualTo(200);
    JsonNode item = JSON.readTree(listed.body()).get("items").get(0);
    assertThat(fieldNames(item))
        .containsExactly("id", "email", "role", "status", "invitedBy", "createdAt", "expiresAt");
    assertThat(listed.body()).doesNotContain(token).doesNotContainIgnoringCase("hash");
    assertThat(storedStatus(id)).isEqualTo("PENDING");
  }

  @Test
  void aSecondPendingInvitationToTheSameAddressIsAConflict() {
    post("ana", organization, "{\"email\":\"dupla@example.com\",\"role\":\"MEMBER\"}");

    assertProblem(
        post("carla", organization, "{\"email\":\"DUPLA@example.com\",\"role\":\"VIEWER\"}"),
        409,
        "invitation.already_pending");
  }

  @Test
  void invalidInputIsRefusedWithoutEchoingIt() {
    ProblemDocument email =
        assertProblem(
            post("ana", organization, "{\"email\":\"sem-arroba\",\"role\":\"MEMBER\"}"),
            400,
            "invitation.invalid_email");
    assertThat(email.rawBody()).doesNotContain("sem-arroba");
    assertProblem(
        post("ana", organization, "{\"email\":\"ok@example.com\",\"role\":\"CHEFE\"}"),
        400,
        "organization.invalid_member_role");
    assertProblem(
        browser("ana").get(invitations(organization, "?cursor=bm90LWEtY3Vyc29y")),
        400,
        "invitation.invalid_cursor");
  }

  /** A matriz por HTTP: um ADMIN nunca convida um OWNER; um MEMBER não convida nem lista. */
  @Test
  void permissionsHoldThroughHttp() {
    assertProblem(
        post("carla", organization, "{\"email\":\"dona@example.com\",\"role\":\"OWNER\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        post("elisa", organization, "{\"email\":\"x@example.com\",\"role\":\"VIEWER\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        browser("elisa").get(invitations(organization, "")),
        403,
        "authorization.permission_denied");
  }

  @Test
  void revocationAnswers204AndThenConflict() throws SQLException {
    String id =
        JSON.readTree(
                post("ana", organization, "{\"email\":\"sai@example.com\",\"role\":\"MEMBER\"}")
                    .body())
            .get("id")
            .asString();

    assertThat(delete("carla", organization, id).statusCode()).isEqualTo(204);
    assertThat(storedStatus(id)).isEqualTo("REVOKED");
    assertProblem(delete("carla", organization, id), 409, "invitation.not_pending");
  }

  /** O convite de outra organização, um id malformado ou desconhecido: o mesmo 404, nada muda. */
  @Test
  void aForeignUnknownOrMalformedInvitationIsNotFound() throws SQLException {
    String foreign =
        JSON.readTree(
                post("gabriel", other, "{\"email\":\"fora@example.com\",\"role\":\"MEMBER\"}")
                    .body())
            .get("id")
            .asString();

    for (String id : List.of(foreign, UUID.randomUUID().toString(), "nao-e-uuid")) {
      assertProblem(delete("ana", organization, id), 404, "invitation.not_found");
    }
    assertThat(storedStatus(foreign)).isEqualTo("PENDING");
    assertProblem(
        post("ana", other, "{\"email\":\"y@example.com\",\"role\":\"MEMBER\"}"),
        404,
        "tenant.not_found");
  }

  @Test
  void changesWithoutTheCsrfTokenAreRefused() {
    BrowserSession ana = browser("ana");
    ana.get(BrowserSession.SESSION_PATH);
    HttpResponse<String> response =
        ana.send(
            "POST",
            invitations(organization, ""),
            Map.of("Content-Type", "application/json"),
            "{\"email\":\"csrf@example.com\",\"role\":\"MEMBER\"}");

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.body()).doesNotContain("token\"");
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private IdentityId signIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(browser.signIn(identityProvider, label + "-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    browsers.put(label, browser);
    return new IdentityId(
        UUID.fromString(
            JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                .get("identityId")
                .asString()));
  }

  private BrowserSession browser(String label) {
    return browsers.get(label);
  }

  private static String invitations(TenantId tenant, String query) {
    return InvitationAPI.INVITATIONS_PATH.replace("{tenantId}", tenant.toString()) + query;
  }

  private HttpResponse<String> post(String actor, TenantId tenant, String body) {
    BrowserSession browser = browser(actor);
    browser.get(BrowserSession.SESSION_PATH);
    return browser.send(
        "POST",
        invitations(tenant, ""),
        Map.of(
            BrowserSession.CSRF_HEADER,
            browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Content-Type",
            "application/json"),
        body);
  }

  private HttpResponse<String> delete(String actor, TenantId tenant, String id) {
    BrowserSession browser = browser(actor);
    browser.get(BrowserSession.SESSION_PATH);
    return browser.send(
        "DELETE",
        invitations(tenant, "/" + id),
        Map.of(
            BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow()));
  }

  private static List<String> fieldNames(JsonNode node) {
    List<String> names = new ArrayList<>();
    node.propertyNames().forEach(names::add);
    return names;
  }

  private static ProblemDocument assertProblem(
      HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("invitations_");
    return problem;
  }

  private static String storedStatus(String id) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement("select status from public.invitations where id = ?")) {
      statement.setObject(1, UUID.fromString(id));
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getString(1);
      }
    }
  }
}
