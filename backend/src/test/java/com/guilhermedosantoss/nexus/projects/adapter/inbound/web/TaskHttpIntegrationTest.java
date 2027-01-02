package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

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
import java.time.Instant;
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
 * As tarefas por HTTP real (TSK-02): sessão, token de CSRF, as três rotas, os códigos de erro do
 * contrato, o cursor amarrado à lista dele e o {@code ETag} de uma tarefa.
 */
@IntegrationTest
class TaskHttpIntegrationTest {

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
  private ProjectId project;
  private ProjectId hidden;

  TaskHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Tarefas pela web A");
    TenantId b = quota.organizationOnFree("Tarefas pela web B");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(a, signIn("marcos"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("mirela"), MembershipRole.MEMBER);
    scenario.grant(a, signIn("vitoria"), MembershipRole.VIEWER);
    scenario.grant(b, signIn("estranho"), MembershipRole.OWNER);
    project = ProjectFixture.project(a, people.get("guilherme"), "Portal", Instant.now());
    hidden = ProjectFixture.project(a, people.get("guilherme"), "Oculto", Instant.now());
    ProjectFixture.assign(a, project, people.get("mirela"));
    ProjectFixture.assign(a, project, people.get("vitoria"));
  }

  /**
   * O OWNER cria uma tarefa com o MEMBER como responsável e um prazo: {@code 201}, {@code
   * Location}, {@code ETag "0"} e a tarefa; o MEMBER a lista e a lê com o mesmo {@code ETag}.
   */
  @Test
  void aCreatedTaskIsListedAndReadWithItsVersion() {
    HttpResponse<String> created =
        post(
            "guilherme",
            tasks(project),
            "{\"title\":\"  Revisar   contrato \",\"description\":\"Cláusulas\","
                + "\"assigneeId\":\""
                + people.get("mirela")
                + "\",\"dueDate\":\"2027-03-31\","
                + "\"status\":\"DONE\",\"version\":9}");

    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    assertThat(created.headers().firstValue("ETag")).contains("\"0\"");
    JsonNode task = JSON.readTree(created.body());
    assertThat(task.get("title").asString()).isEqualTo("Revisar contrato");
    assertThat(task.get("status").asString())
        .as("the body cannot choose the status")
        .isEqualTo("TODO");
    assertThat(task.get("assigneeId").asString()).isEqualTo(people.get("mirela").toString());
    assertThat(task.get("dueDate").asString()).isEqualTo("2027-03-31");
    String location = created.headers().firstValue("Location").orElseThrow();
    assertThat(location).isEqualTo(tasks(project) + "/" + task.get("id").asString());

    HttpResponse<String> read = browsers.get("mirela").get(location);
    assertThat(read.statusCode()).isEqualTo(200);
    assertThat(read.headers().firstValue("ETag")).contains("\"0\"");
    JsonNode page = JSON.readTree(browsers.get("mirela").get(tasks(project)).body());
    assertThat(page.get("items").size()).isEqualTo(1);
    assertThat(page.get("nextCursor").isNull()).isTrue();
  }

