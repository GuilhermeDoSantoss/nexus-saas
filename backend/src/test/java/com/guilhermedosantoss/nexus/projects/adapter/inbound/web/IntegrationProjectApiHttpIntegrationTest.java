package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRoute;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRouteCatalog;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ServicePrincipalLinkRunbook;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * As leituras de projetos e tarefas da API de integração ({@code API-07}), de ponta a ponta por
 * HTTP, com o catálogo de rotas de produção: bearer token validado pelo resource server, scope
 * exigido por rota, organização resolvida pelo vínculo do service principal no PostgreSQL,
 * transação só de leitura sob Row-Level Security.
 *
 * <p>Duas organizações, A e B, cada uma com projetos e tarefas; o cliente está vinculado a A. Toda
 * recusa tem um controle positivo: a mesma requisição com o token, o scope ou a organização certos
 * dá certo.
 */
@IntegrationTest
class IntegrationProjectApiHttpIntegrationTest {

  private static final String PROJECTS = "/api/v1/organizations/%s/projects";
  private static final Pattern IDS = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");
  private static final Pattern NEXT = Pattern.compile("\"nextCursor\":\"([^\"]+)\"");

  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mappings;

  private TenantId a;
  private TenantId b;
  private ProjectId older;
  private ProjectId newer;
  private ProjectId archived;
  private ProjectId ofB;
  private UUID todo;
  private UUID done;
  private UUID taskOfB;
  private String subject;

  IntegrationProjectApiHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @BeforeEach
  void twoOrganizationsWithProjectsAndTasksAndAClientLinkedToA() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Leitura M2M A");
    b = scenario.organization("Leitura M2M B");
    IdentityId ownerOfA = person();
    IdentityId ownerOfB = person();
    scenario.grant(a, ownerOfA, MembershipRole.OWNER);
    scenario.grant(b, ownerOfB, MembershipRole.OWNER);

    Instant base = Instant.parse("2026-12-20T10:00:00Z");
    older = ProjectFixture.project(a, ownerOfA, "Projeto antigo", base);
    newer = ProjectFixture.project(a, ownerOfA, "Projeto novo", base.plusSeconds(60));
    archived = ProjectFixture.project(a, ownerOfA, "Projeto arquivado", base.plusSeconds(120));
    ProjectFixture.archive(a, archived);
    ofB = ProjectFixture.project(b, ownerOfB, "Projeto de B", base.plusSeconds(180));

    todo = task(a, older, ownerOfA, "TODO");
    done = task(a, older, ownerOfA, "DONE");
    taskOfB = task(b, ofB, ownerOfB, "TODO");

