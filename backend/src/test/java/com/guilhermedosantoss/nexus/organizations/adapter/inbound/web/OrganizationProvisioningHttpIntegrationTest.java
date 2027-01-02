package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST /app/api/v1/organizations} por HTTP real, com o login real do BFF, o cookie de sessão
 * e o token de CSRF ({@code ORG-02}): o contrato que o navegador usa, status a status, e as linhas
 * gravadas por trás de cada resposta.
 */
@IntegrationTest
class OrganizationProvisioningHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String PATH = "/app/api/v1/organizations";

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private TenantAccessResolver resolver;

  private BrowserSession alice;
  private BrowserSession bob;
  private AuthenticatedIdentity aliceIdentity;
  private String aliceSubject;

  OrganizationProvisioningHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void signIn() {
    alice = new BrowserSession(port);
    bob = new BrowserSession(port);
    aliceSubject = "alice-" + UUID.randomUUID();
    aliceIdentity =
        new AuthenticatedIdentity(
            signIn(alice, aliceSubject), TestIdentityProvider.ISSUER, aliceSubject);
    signIn(bob, "bob-" + UUID.randomUUID());
  }

  @Test
  void createsTheOrganizationWithTheSessionsPersonAsOwner() throws SQLException {
    String slug = slug();
    HttpResponse<String> response =
        create(alice, key(), body("  Empresa   A ", slug.toUpperCase()));

    assertThat(response.statusCode()).isEqualTo(201);
    JsonNode organization = JSON.readTree(response.body());
    String id = organization.get("id").asString();
    assertThat(organization.get("name").asString()).isEqualTo("Empresa A");
    assertThat(organization.get("slug").asString()).isEqualTo(slug);
    assertThat(response.headers().firstValue("Location")).contains(PATH + "/" + id);
    assertThat(response.headers().firstValue("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("application/json"));
    assertThat(resolver.resolve(aliceIdentity, TenantId.parse(id)).role())
        .isEqualTo(TenantRole.OWNER);
    assertThat(count("select count(*) from public.audit_events where tenant_id = ?::uuid", id))
        .isEqualTo(1);
  }

  /**
   * O navegador repete a requisição depois de um tempo esgotado: a mesma resposta, nada de novo.
   */
  @Test
  void aRepeatedRequestGetsTheSameAnswerAndCreatesNothing() throws SQLException {
    String key = key();
    String body = body("Empresa A", slug());
    HttpResponse<String> first = create(alice, key, body);
    HttpResponse<String> again = create(alice, key, body);

    assertThat(again.statusCode()).isEqualTo(201);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(again.headers().firstValue("Location"))
        .isEqualTo(first.headers().firstValue("Location"));
    assertThat(
            count(
                "select count(*) from public.provisioning_requests where idempotency_key = ?", key))
        .isEqualTo(1);
  }

  @Test
  void theSameKeyWithAnotherBodyIsAConflict() {
    String key = key();
    create(alice, key, body("Empresa A", slug()));

    assertProblem(
        create(alice, key, body("Empresa B", slug())), 409, "provisioning.idempotency_key_reused");
  }

  @Test
  void aSlugInUseIsAConflictForAnyoneElse() {
    String slug = slug();
    create(alice, key(), body("Empresa A", slug));

    assertProblem(create(bob, key(), body("Outra", slug)), 409, "organization.slug_unavailable");
  }

  @Test
  void theIdempotencyKeyIsRequiredAndMustBeAnOpaqueToken() {
    String body = body("Empresa A", slug());
    ProblemDocument missing =
        assertProblem(create(alice, null, body), 400, "request.invalid_parameter");
    assertThat(missing.details())
        .anySatisfy(detail -> assertThat(detail.get("field")).isEqualTo("Idempotency-Key"));
    assertProblem(create(alice, "short", body), 400, "provisioning.invalid_idempotency_key");
    assertProblem(
        create(alice, "alice@example.com-123456", body),
        400,
        "provisioning.invalid_idempotency_key");
  }

  @Test
  void anInvalidBodyIsRefusedWithItsOwnCode() {
    assertProblem(
        create(alice, key(), "{\"slug\":\"" + slug() + "\"}"), 400, "request.validation_failed");
    assertProblem(create(alice, key(), body("", slug())), 400, "organization.invalid_name");
    assertProblem(
        create(alice, key(), body("Empresa A", "-no-")), 400, "organization.invalid_slug");
    assertProblem(create(alice, key(), "{not json"), 400, "request.malformed_body");
  }

  /** O identificador, o dono e o plano nunca são do cliente: campos a mais não mudam nada. */
  @Test
  void aClientCannotChooseTheIdentifierTheOwnerOrThePlan() throws SQLException {
    String chosenId = UUID.randomUUID().toString();
    String bobsIdentity = UUID.randomUUID().toString();
    String body =
        "{\"name\":\"Empresa A\",\"slug\":\""
            + slug()
            + "\",\"id\":\""
            + chosenId
            + "\",\"ownerIdentityId\":\""
            + bobsIdentity
            + "\",\"plan\":\"PRO\",\"role\":\"OWNER\"}";

    HttpResponse<String> response = create(alice, key(), body);

    assertThat(response.statusCode()).isEqualTo(201);
    String id = JSON.readTree(response.body()).get("id").asString();
    assertThat(id).isNotEqualTo(chosenId);
    assertThat(count("select count(*) from public.tenants where id = ?::uuid", chosenId)).isZero();
    assertThat(
            count(
                "select count(*) from public.memberships where tenant_id = ?::uuid and identity_id = ?::uuid and role = 'OWNER'",
                id,
                aliceIdentity.identityId().value().toString()))
        .isEqualTo(1);
    assertThat(
            count(
                "select count(*) from public.subscriptions where tenant_id = ?::uuid and plan_code = 'FREE'",
                id))
        .isEqualTo(1);
    assertThat(
            count(
                "select count(*) from public.subscriptions where tenant_id = ?::uuid and plan_code = 'PRO'",
                id))
        .isZero();
  }

  @Test
  void withoutASessionOrWithoutTheCsrfTokenNothingIsCreated() throws SQLException {
    String slug = slug();
    // O CSRF é conferido antes da autenticação: uma requisição anônima sem token é 403, e com o
    // token que o navegador anônimo obteve é 401.
    BrowserSession anonymous = new BrowserSession(port);
    assertProblem(
        anonymous.send("POST", PATH, Map.of("Idempotency-Key", key()), body("Empresa A", slug)),
        403,
        "auth.csrf_rejected");
    assertProblem(
        create(anonymous, key(), body("Empresa A", slug)), 401, "auth.authentication_required");
    assertProblem(
        alice.send("POST", PATH, Map.of("Idempotency-Key", key()), body("Empresa A", slug)),
        403,
        "auth.csrf_rejected");
    assertThat(count("select count(*) from public.tenants where slug = ?", slug)).isZero();
  }

  private HttpResponse<String> create(BrowserSession browser, String key, String body) {
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = new HashMap<>();
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    if (key != null) {
      headers.put("Idempotency-Key", key);
    }
    return browser.send("POST", PATH, headers, body);
  }

  private static ProblemDocument assertProblem(
      HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).isEqualTo(code);
    assertThat(problem.rawBody())
        .doesNotContainIgnoringCase("sql")
        .doesNotContain("provisioning_requests");
    return problem;
  }

  private IdentityId signIn(BrowserSession browser, String subject) {
    assertThat(browser.signIn(identityProvider, subject).statusCode()).isEqualTo(302);
    return new IdentityId(
        UUID.fromString(
            JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                .get("identityId")
                .asString()));
  }

  private static String body(String name, String slug) {
    return "{\"name\":\"" + name + "\",\"slug\":\"" + slug + "\"}";
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static String slug() {
    return "org-" + UUID.randomUUID().toString().substring(0, 13);
  }

  private static long count(String sql, String... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int i = 0; i < parameters.length; i++) {
        statement.setString(i + 1, parameters[i]);
      }
      try (ResultSet result = statement.executeQuery()) {
        result.next();
        return result.getLong(1);
      }
    }
  }
}
