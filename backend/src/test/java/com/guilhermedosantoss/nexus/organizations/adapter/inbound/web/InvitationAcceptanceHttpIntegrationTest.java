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
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O aceite de um convite por HTTP ({@code ACC-04}): sessão do navegador, CSRF, o endereço
 * verificado que veio no ID token da sessão, problem details e o que a pessoa alcança depois.
 * Confere os campos exatos da resposta e que o token nunca chega à saída.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class InvitationAcceptanceHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId a;
  private BrowserSession ana;
  private String brunoEmail;

  InvitationAcceptanceHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void anOrganizationWithAnOwner() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Aceite HTTP");
    ana = new BrowserSession(port);
    ana.signInWithEmail(identityProvider, "ana-" + UUID.randomUUID(), "ana@example.com", true);
    scenario.grant(a, identity(ana), MembershipRole.OWNER);
    brunoEmail = "bruno-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
  }

  /**
   * Cenários 1, 18, 19, 20, 30, 31: 200, o papel do convite seja o que for que o corpo afirme, e
   * depois o acesso.
   */
  @Test
  void theRecipientAcceptsAndThenReachesTheOrganization(CapturedOutput output) {
    String token = invite(brunoEmail, "MANAGER");
    BrowserSession bruno = signIn(brunoEmail, true);

    HttpResponse<String> accepted =
        post(
            bruno,
            InvitationAPI.ACCEPT_PATH,
            "{\"token\":\""
                + token
                + "\",\"tenantId\":\""
                + UUID.randomUUID()
                + "\",\"role\":\"OWNER\",\"identityId\":\""
                + UUID.randomUUID()
                + "\"}");

    assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(accepted.body());
    assertThat(fieldNames(body)).containsExactly("organizationId", "role");
    assertThat(body.get("organizationId").asString()).isEqualTo(a.toString());
    assertThat(body.get("role").asString()).isEqualTo("MANAGER");
    assertThat(accepted.body()).doesNotContain(token);
    HttpResponse<String> mine = bruno.get(OrganizationAPI.PATH);
    assertThat(mine.statusCode()).isEqualTo(200);
    assertThat(mine.body()).contains(a.toString());
    assertThat(bruno.get(OrganizationAPI.PATH + "/" + a).statusCode()).isEqualTo(200);
    assertThat(output.getAll()).doesNotContain(token);
  }

  /**
   * Cenários 3, 4, 5: sem endereço, ou com um não verificado: 403 com código próprio, nada é
   * consumido.
   */
  @Test
  void withoutAVerifiedAddressTheAnswerIs403() {
    String token = invite(brunoEmail, "MEMBER");

    assertProblem(
        post(signIn(brunoEmail, false), InvitationAPI.ACCEPT_PATH, body(token)),
        403,
        "invitation.recipient_unverified");
    assertProblem(
        post(signIn(null, true), InvitationAPI.ACCEPT_PATH, body(token)),
        403,
        "invitation.recipient_unverified");
    assertThat(post(signIn(brunoEmail, true), InvitationAPI.ACCEPT_PATH, body(token)).statusCode())
        .isEqualTo(200);
  }

  /**
   * Cenários 6, 7, 8, 12, 13: pessoa errada, token desconhecido, malformado ou ausente;
   * reutilização.
   */
  @Test
  void refusalsFollowTheProblemContract() {
    String token = invite(brunoEmail, "MEMBER");
    BrowserSession intruder = signIn("intruso@example.com", true);
    BrowserSession bruno = signIn(brunoEmail, true);

    assertProblem(
        post(intruder, InvitationAPI.ACCEPT_PATH, body(token)), 404, "invitation.not_found");
    assertProblem(
        post(bruno, InvitationAPI.ACCEPT_PATH, body("x".repeat(43))), 404, "invitation.not_found");
    assertProblem(
        post(bruno, InvitationAPI.ACCEPT_PATH, body("curto")), 404, "invitation.not_found");
    assertProblem(
        post(bruno, InvitationAPI.ACCEPT_PATH, body("x".repeat(129))),
        400,
        "request.validation_failed");
    assertProblem(post(bruno, InvitationAPI.ACCEPT_PATH, "{}"), 400, "request.validation_failed");
    assertThat(post(bruno, InvitationAPI.ACCEPT_PATH, body(token)).statusCode()).isEqualTo(200);
    assertProblem(
        post(bruno, InvitationAPI.ACCEPT_PATH, body(token)), 409, "invitation.not_pending");
  }

  /** Cenários 21, 22, 23: sem sessão, sem token de CSRF ou com um bearer token de integração. */
  @Test
  void onlyASignedInBrowserWithItsCsrfTokenMayAccept() {
    String token = invite(brunoEmail, "MEMBER");
    BrowserSession bruno = signIn(brunoEmail, true);
    bruno.get(BrowserSession.SESSION_PATH);
    HttpProbe anonymous = new HttpProbe(port);

    // Sem uma sessão também não há token de CSRF: a cadeia do navegador recusa antes do método que
    // atende a rota.
    assertThat(anonymous.post(InvitationAPI.ACCEPT_PATH, body(token)).statusCode()).isIn(401, 403);
    assertThat(
            bruno
                .send(
                    "POST",
                    InvitationAPI.ACCEPT_PATH,
                    Map.of("Content-Type", "application/json"),
                    body(token))
                .statusCode())
        .isEqualTo(403);
    HttpResponse<String> bearer =
        anonymous.exchange(
            "POST",
            InvitationAPI.ACCEPT_PATH,
            Map.of(
                "Authorization",
                "Bearer " + identityProvider.tokenWithScope("projects:read tasks:read"),
                "Content-Type",
                "application/json"),
            body(token));
    assertThat(bearer.statusCode()).isIn(401, 403);
    assertThat(post(bruno, InvitationAPI.ACCEPT_PATH, body(token)).statusCode()).isEqualTo(200);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private String invite(String email, String role) {
    HttpResponse<String> created =
        post(
            ana,
            InvitationAPI.INVITATIONS_PATH.replace("{tenantId}", a.toString()),
            "{\"email\":\"" + email + "\",\"role\":\"" + role + "\"}");
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return JSON.readTree(created.body()).get("token").asString();
  }

  private BrowserSession signIn(String email, boolean verified) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(
            browser
                .signInWithEmail(identityProvider, "pessoa-" + UUID.randomUUID(), email, verified)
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

  private static HttpResponse<String> post(BrowserSession browser, String path, String body) {
    browser.get(BrowserSession.SESSION_PATH);
    return browser.send(
        "POST",
        path,
        Map.of(
            BrowserSession.CSRF_HEADER,
            browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Content-Type",
            "application/json"),
        body);
  }

  private static String body(String token) {
    return "{\"token\":\"" + token + "\"}";
  }

  private static List<String> fieldNames(JsonNode node) {
    List<String> names = new ArrayList<>();
    node.propertyNames().forEach(names::add);
    return names;
  }

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("invitations_");
  }
}