    subject = "service-account-" + UUID.randomUUID();
    ServicePrincipalLinkRunbook.run("link", link(a));
  }

  /** Toda rota de produção é atendida com uma organização resolvida pelo vínculo. */
  @Test
  void everyProductionRouteResolvesItsOrganizationThroughTheLink() {
    List<String> defects = new ArrayList<>();
    for (IntegrationRoute route : IntegrationRouteCatalog.production().routes()) {
      HandlerMethod handler = handlerOf(route);
      if (handler == null) {
        defects.add(route + ": no handler");
      } else if (Arrays.stream(handler.getMethod().getParameterTypes())
          .noneMatch(IntegrationAccess.class::equals)) {
        defects.add(route + ": handler without IntegrationAccess");
      }
    }
    assertThat(defects).isEmpty();
  }

  @Test
  void listsEveryProjectOfTheLinkedOrganizationNewestFirstPageByPage() {
    String token = token("projects:read");

    HttpResponse<String> first = get(projects(a) + "?limit=2", token);
    assertThat(first.statusCode()).isEqualTo(200);
    assertThat(ids(first.body())).containsExactly(archived.toString(), newer.toString());
    String cursor = next(first.body());

    HttpResponse<String> second = get(projects(a) + "?limit=2&cursor=" + cursor, token);
    assertThat(second.statusCode()).isEqualTo(200);
    assertThat(ids(second.body())).containsExactly(older.toString());
    assertThat(second.body()).contains("\"nextCursor\":null");
    assertThat(first.body() + second.body()).doesNotContain(ofB.toString(), "@");
  }

  @Test
  void readsAProjectOfItsOrganizationAndNoneOfAnother() {
    String token = token("projects:read");

    HttpResponse<String> own = get(projects(a) + "/" + newer, token);
    assertThat(own.statusCode()).isEqualTo(200);
    assertThat(own.body()).contains("\"name\":\"Projeto novo\"", "\"status\":\"ACTIVE\"");
    assertThat(own.headers().firstValue("ETag")).isEmpty();

    assertProblem(get(projects(a) + "/" + ofB, token), 404, "project.not_found");
    assertProblem(get(projects(a) + "/" + UUID.randomUUID(), token), 404, "project.not_found");
    assertProblem(get(projects(a) + "/not-a-uuid", token), 404, "project.not_found");
  }

  @Test
  void listsFiltersAndReadsTasksOfAProject() {
    String token = token("tasks:read");
    String tasks = projects(a) + "/" + older + "/tasks";

    HttpResponse<String> all = get(tasks, token);
    assertThat(all.statusCode()).isEqualTo(200);
    assertThat(ids(all.body())).containsExactlyInAnyOrder(todo.toString(), done.toString());

    assertThat(ids(get(tasks + "?status=DONE", token).body())).containsExactly(done.toString());
    assertProblem(get(tasks + "?status=done", token), 400, "task.invalid_filter");

    HttpResponse<String> one = get(tasks + "/" + todo, token);
    assertThat(one.statusCode()).isEqualTo(200);
    assertThat(one.body()).contains("\"status\":\"TODO\"");

    // Uma tarefa de outro projeto da mesma organização, e as tarefas do projeto de B.
    assertProblem(get(projects(a) + "/" + newer + "/tasks/" + todo, token), 404, "task.not_found");
    assertProblem(get(projects(a) + "/" + ofB + "/tasks", token), 404, "project.not_found");
    assertProblem(
        get(projects(a) + "/" + ofB + "/tasks/" + taskOfB, token), 404, "project.not_found");
  }

  @Test
  void archivedProjectsKeepTheirTasksReadable() {
    assertThat(get(projects(a) + "/" + archived + "/tasks", token("tasks:read")).statusCode())
        .isEqualTo(200);
  }

  /** Cada rota precisa do próprio scope; um token com os dois lê as duas coisas. */
  @Test
  void eachRouteRequiresItsScope() {
    String projectsOnly = token("projects:read");
    String tasksOnly = token("tasks:read");
    String both = token("projects:read tasks:read");
    String tasks = projects(a) + "/" + older + "/tasks";

    assertProblem(get(tasks, projectsOnly), 403, "auth.access_denied");
    assertProblem(get(tasks + "/" + todo, projectsOnly), 403, "auth.access_denied");
    assertProblem(get(projects(a), tasksOnly), 403, "auth.access_denied");
    assertProblem(get(projects(a) + "/" + older, tasksOnly), 403, "auth.access_denied");

    assertThat(get(tasks, both).statusCode()).isEqualTo(200);
    assertThat(get(projects(a), both).statusCode()).isEqualTo(200);
  }

  /** Não existe escrita: qualquer outro método é negado por padrão, e nada muda. */
  @Test
  void writesAreDeniedOnEveryRouteAndChangeNothing() throws SQLException {
    String both = token("projects:read tasks:read");
    long versionBefore = ProjectFixture.version(a, older);
    List<String> paths =
        List.of(
            projects(a),
            projects(a) + "/" + older,
            projects(a) + "/" + older + "/tasks",
            projects(a) + "/" + older + "/tasks/" + todo);
    for (String path : paths) {
      for (String method : List.of("POST", "PUT", "PATCH", "DELETE")) {
        HttpResponse<String> response =
            http.exchange(
                method,
                path,
                Map.of("Authorization", "Bearer " + both, "Content-Type", "application/json"),
                "{\"name\":\"Alterado\",\"title\":\"Alterada\"}");
        assertProblem(response, 403, "auth.access_denied");
      }
    }
    assertThat(ProjectFixture.version(a, older)).isEqualTo(versionBefore);
    assertThat(ProjectFixture.stored(a, older)).doesNotContain("Alterado");
  }

  @Test
  void theLinkDecidesTheOrganizationAtEveryRequest() throws SQLException {
    String token = token("projects:read tasks:read");

    assertProblem(get(projects(b), token), 404, "tenant.not_found");
    assertProblem(get(projects(b) + "/" + ofB, token), 404, "tenant.not_found");
    assertProblem(get(projects(b) + "/" + ofB + "/tasks", token), 404, "tenant.not_found");

    ServicePrincipalLinkRunbook.run("revoke", link(a));
    assertProblem(get(projects(a), token), 404, "tenant.not_found");

    ServicePrincipalLinkRunbook.run("relink", link(a));
    assertThat(get(projects(a), token).statusCode()).isEqualTo(200);

    TenantAccessScenario.suspend(a);
    assertProblem(get(projects(a), token), 403, "tenant.suspended");
    assertProblem(get(projects(a) + "/" + older + "/tasks", token), 403, "tenant.suspended");
  }

  /**
   * Um token que afirma ser de B não recebe nada de B; um principal sem vínculo, com uma claim, não
   * recebe nada.
   */
  @Test
  void noClaimOfTheTokenNamesTheOrganization() {
    String claimsB =
        identityProvider.tokenForServicePrincipal(
            subject, "projects:read", Map.of("tenant_id", b.toString()));
    String unlinked =
        identityProvider.tokenForServicePrincipal(
            "service-account-" + UUID.randomUUID(),
            "projects:read",
            Map.of("tenant_id", a.toString()));

    assertProblem(get(projects(b), claimsB), 404, "tenant.not_found");
    assertProblem(get(projects(a), unlinked), 404, "tenant.not_found");
  }

  @Test
  void invalidPagesAndCursorsAreRefused() {
    String both = token("projects:read tasks:read");
    String tasks = projects(a) + "/" + older + "/tasks";
    String projectCursor = next(get(projects(a) + "?limit=1", both).body());

    assertProblem(get(projects(a) + "?limit=0", both), 400, "request.validation_failed");
    assertProblem(get(projects(a) + "?limit=101", both), 400, "request.validation_failed");
    assertProblem(get(projects(a) + "?cursor=forged", both), 400, "project.invalid_cursor");
    assertProblem(get(tasks + "?cursor=" + projectCursor, both), 400, "task.invalid_cursor");
  }

  @Test
  void withoutAValidTokenNothingIsRead() {
    assertProblem(http.get(projects(a)), 401, "auth.authentication_required");
    assertProblem(
        get(projects(a), identityProvider.expiredTokenWithScope("projects:read")),
        401,
        "auth.invalid_token");
  }

  private HandlerMethod handlerOf(IntegrationRoute route) {
    for (Map.Entry<RequestMappingInfo, HandlerMethod> entry :
        mappings.getHandlerMethods().entrySet()) {
      RequestMappingInfo info = entry.getKey();
      boolean samePath = info.getPatternValues().contains(route.pathPattern());
      boolean sameMethod =
          info.getMethodsCondition().getMethods().stream()
              .anyMatch(method -> method.name().equals(route.method().name()));
      if (samePath && sameMethod) {
        return entry.getValue();
      }
    }
    return null;
  }

  private static IdentityId person() throws SQLException {
    UUID id = UUID.randomUUID();
    execute(
        "insert into public.identities (id, issuer, subject) values (?::uuid, ?, ?)",
        id,
        "https://id.example.test/realms/nexus",
        "m2m-reader-" + id);
    return new IdentityId(id);
  }

  private static UUID task(TenantId tenant, ProjectId project, IdentityId creator, String status)
      throws SQLException {
    UUID id = UUID.randomUUID();
    execute(
        "insert into public.tasks (tenant_id, id, project_id, title, status, created_by)"
            + " values (?::uuid, ?::uuid, ?::uuid, ?, ?, ?::uuid)",
        tenant.value(),
        id,
        project.value(),
        "Tarefa " + status,
        status,
        creator.value());
    return id;
  }

  private static void execute(String sql, Object... values) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setString(index + 1, values[index].toString());
      }
      statement.executeUpdate();
    }
  }

  private HttpResponse<String> get(String path, String token) {
    return http.getWithBearerToken(path, token);
  }

  private String token(String scope) {
    return identityProvider.tokenForServicePrincipal(subject, scope, Map.of());
  }

  private Map<String, Object> link(TenantId tenant) {
    return Map.of(
        "tenant_id", tenant.value(), "issuer", TestIdentityProvider.ISSUER, "subject", subject);
  }

  private static String projects(TenantId tenant) {
    return PROJECTS.formatted(tenant);
  }

  // Só os identificadores dos itens: o id do projeto repetido dentro de cada tarefa não é uma chave
  // "id".
  private static List<String> ids(String body) {
    List<String> found = new ArrayList<>();
    Matcher matcher = IDS.matcher(body);
    while (matcher.find()) {
      found.add(matcher.group(1));
    }
    return found;
  }

  private static String next(String body) {
    Matcher matcher = NEXT.matcher(body);
    assertThat(matcher.find()).as("a next cursor in " + body).isTrue();
    return matcher.group(1);
  }

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
  }
}
