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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As organizações da pessoa por HTTP real ({@code ORG-03}): o login do BFF, o cookie de sessão, o
 * token de CSRF, o resolvedor de acesso à organização, a matriz de permissões, {@code ETag}/{@code
 * If-Match} e as linhas gravadas por trás de cada resposta.
 */
@IntegrationTest
class OrganizationWorkspaceHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String LIST = OrganizationAPI.PATH;

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantAccessScenario scenario;
  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private TenantId a;
  private TenantId b;
  private TenantId c;

  OrganizationWorkspaceHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /** Guilherme é OWNER de A e MANAGER de B; Clara é ADMIN de A; Vítor é VIEWER de A. */
  @BeforeEach
  void organizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Empresa A");
    b = scenario.organization("Empresa B");
    c = scenario.organization("Empresa C");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(b, people.get("guilherme"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("clara"), MembershipRole.ADMIN);
    scenario.grant(a, signIn("vitor"), MembershipRole.VIEWER);
    scenario.grant(c, signIn("estranho"), MembershipRole.OWNER);
    signIn("novato");
  }

  @Test
  void theListCarriesEachOrganizationWithTheRoleAndNothingAboutOtherPeople() {
    HttpResponse<String> response = browser("guilherme").get(LIST);

    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode items = JSON.readTree(response.body()).get("items");
    assertThat(items).hasSize(2);
    Map<String, String> roles = new HashMap<>();
    items.forEach(item -> {
      List<String> fields = new ArrayList<>();
      item.propertyNames().forEach(fields::add);
      assertThat(fields).containsExactlyInAnyOrder("id", "name", "slug", "status", "role");
      roles.put(item.get("id").asString(), item.get("role").asString());
    });
    assertThat(roles).containsEntry(a.toString(), "OWNER").containsEntry(b.toString(), "MANAGER");
    assertThat(response.body())
        .doesNotContain(c.toString())
        .doesNotContain(TestIdentityProvider.ISSUER)
        .doesNotContain("subject");
  }

  /** Cenário 1: antes de criar ou entrar numa organização, a lista é vazia, e não um erro. */
  @Test
  void aNewcomerGetsAnEmptyList() {
    HttpResponse<String> response = browser("novato").get(LIST);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(response.body()).get("items")).isEmpty();
  }

  @Test
  void readingAnOrganizationAnswersWithTheRoleAndAnEntityTag() {
    HttpResponse<String> response = browser("vitor").get(organization(a));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("ETag")).contains("\"0.viewer\"");
    JsonNode body = JSON.readTree(response.body());
    assertThat(body.get("id").asString()).isEqualTo(a.toString());
    assertThat(body.get("role").asString()).isEqualTo("VIEWER");
    assertThat(body.get("status").asString()).isEqualTo("ACTIVE");
  }

  /**
   * Cenários 7 a 9: organizações desconhecidas, alheias ou malformadas; cabeçalhos nunca escolhem
   * uma.
   */
  @Test
  void unknownForeignOrManipulatedOrganizationsAreNotFound() {
    assertProblem(browser("guilherme").get(organization(c)), 404, "tenant.not_found");
    assertProblem(
        browser("guilherme").get(organization(new TenantId(UUID.randomUUID()))),
        404,
        "tenant.not_found");
    assertProblem(
        browser("guilherme").get(LIST + "/not-a-tenant"), 400, "tenant.invalid_identifier");
    HttpResponse<String> withHeader =
        browser("guilherme").send("GET", organization(b), Map.of("X-Tenant-ID", c.toString()));
    assertThat(withHeader.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(withHeader.body()).get("id").asString()).isEqualTo(b.toString());
  }

  @Test
  void theOwnerRenamesWithTheCurrentTagAndGetsTheNextOne() throws SQLException {
    HttpResponse<String> response =
        patch("guilherme", a, "\"0.owner\"", "{\"name\":\"Empresa A Nova\"}");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.headers().firstValue("ETag")).contains("\"1.owner\"");
    assertThat(JSON.readTree(response.body()).get("name").asString()).isEqualTo("Empresa A Nova");
    assertThat(stored(a)).isEqualTo("Empresa A Nova 1");
  }

  /** Cenários 11 a 13 e entrada inválida: nada muda em nenhum destes casos. */
  @Test
  void refusalsAndInvalidRequestsChangeNothing() throws SQLException {
    String before = stored(a);

    assertProblem(
        patch("clara", a, "\"0\"", "{\"name\":\"Tomada\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        patch("vitor", a, "\"0\"", "{\"name\":\"Tomada\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        patch("guilherme", b, "\"0\"", "{\"name\":\"Tomada\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        patch("guilherme", a, "\"7.owner\"", "{\"name\":\"Tomada\"}"),
        412,
        "organization.version_mismatch");
    assertProblem(
        patch("guilherme", a, "*", "{\"name\":\"Tomada\"}"), 428, "request.precondition_required");
    assertProblem(
        patch("guilherme", a, null, "{\"name\":\"Tomada\"}"), 428, "request.precondition_required");
    assertProblem(
        patch("guilherme", a, "\"0.owner\"", "{\"name\":\"   \"}"),
        400,
        "organization.invalid_name");
    assertProblem(patch("guilherme", a, "\"0.owner\"", "{}"), 400, "request.validation_failed");

    assertThat(stored(a)).isEqualTo(before);
  }

  /**
   * Todas as formas de {@code If-Match} por HTTP ({@code API-04}, RFC 9110, seção 13.1.1): ausente
   * ou {@code *} é {@code 428}; sintaxe inválida, {@code *} dentro de uma lista ou uma lista acima
   * do limite é {@code 400}; uma lista sem nenhuma tag que possa corresponder (fraca, de outro
   * papel, sem o papel, que não é uma versão, de uma versão antiga) é {@code 412}. Cada resposta é
   * um documento de problema com o identificador de correlação dele, que não repete o cabeçalho, e
   * nada muda.
   */
  @Test
  void everyFormOfIfMatchThatCannotProceedHasItsAnswerAndChangesNothing() throws Exception {
    String before = stored(a);
    String body = "{\"name\":\"Tomada\"}";

    for (String missing : new String[] {null, "*"}) {
      assertProblem(patch("guilherme", a, missing, body), 428, "request.precondition_required");
    }
    String overLimit = String.join(", ", java.util.Collections.nCopies(17, "\"0.owner\""));
    for (String invalid :
        new String[] {
          "0", "\"0", "W/0", "\"a b\"", "\"0.owner\" \"1.owner\"", "*, \"0.owner\"", overLimit
        }) {
      HttpResponse<String> response = patch("guilherme", a, invalid, body);
      assertProblem(response, 400, "request.invalid_precondition");
      assertThat(response.body()).doesNotContain("a b").doesNotContain("0.owner");
    }
    for (String stale :
        new String[] {
          "W/\"0.owner\"",
          "\"0\"",
          "\"0.admin\"",
          "\"-1.owner\"",
          "\"abc.owner\"",
          "\"1234567890123456789.owner\"",
          "\"9.owner\"",
          "W/\"0.owner\", \"9.owner\", \"0.viewer\""
        }) {
      assertProblem(patch("guilherme", a, stale, body), 412, "organization.version_mismatch");
    }
    assertProblem(
        twoIfMatchLines("guilherme", a, "\"8.owner\"", "\"9.owner\"", body),
        412,
        "organization.version_mismatch");

    assertThat(stored(a)).isEqualTo(before);
  }

  /**
   * RFC 9110, seção 13.1.1: uma lista é verdadeira quando qualquer tag dela corresponde. Uma lista
   * com a tag atual entre outras velhas renomeia, e duas linhas do cabeçalho também, porque são a
   * mesma lista (seção 5.3). Cada mudança confirmada avança a versão em um.
   */
  @Test
  void aListOrRepeatedLinesHoldingTheCurrentTagProceed() throws Exception {
    HttpResponse<String> listed =
        patch(
            "guilherme",
            a,
            "W/\"0.owner\", \"9.owner\", \"0.owner\"",
            "{\"name\":\"Empresa A Lista\"}");
    assertThat(listed.statusCode()).isEqualTo(200);
    assertThat(listed.headers().firstValue("ETag")).contains("\"1.owner\"");

    HttpResponse<String> repeated =
        twoIfMatchLines(
            "guilherme", a, "\"0.owner\"", "\"1.owner\"", "{\"name\":\"Empresa A Linhas\"}");
    assertThat(repeated.statusCode()).isEqualTo(200);
    assertThat(repeated.headers().firstValue("ETag")).contains("\"2.owner\"");
    assertThat(stored(a)).isEqualTo("Empresa A Linhas 2");
  }

  /**
   * RFC 9110, seção 13.2.1: uma requisição recusada sem a precondição é recusada do mesmo jeito com
   * ela. Um ADMIN ou um VIEWER é negado seja o {@code If-Match} ausente, um curinga, inválido ou
   * até a tag atual da própria representação deles; para quem não é membro, é não encontrado.
   */
  @Test
  void refusalsThatDoNotDependOnThePreconditionComeFirst() throws SQLException {
    String before = stored(a);
    String body = "{\"name\":\"Tomada\"}";

    for (String ifMatch : new String[] {null, "*", "\"0", "\"0.admin\"", "\"9.admin\""}) {
      assertProblem(patch("clara", a, ifMatch, body), 403, "authorization.permission_denied");
    }
    assertProblem(patch("vitor", a, null, body), 403, "authorization.permission_denied");
    assertProblem(patch("estranho", a, null, body), 404, "tenant.not_found");

    assertThat(stored(a)).isEqualTo(before);
  }

  /**
   * RFC 9110, seção 8.8.1: o corpo mostra o papel de quem chama, então a tag forte o inclui. Dois
   * membros veem tags diferentes para a mesma versão, e quando Clara vira OWNER a tag dela muda sem
   * a versão mudar: a que ela tinha não corresponde mais, a nova sim.
   */
  @Test
  void theTagChangesWithTheRoleTheBodyShows() throws SQLException {
    assertThat(browser("guilherme").get(organization(a)).headers().firstValue("ETag"))
        .contains("\"0.owner\"");
    assertThat(browser("clara").get(organization(a)).headers().firstValue("ETag"))
        .contains("\"0.admin\"");

    TenantAccessScenario.changeRole(a, people.get("clara"), "OWNER");

    HttpResponse<String> reread = browser("clara").get(organization(a));
    assertThat(reread.headers().firstValue("ETag")).contains("\"0.owner\"");
    assertThat(JSON.readTree(reread.body()).get("role").asString()).isEqualTo("OWNER");
    assertProblem(
        patch("clara", a, "\"0.admin\"", "{\"name\":\"Empresa A Clara\"}"),
        412,
        "organization.version_mismatch");
    assertThat(patch("clara", a, "\"0.owner\"", "{\"name\":\"Empresa A Clara\"}").statusCode())
        .isEqualTo(200);
  }

  /**
   * RFC 6585, seção 3: um {@code 428} explica como reenviar e não pode ser guardado por um cache. A
   * resposta é um documento de problema com o código estável, uma orientação que cita {@code
   * If-Match}, o identificador de correlação e {@code Cache-Control: no-store}; o curinga recebe
   * uma orientação própria sob o mesmo código.
   */
  @Test
  void aPreconditionRequiredAnswerGuidesTheClientAndIsNeverCached() {
    HttpResponse<String> missing = patch("guilherme", a, null, "{\"name\":\"Tomada\"}");
    HttpResponse<String> wildcard = patch("guilherme", a, "*", "{\"name\":\"Tomada\"}");

    for (HttpResponse<String> response : List.of(missing, wildcard)) {
      assertThat(response.statusCode()).isEqualTo(428);
      assertThat(response.headers().firstValue("Content-Type"))
          .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
      assertThat(response.headers().firstValue("Cache-Control"))
          .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
      JsonNode problem = JSON.readTree(response.body());
      assertThat(problem.get("type").asString()).endsWith("/problems/precondition-required");
      assertThat(problem.get("code").asString()).isEqualTo("request.precondition_required");
      assertThat(problem.get("correlationId").asString()).isNotBlank();
      assertThat(problem.get("detail").asString()).contains("If-Match", "ETag");
    }
    assertThat(JSON.readTree(wildcard.body()).get("detail").asString())
        .contains("names no version");
  }

  /** Um cabeçalho maior do que o contêiner aceita nunca chega à aplicação. */
  @Test
  void anOversizedIfMatchIsRefusedBeforeTheApplication() throws SQLException {
    String before = stored(a);
    String huge = "\"" + "9".repeat(20_000) + ".owner\"";

    HttpResponse<String> response = patch("guilherme", a, huge, "{\"name\":\"Tomada\"}");

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).doesNotContain("99999");
    assertThat(stored(a)).isEqualTo(before);
  }

  /** Campos a mais nunca chegam ao slug, à situação ou ao identificador. */
  @Test
  void onlyTheNameChangesWhateverTheBodyCarries() throws SQLException {
    String slug = text("select slug from public.tenants where id = ?", a.value());
    HttpResponse<String> response =
        patch(
            "guilherme",
            a,
            "\"0.owner\"",
            "{\"name\":\"Nome\",\"slug\":\"outro\",\"status\":\"SUSPENDED\",\"id\":\""
                + UUID.randomUUID()
                + "\"}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(text("select slug || ' ' || status from public.tenants where id = ?", a.value()))
        .isEqualTo(slug + " ACTIVE");
  }

  /** Cenários 16 a 18: sem sessão, sem token de CSRF ou com um token de integração: nada muda. */
  @Test
  void withoutASessionTheTokenOrWithAnIntegrationTokenNothingChanges() throws SQLException {
    String before = stored(a);
    BrowserSession anonymous = new BrowserSession(port);

    assertProblem(anonymous.get(LIST), 401, "auth.authentication_required");
    assertProblem(
        browser("guilherme")
            .send("PATCH", organization(a), Map.of("If-Match", "\"0\""), "{\"name\":\"X\"}"),
        403,
        "auth.csrf_rejected");
    HttpResponse<String> withBearer =
        new HttpProbe(port)
            .getWithBearerToken(LIST, identityProvider.tokenWithScope("projects:read"));
    assertThat(withBearer.statusCode()).isBetween(400, 499);
    assertThat(withBearer.body()).doesNotContain(a.toString());

    assertThat(stored(a)).isEqualTo(before);
  }

  /** Cenário 21: uma sessão, A, depois B, depois A: cada resposta é a organização da rota dela. */
  @Test
  void oneSessionMovesBetweenOrganizationsByRouteOnly() {
    for (TenantId organization : List.of(a, b, a, b, a)) {
      JsonNode body = JSON.readTree(browser("guilherme").get(organization(organization)).body());
      assertThat(body.get("id").asString()).isEqualTo(organization.toString());
      assertThat(body.get("role").asString())
          .isEqualTo(organization.equals(a) ? "OWNER" : "MANAGER");
    }
  }

  /**
   * Cenário 22: duas "abas" da mesma sessão leem A e B ao mesmo tempo, muitas vezes. Cada resposta
   * é da própria rota: nenhum estado de uma requisição chega à outra.
   */
  @Test
  void twoTabsOfTheSameSessionReadDifferentOrganizationsAtTheSameTime() {
    String cookie =
        BrowserSession.SESSION_COOKIE
            + "="
            + browser("guilherme").cookie(BrowserSession.SESSION_COOKIE).orElseThrow();
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    List<CompletableFuture<Boolean>> checks = new ArrayList<>();
    for (int round = 0; round < 30; round++) {
      TenantId organization = round % 2 == 0 ? a : b;
      HttpRequest request =
          HttpRequest.newBuilder(
                  URI.create("http://localhost:" + port + organization(organization)))
              .header("Cookie", cookie)
              .GET()
              .build();
      checks.add(
          client
              .sendAsync(request, HttpResponse.BodyHandlers.ofString())
              .thenApply(response ->
                  response.statusCode() == 200
                      && JSON.readTree(response.body())
                          .get("id")
                          .asString()
                          .equals(organization.toString())));
    }
    checks.forEach(check -> assertThat(check.join()).isTrue());
  }

  /**
   * Cenário 23: removida entre duas requisições, a pessoa continua com a sessão válida, e A sumiu.
   */
  @Test
  void aRevocationTakesEffectOnTheNextRequest() throws SQLException {
    assertThat(browser("clara").get(organization(a)).statusCode()).isEqualTo(200);

    TenantAccessScenario.revoke(a, people.get("clara"));

    assertProblem(browser("clara").get(organization(a)), 404, "tenant.not_found");
    assertThat(JSON.readTree(browser("clara").get(LIST).body()).get("items")).isEmpty();
    assertThat(browser("clara").get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
  }

  /** Cenário 5: uma organização suspensa continua na lista e não pode ser aberta. */
  @Test
  void aSuspendedOrganizationIsListedWithItsStatusAndCannotBeOpened() throws SQLException {
    TenantAccessScenario.suspend(b);

    JsonNode items = JSON.readTree(browser("guilherme").get(LIST).body()).get("items");
    assertThat(items)
        .anySatisfy(item -> {
          assertThat(item.get("id").asString()).isEqualTo(b.toString());
          assertThat(item.get("status").asString()).isEqualTo("SUSPENDED");
        });
    assertProblem(browser("guilherme").get(organization(b)), 403, "tenant.suspended");
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private IdentityId signIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(browser.signIn(identityProvider, label + "-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    browsers.put(label, browser);
    people.put(label, identity);
    return identity;
  }

  private BrowserSession browser(String label) {
    return browsers.get(label);
  }

  private static String organization(TenantId organization) {
    return OrganizationAPI.ORGANIZATION_PATH.replace("{tenantId}", organization.toString());
  }

  /**
   * Um PATCH com duas linhas do cabeçalho {@code If-Match}. A RFC 9110, seção 5.3, faz delas uma
   * lista só, e o framework as junta com uma vírgula.
   */
  private HttpResponse<String> twoIfMatchLines(
      String person, TenantId organization, String first, String second, String body)
      throws Exception {
    BrowserSession browser = browser(person);
    browser.get(BrowserSession.SESSION_PATH);
    String cookies =
        BrowserSession.SESSION_COOKIE
            + "="
            + browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow()
            + "; "
            + BrowserSession.CSRF_COOKIE
            + "="
            + browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    java.net.http.HttpRequest request =
        java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://127.0.0.1:" + port + organization(organization)))
            .method("PATCH", java.net.http.HttpRequest.BodyPublishers.ofString(body))
            .header("Content-Type", "application/json")
            .header("Cookie", cookies)
            .header(
                BrowserSession.CSRF_HEADER,
                browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow())
            .header("If-Match", first)
            .header("If-Match", second)
            .build();
    try (java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient()) {
      return client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
    }
  }

  private HttpResponse<String> patch(
      String person, TenantId organization, String ifMatch, String body) {
    BrowserSession browser = browser(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = new HashMap<>();
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    if (ifMatch != null) {
      headers.put("If-Match", ifMatch);
    }
    return browser.send("PATCH", organization(organization), headers, body);
  }

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("tenants");
  }

  private static String stored(TenantId organization) throws SQLException {
    return text(
        "select name || ' ' || version from public.tenants where id = ?", organization.value());
  }

  private static String text(String sql, Object parameter) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, parameter);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getString(1);
      }
    }
  }
}