  /** Toda recusa do contrato, com o código dela; nenhuma delas cria nada. */
  @Test
  void refusalsCarryTheContractCodes() throws SQLException {
    assertProblem(
        post("mirela", tasks(project), "{\"title\":\"X\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(post("marcos", tasks(hidden), "{\"title\":\"X\"}"), 404, "project.not_found");
    assertProblem(post("estranho", tasks(project), "{\"title\":\"X\"}"), 404, "tenant.not_found");
    assertProblem(
        post("guilherme", tasks(project), "{\"title\":\"   \"}"), 400, "task.invalid_title");
    assertProblem(
        post("guilherme", tasks(project), "{\"title\":\"X\",\"dueDate\":\"31/03/2027\"}"),
        400,
        "task.invalid_due_date");
    assertProblem(
        post(
            "guilherme",
            tasks(project),
            "{\"title\":\"X\",\"assigneeId\":\"" + people.get("marcos") + "\"}"),
        422,
        "task.assignee_not_participant");
    assertProblem(
        post("guilherme", tasks(project), "{\"title\":\"X\",\"assigneeId\":\"abc\"}"),
        422,
        "task.assignee_not_participant");
    assertProblem(
        browsers
            .get("guilherme")
            .send(
                "POST",
                tasks(project),
                Map.of("Content-Type", "application/json"),
                "{\"title\":\"X\"}"),
        403,
        "auth.csrf_rejected");
    assertProblem(
        browsers.get("guilherme").get(tasks(project) + "?status=done"), 400, "task.invalid_filter");
    assertProblem(
        browsers.get("guilherme").get(tasks(project) + "?assigneeId=x"),
        400,
        "task.invalid_filter");
    assertProblem(
        browsers.get("guilherme").get(tasks(project) + "/" + UUID.randomUUID()),
        404,
        "task.not_found");
    assertProblem(browsers.get("mirela").get(tasks(hidden)), 404, "project.not_found");
    assertThat(ProblemDocument.of(post("guilherme", tasks(project), "{}")).status()).isEqualTo(400);
    assertThat(
            ProblemDocument.of(browsers.get("guilherme").get(tasks(project) + "?limit=0")).status())
        .isEqualTo(400);
    assertThat(
            ProblemDocument.of(browsers.get("guilherme").get(tasks(project) + "?limit=101"))
                .status())
        .isEqualTo(400);
    ProjectFixture.archive(a, project);
    assertProblem(post("guilherme", tasks(project), "{\"title\":\"X\"}"), 409, "project.archived");

    assertThat(
            JSON.readTree(browsers.get("guilherme").get(tasks(project)).body()).get("items").size())
        .isZero();
  }

  /**
   * A lista é paginada com um cursor amarrado ao projeto e aos filtros dela: a próxima página a
   * continua, e um cursor reutilizado com outro filtro é recusado ({@code 400
   * task.invalid_cursor}).
   */
  @Test
  void theListPagesWithACursorBoundToItsFilters() {
    for (int index = 0; index < 3; index++) {
      assertThat(
              post("guilherme", tasks(project), "{\"title\":\"Tarefa " + index + "\"}")
                  .statusCode())
          .isEqualTo(201);
    }

    JsonNode first =
        JSON.readTree(
            browsers.get("guilherme").get(tasks(project) + "?status=TODO&limit=2").body());
    String cursor = first.get("nextCursor").asString();
    JsonNode second =
        JSON.readTree(
            browsers
                .get("guilherme")
                .get(tasks(project) + "?status=TODO&limit=2&cursor=" + cursor)
                .body());

    assertThat(first.get("items").size()).isEqualTo(2);
    assertThat(second.get("items").size()).isEqualTo(1);
    assertThat(second.get("nextCursor").isNull()).isTrue();
    assertProblem(
        browsers.get("guilherme").get(tasks(project) + "?limit=2&cursor=" + cursor),
        400,
        "task.invalid_cursor");
  }

  /**
   * TSK-03 por HTTP: {@code If-Match} obrigatório ({@code 428}), o {@code ETag} novo depois de uma
   * mudança, uma tag velha ({@code 412}), {@code null} que remove o prazo (GOV-13), os códigos de
   * situação, título e data inválidos, o VIEWER recusado como responsável, e o MEMBER responsável
   * mudando a situação da tarefa dele e mais nada.
   */
  @Test
  void aTaskChangesWithItsVersionAndTheContractCodes() {
    HttpResponse<String> created =
        post("guilherme", tasks(project), "{\"title\":\"Publicar\",\"dueDate\":\"2027-03-31\"}");
    String task = tasks(project) + "/" + JSON.readTree(created.body()).get("id").asString();
    assertThat(JSON.readTree(browsers.get("guilherme").get(task).body()).get("dueDate").asString())
        .as("GOV-13: a calendar date, returned as sent")
        .isEqualTo("2027-03-31");

    assertProblem(
        patch("guilherme", task, null, "{\"status\":\"IN_PROGRESS\"}"),
        428,
        "request.precondition_required");
    HttpResponse<String> changed =
        patch("guilherme", task, "\"0\"", "{\"status\":\"IN_PROGRESS\",\"dueDate\":null}");
    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
    assertThat(changed.headers().firstValue("ETag")).contains("\"1\"");
    assertThat(JSON.readTree(changed.body()).get("dueDate").isNull()).isTrue();
    assertThat(JSON.readTree(changed.body()).get("status").asString()).isEqualTo("IN_PROGRESS");

    assertProblem(
        patch("guilherme", task, "\"0\"", "{\"title\":\"Velha\"}"), 412, "task.version_mismatch");
    assertProblem(
        patch("guilherme", task, "\"1\"", "{\"status\":\"feito\"}"), 400, "task.invalid_status");
    assertProblem(
        patch("guilherme", task, "\"1\"", "{\"status\":null}"), 400, "task.invalid_status");
    assertProblem(patch("guilherme", task, "\"1\"", "{\"title\":null}"), 400, "task.invalid_title");
    // Só datas do calendário, com ano de quatro dígitos: a forma ISO estendida, com ano com sinal,
    // é recusada, inclusive anos além da faixa de datas do PostgreSQL, que já terminaram num 500.
    for (String date :
        new String[] {
          "2027-02-30",
          "2027-3-1",
          "31/03/2027",
          "2027-03-31T10:00",
          "+1000000-01-01",
          "+100000000-01-01",
          "+999999999-12-31",
          "-2027-03-31",
          "0999-12-31"
        }) {
      assertProblem(
          patch("guilherme", task, "\"1\"", "{\"dueDate\":\"" + date + "\"}"),
          400,
          "task.invalid_due_date");
    }
    assertProblem(
        patch("guilherme", task, "\"1\"", "{\"assigneeId\":\"" + people.get("vitoria") + "\"}"),
        422,
        "task.assignee_not_eligible");
    assertProblem(
        patch("mirela", task, "\"1\"", "{\"status\":\"BLOCKED\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        patch("vitoria", task, "\"1\"", "{\"status\":\"BLOCKED\"}"),
        403,
        "authorization.permission_denied");

    assertThat(
            patch("guilherme", task, "\"1\"", "{\"assigneeId\":\"" + people.get("mirela") + "\"}")
                .statusCode())
        .isEqualTo(200);
    assertProblem(
        patch("mirela", task, "\"2\"", "{\"title\":\"Meu título\"}"),
        403,
        "authorization.permission_denied");
    HttpResponse<String> done = patch("mirela", task, "\"2\"", "{\"status\":\"DONE\"}");
    assertThat(done.statusCode()).as(done.body()).isEqualTo(200);
    assertProblem(
        patch("guilherme", task, "\"3\"", "{\"status\":\"BLOCKED\"}"),
        409,
        "task.invalid_transition");
    assertProblem(
        browsers
            .get("guilherme")
            .send(
                "PATCH",
                task,
                Map.of("Content-Type", "application/json", "If-Match", "\"3\""),
                "{\"title\":\"Sem token\"}"),
        403,
        "auth.csrf_rejected");
  }

  private HttpResponse<String> patch(String person, String path, String ifMatch, String body) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = new HashMap<>();
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    headers.put("Content-Type", "application/json");
    if (ifMatch != null) {
      headers.put("If-Match", ifMatch);
    }
    return browser.send("PATCH", path, headers, body);
  }

  private HttpResponse<String> post(String person, String path, String body) {
    BrowserSession browser = browsers.get(person);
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

  private String tasks(ProjectId target) {
    return "/app/api/v1/organizations/" + a + "/projects/" + target + "/tasks";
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
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("tasks_");
  }
}
