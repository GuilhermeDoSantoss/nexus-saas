package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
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
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.json.JsonMapper;

/**
 * O arquivamento por HTTP real (PRJ-04): {@code DELETE} num projeto, com sessão, token de CSRF e
 * {@code If-Match}; a situação, o contador e a auditoria gravados por trás de cada resposta são
 * lidos de volta como o superusuário.
 *
 * <p>A organização A está no FREE, com um membro de cada papel; os projetos dela ocupam as próprias
 * vagas da quota ({@link ProjectFixture#counted}), como ocupariam criações de verdade.
 */
@IntegrationTest
class ProjectArchivingHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantAccessScenario scenario;
  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private TenantId a;
  private TenantId b;

  ProjectArchivingHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Arquivo HTTP A");
    b = quota.organizationOnFree("Arquivo HTTP B");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(a, signIn("marcos"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("mirela"), MembershipRole.MEMBER);
    scenario.grant(b, signIn("estranho"), MembershipRole.OWNER);
  }

  /**
   * O OWNER arquiva com a tag do projeto: {@code 204}, o projeto é lido de volta como ARCHIVED com
   * uma tag nova, o contador diminui em um, e uma mudança responde {@code 409 project.archived}.
   * Repetir com a tag nova responde {@code 204} e não libera nada; com a antiga, {@code 412}.
   */
  @Test
  void archivingAnswersNoContentAndTheProjectStaysReadable() throws SQLException {
    ProjectId project = ProjectFixture.counted(a, people.get("guilherme"), "Site");
    String path = path(a) + "/" + project;
    assertThat(counter(a)).isEqualTo(1);

    assertThat(delete("guilherme", path, "\"0\"").statusCode()).isEqualTo(204);

    HttpResponse<String> read = browsers.get("guilherme").get(path);
    assertThat(JSON.readTree(read.body()).get("status").asString()).isEqualTo("ARCHIVED");
    assertThat(read.headers().firstValue("ETag")).contains("\"1\"");
    assertThat(counter(a)).isZero();
    assertProblem(patch("guilherme", path, "\"1\"", "{\"name\":\"X\"}"), 409, "project.archived");

    assertThat(delete("guilherme", path, "\"1\"").statusCode()).isEqualTo(204);
    assertProblem(delete("guilherme", path, "\"0\""), 412, "project.version_mismatch");
    assertThat(counter(a)).isZero();
    assertThat(ProjectFixture.audited(a, project, "project.archived")).isEqualTo(1);
  }

  /**
   * As recusas por HTTP deixam o projeto ativo e a vaga dele ocupada: sem {@code If-Match}, {@code
   * 428}; malformado, {@code 400}; velho, {@code 412}; sem token de CSRF, {@code 403}; MEMBER,
   * {@code 403}; um MANAGER que não participa, {@code 404}; o OWNER de outra organização, {@code
   * 404}; um projeto desconhecido, {@code 404}.
   */
  @Test
  void refusedArchivesLeaveTheProjectActive() throws SQLException {
    ProjectId project = ProjectFixture.counted(a, people.get("guilherme"), "Ativo");
    String path = path(a) + "/" + project;

    assertProblem(delete("guilherme", path, null), 428, "request.precondition_required");
    assertProblem(delete("guilherme", path, "0"), 400, "request.invalid_precondition");
    assertProblem(delete("guilherme", path, "\"9\""), 412, "project.version_mismatch");
    Map<String, String> noCsrf = new HashMap<>();
    noCsrf.put("If-Match", "\"0\"");
    assertProblem(
        browsers.get("guilherme").send("DELETE", path, noCsrf), 403, "auth.csrf_rejected");
    assertProblem(delete("mirela", path, "\"0\""), 403, "authorization.permission_denied");
    assertProblem(delete("marcos", path, "\"0\""), 404, "project.not_found");
    assertProblem(delete("estranho", path, "\"0\""), 404, "tenant.not_found");
    assertProblem(delete("estranho", path(b) + "/" + project, "\"0\""), 404, "project.not_found");
    assertProblem(
        delete("guilherme", path(a) + "/" + UUID.randomUUID(), "\"0\""), 404, "project.not_found");

    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Ativo|-|0|ACTIVE");
    assertThat(counter(a)).isEqualTo(1);
  }

  /** Um MANAGER participante arquiva o projeto de que participa. */
  @Test
  void anAssignedManagerArchives() throws SQLException {
    ProjectId project = ProjectFixture.counted(a, people.get("guilherme"), "Do gestor");
    ProjectFixture.assign(a, project, people.get("marcos"));

    assertThat(delete("marcos", path(a) + "/" + project, "\"0\"").statusCode()).isEqualTo(204);
    assertThat(ProjectFixture.stored(a, project)).endsWith("|ARCHIVED");
    assertThat(counter(a)).isZero();
  }

  private HttpResponse<String> delete(String person, String path, String ifMatch) {
    return send(person, "DELETE", path, ifMatch, null);
  }

  private HttpResponse<String> patch(String person, String path, String ifMatch, String body) {
    return send(person, "PATCH", path, ifMatch, body);
  }

  private HttpResponse<String> send(
      String person, String method, String path, String ifMatch, String body) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = new HashMap<>();
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    if (ifMatch != null) {
      headers.put("If-Match", ifMatch);
    }
    if (body == null) {
      return browser.send(method, path, headers);
    }
    headers.put("Content-Type", "application/json");
    return browser.send(method, path, headers, body);
  }

  private static String path(TenantId tenant) {
    return "/app/api/v1/organizations/" + tenant + "/projects";
  }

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

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("projects_");
  }
}
