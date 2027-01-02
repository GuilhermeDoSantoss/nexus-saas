package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.DatabaseLink;
import com.guilhermedosantoss.nexus.testsupport.DatabaseLink.Cut;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TaskFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O que a API responde quando a conexão com o banco cai durante a confirmação de uma gravação
 * (R-19), em cada operação da API do navegador que grava.
 *
 * <p>A aplicação fala com o PostgreSQL por uma ligação que o teste corta em um ponto exato do
 * {@code COMMIT} ({@link DatabaseLink}). Nos dois cortes a aplicação vê a mesma coisa, uma conexão
 * que caiu, e em um deles a gravação existe. Por isso a resposta tem de ser a mesma nos dois, e não
 * pode afirmar que nada foi alterado. O que cada corte deixou gravado é lido por outra conexão, a
 * do superusuário, que não passa pela ligação.
 */
@IntegrationTest
class UnknownWriteOutcomeHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final DatabaseLink LINK = DatabaseLink.to(PostgresTestDatabase.shared().jdbcUrl());

  /**
   * Cada operação que grava e o que acontece quando a pessoa a repete, igual, depois de a primeira
   * ter sido gravada sem resposta.
   */
  private enum Operation {
    /** A chave de idempotência devolve a mesma organização. */
    ORGANIZATION_CREATION(201, null),
    /** A versão enviada não é mais a atual: a segunda gravação é recusada. */
    ORGANIZATION_RENAME(412, "organization.version_mismatch"),
    INVITATION_CREATION(409, "invitation.already_pending"),
    INVITATION_REVOCATION(409, "invitation.not_pending"),
    INVITATION_ACCEPTANCE(409, "invitation.not_pending"),
    /** O papel já é o pedido: responde o estado atual e nada grava. */
    MEMBER_ROLE_CHANGE(200, null),
    MEMBER_REMOVAL(409, "organization.membership_already_revoked"),
    PROJECT_EDITION(412, "project.version_mismatch"),
    PROJECT_ARCHIVING(412, "project.version_mismatch"),
    PARTICIPANT_ADDITION(204, null),
    PARTICIPANT_REMOVAL(204, null),
    TASK_EDITION(412, "task.version_mismatch"),
    TASK_MOVE(412, "task.version_mismatch"),
    /** Sem chave nem versão: repetir cria outro. É a pessoa que decide, depois de conferir. */
    PROJECT_CREATION(201, null),
    TASK_CREATION(201, null);

    private final int repeatedStatus;
    private final String repeatedCode;

    Operation(int repeatedStatus, String repeatedCode) {
      this.repeatedStatus = repeatedStatus;
      this.repeatedCode = repeatedCode;
    }

    private boolean createsAnother() {
      return this == PROJECT_CREATION || this == TASK_CREATION;
    }
  }

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private MeterRegistry meters;

  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private final String unique = UUID.randomUUID().toString();
  private TenantId a;
  private ProjectId project;
  private TaskId task;
  private String invitationId;
  private String invitationToken;
  private String organizationVersion;

  UnknownWriteOutcomeHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /** Só esta suíte passa pela ligação: ela tem o próprio contexto e o próprio pool. */
  @DynamicPropertySource
  static void theDatabaseIsReachedThroughTheLink(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", () -> LINK.jdbcUrl("nexus"));
  }

  @AfterAll
  static void closeTheLink() {
    LINK.close();
  }

  @AfterEach
  void noCutIsLeftForTheNextTest() {
    LINK.disarm();
  }

  @BeforeEach
  void anOrganizationWithEverythingThatCanBeChanged() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Dúvida");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(a, signIn("mirela"), MembershipRole.MEMBER);
    scenario.grant(a, signIn("marcos"), MembershipRole.MANAGER);
    signIn("bruno");
    project = ProjectFixture.counted(a, people.get("guilherme"), "Projeto existente");
    ProjectFixture.assign(a, project, people.get("marcos"));
    task = TaskFixture.task(a, project, people.get("guilherme"), TaskStatus.TODO, null);
    HttpResponse<String> invited =
        send("guilherme", "POST", organization("/invitations"), Map.of(), invitation("bruno"));
    assertThat(invited.statusCode()).as(invited.body()).isEqualTo(201);
    JsonNode created = JSON.readTree(invited.body());
    invitationId = created.get("id").asString();
    invitationToken = created.get("token").asString();
    organizationVersion =
        browsers.get("guilherme").get(organization("")).headers().firstValue("ETag").orElseThrow();
  }

  /**
   * A gravação que o banco nunca recebeu: a resposta diz que o resultado é desconhecido, nada ficou
   * gravado, e a mesma requisição, repetida pela pessoa, funciona como se fosse a primeira.
   */
  @ParameterizedTest
  @EnumSource(Operation.class)
  void theCommitThatNeverArrivedStoresNothingAndCanBeRepeated(Operation operation)
      throws SQLException {
    List<String> before = stored();

    LINK.cutNextWrite(Cut.BEFORE_THE_COMMIT_ARRIVES);
    HttpResponse<String> response = perform(operation);

    assertThat(LINK.cuts()).as("the link was cut: %s", response.body()).isEqualTo(1);
    assertOutcomeUnknown(response);
    assertThat(stored()).isEqualTo(before);

    HttpResponse<String> repeated = perform(operation);

    assertThat(repeated.statusCode()).as(repeated.body()).isBetween(200, 204);
    assertThat(stored()).isNotEqualTo(before);
  }

  /**
   * A gravação que o banco confirmou sem que a resposta chegasse: a resposta é a mesma, a gravação
   * existe uma única vez, com um único evento de auditoria, e a repetição não a duplica. As duas
   * criações sem chave de idempotência são a exceção declarada: o servidor não tem como saber que a
   * segunda requisição é a mesma intenção, e por isso a interface confere antes de deixar repetir.
   */
  @ParameterizedTest
  @EnumSource(Operation.class)
  void theCommitWithoutAnAnswerIsStoredOnce(Operation operation) throws SQLException {
    List<String> before = stored();

    LINK.cutNextWrite(Cut.AFTER_THE_COMMIT_IS_APPLIED);
    HttpResponse<String> response = perform(operation);

    assertThat(LINK.cuts()).as("the link was cut: %s", response.body()).isEqualTo(1);
    assertOutcomeUnknown(response);
    List<String> after = stored();
    assertThat(after).isNotEqualTo(before);
    assertThat(auditEvents(after)).isEqualTo(auditEvents(before) + 1);

    HttpResponse<String> repeated = perform(operation);

    assertThat(repeated.statusCode()).as(repeated.body()).isEqualTo(operation.repeatedStatus);
    if (operation.repeatedCode != null) {
      assertThat(ProblemDocument.of(repeated).code()).isEqualTo(operation.repeatedCode);
    }
    if (operation.createsAnother()) {
      assertThat(auditEvents(stored())).isEqualTo(auditEvents(after) + 1);
    } else {
      assertThat(stored()).isEqualTo(after);
    }
  }

  /**
   * A compra guarda o pagamento antes de falar com o provedor. O {@code COMMIT} que não chegou não
   * guardou nada, e a cobrança não foi pedida: a repetição é a primeira compra.
   */
  @ParameterizedTest
  @CsvSource({"PIX, 201, AWAITING_PAYMENT", "CREDIT_CARD, 202, PROCESSING"})
  void aPurchaseThatWasNotStoredIsNotChargedAndCanBeRepeated(
      String method, int status, String charged) throws SQLException {
    long before = chargesRequested();

    LINK.cutNextWrite(Cut.BEFORE_THE_COMMIT_ARRIVES);
    HttpResponse<String> response = buy(method, "compra-");

    assertThat(LINK.cuts()).isEqualTo(1);
    assertOutcomeUnknown(response);
    assertThat(PaymentFixture.of(a)).isEmpty();
    assertThat(chargesRequested()).isEqualTo(before);

    HttpResponse<String> repeated = buy(method, "compra-");

    assertThat(repeated.statusCode()).as(repeated.body()).isEqualTo(status);
    assertThat(PaymentFixture.of(a)).containsExactly(method + " " + charged + " 4990 1");
    assertThat(PaymentFixture.audited(a)).hasSize(1);
    assertThat(chargesRequested()).isEqualTo(before + 1);
  }

  /**
   * O pagamento guardado sem resposta também não é cobrado, nem agora nem na repetição: quem repete
   * não sabe se a cobrança chegou a ser pedida, e na dúvida ninguém cobra. O preço é a organização
   * ficar sem comprar por outro meio enquanto ele estiver aberto. Um Pix se encerra sozinho depois
   * do prazo; um cartão espera uma pessoa, porque o tempo não prova que ele não foi cobrado.
   */
  @ParameterizedTest
  @CsvSource({"PIX, CREDIT_CARD", "CREDIT_CARD, PIX"})
  void aPurchaseStoredWithoutAnAnswerIsNeverCharged(String method, String another)
      throws SQLException {
    long before = chargesRequested();

    LINK.cutNextWrite(Cut.AFTER_THE_COMMIT_IS_APPLIED);
    HttpResponse<String> response = buy(method, "compra-");

    assertThat(LINK.cuts()).isEqualTo(1);
    assertOutcomeUnknown(response);
    assertThat(PaymentFixture.of(a)).containsExactly(method + " CREATED 4990 0");

    HttpResponse<String> repeated = buy(method, "compra-");
    HttpResponse<String> byAnotherMethod = buy(another, "outra-compra-");

    assertThat(repeated.statusCode()).as(repeated.body()).isEqualTo(202);
    assertThat(byAnotherMethod.statusCode()).isEqualTo(409);
    assertThat(ProblemDocument.of(byAnotherMethod).code()).isEqualTo("payment.in_progress");
    assertThat(PaymentFixture.of(a)).containsExactly(method + " CREATED 4990 0");
    assertThat(PaymentFixture.audited(a)).hasSize(1);
    assertThat(chargesRequested()).isEqualTo(before);
  }

  /**
   * A segunda gravação da compra, com a cobrança já pedida: a resposta continua sendo a própria
   * dela, que não promete que nada aconteceu, e repetir mostra o mesmo pagamento sem cobrar de
   * novo.
   */
  @ParameterizedTest
  @EnumSource(
      value = Cut.class,
      names = {"BEFORE_THE_COMMIT_ARRIVES", "AFTER_THE_COMMIT_IS_APPLIED"})
  void aChargeWhoseResultMayNotHaveBeenStoredIsNotRepeated(Cut cut) throws SQLException {
    long before = chargesRequested();

    LINK.cutWriteAfter(1, cut);
    HttpResponse<String> response = buy("PIX", "compra-");

    assertThat(LINK.cuts()).isEqualTo(1);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).isEqualTo(503);
    assertThat(problem.code()).isEqualTo("payment.result_not_stored");
    List<String> payments = PaymentFixture.of(a);
    assertThat(payments)
        .containsExactly(
            cut == Cut.AFTER_THE_COMMIT_IS_APPLIED
                ? "PIX AWAITING_PAYMENT 4990 1"
                : "PIX CREATED 4990 0");

    HttpResponse<String> repeated = buy("PIX", "compra-");

    assertThat(repeated.statusCode())
        .as(repeated.body())
        .isEqualTo(cut == Cut.AFTER_THE_COMMIT_IS_APPLIED ? 201 : 202);
    assertThat(PaymentFixture.of(a)).isEqualTo(payments);
    assertThat(chargesRequested()).as("asked once, by the first request").isEqualTo(before + 1);
  }

  /**
   * O login registra a identidade fora do executor de transações, e cada comando se confirma
   * sozinho. Perdida a resposta de qualquer um deles, a orientação é entrar de novo, e entrar de
   * novo funciona: a identidade é a mesma e continua sendo uma só.
   */
  @ParameterizedTest
  @ValueSource(strings = {"insert into public.identities", "record_display_name"})
  void aLoginWhoseRegistrationHasNoAnswerCanSimplyBeRepeated(String statement) throws SQLException {
    String newcomer = "novata-" + unique;
    BrowserSession browser = new BrowserSession(port);

    LINK.loseTheAnswerTo(statement);
    HttpResponse<String> response = browser.signIn(identityProvider, newcomer, "Novata");

    assertThat(LINK.cuts()).isEqualTo(1);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).isEqualTo(503);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(401);
    List<String> registered = identitiesOf(newcomer);
    assertThat(registered).as("the statement was applied").hasSize(1);

    assertThat(browser.signIn(identityProvider, newcomer, "Novata").statusCode()).isEqualTo(302);

    assertThat(browser.get(BrowserSession.SESSION_PATH).body()).contains(registered.getFirst());
    assertThat(identitiesOf(newcomer)).isEqualTo(registered);
  }

  /**
   * A conexão que cai enquanto o trabalho ainda roda não deixa dúvida: sem {@code COMMIT} enviado,
   * o PostgreSQL desfaz tudo. Esta resposta continua dizendo que se pode tentar de novo.
   */
  @Test
  void aConnectionLostBeforeTheCommitIsStillACleanRefusal() throws SQLException {
    List<String> before = stored();

    LINK.cutTheStatementWith("update public.tasks");
    HttpResponse<String> response = perform(Operation.TASK_EDITION);

    assertThat(LINK.cuts()).isEqualTo(1);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).isEqualTo(503);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(stored()).isEqualTo(before);
  }

  // ---------------------------------------------------------------------------------- operações

  private HttpResponse<String> perform(Operation operation) {
    Map<String, String> firstVersion = Map.of("If-Match", "\"0\"");
    String tasks = organization("/projects/" + project + "/tasks");
    return switch (operation) {
      case ORGANIZATION_CREATION ->
          send(
              "guilherme",
              "POST",
              "/app/api/v1/organizations",
              Map.of("Idempotency-Key", "criacao-" + unique),
              "{\"name\":\"Criada na dúvida\",\"slug\":\"d-" + unique.substring(0, 13) + "\"}");
      case ORGANIZATION_RENAME ->
          send(
              "guilherme",
              "PATCH",
              organization(""),
              Map.of("If-Match", organizationVersion),
              "{\"name\":\"Outro nome\"}");
      case INVITATION_CREATION ->
          send("guilherme", "POST", organization("/invitations"), Map.of(), invitation("carla"));
      case INVITATION_REVOCATION ->
          send("guilherme", "DELETE", organization("/invitations/" + invitationId), Map.of(), null);
      case INVITATION_ACCEPTANCE ->
          send(
              "bruno",
              "POST",
              "/app/api/v1/invitations/accept",
              Map.of(),
              "{\"token\":\"" + invitationToken + "\"}");
      case MEMBER_ROLE_CHANGE ->
          send("guilherme", "PATCH", member(), Map.of(), "{\"role\":\"VIEWER\"}");
      case MEMBER_REMOVAL -> send("guilherme", "DELETE", member(), Map.of(), null);
      case PROJECT_CREATION ->
          send("guilherme", "POST", organization("/projects"), Map.of(), "{\"name\":\"Novo\"}");
      case PROJECT_EDITION ->
          send("guilherme", "PATCH", project(), firstVersion, "{\"name\":\"Editado\"}");
      case PROJECT_ARCHIVING -> send("guilherme", "DELETE", project(), firstVersion, null);
      case PARTICIPANT_ADDITION -> send("guilherme", "PUT", participant("mirela"), Map.of(), null);
      case PARTICIPANT_REMOVAL ->
          send("guilherme", "DELETE", participant("marcos"), Map.of(), null);
      case TASK_CREATION -> send("guilherme", "POST", tasks, Map.of(), "{\"title\":\"Nova\"}");
      case TASK_EDITION ->
          send("guilherme", "PATCH", tasks + "/" + task, firstVersion, "{\"title\":\"Editada\"}");
      case TASK_MOVE ->
          send(
              "guilherme",
              "PATCH",
              tasks + "/" + task,
              firstVersion,
              "{\"status\":\"IN_PROGRESS\"}");
    };
  }

  private HttpResponse<String> buy(String method, String key) {
    return send(
        "guilherme",
        "POST",
        organization("/payments"),
        Map.of("Idempotency-Key", key + unique),
        SyntheticPayer.purchase(method));
  }

  /** Quantas cobranças foram pedidas ao provedor por esta aplicação, seja qual for a resposta. */
  private long chargesRequested() {
    return meters
        .find("nexus.payments.provider.requests")
        .tag("operation", "request_charge")
        .timers()
        .stream()
        .mapToLong(Timer::count)
        .sum();
  }

  private static List<String> identitiesOf(String subject) throws SQLException {
    return PaymentFixture.texts("select id from public.identities where subject = ?", subject);
  }

  private String organization(String path) {
    return "/app/api/v1/organizations/" + a + path;
  }

  private String project() {
    return organization("/projects/" + project);
  }

  private String member() {
    return organization("/members/" + people.get("mirela"));
  }

  private String participant(String person) {
    return project() + "/members/" + people.get(person);
  }

  private String invitation(String person) {
    return "{\"email\":\"" + email(person) + "\",\"role\":\"MEMBER\"}";
  }

  private String email(String person) {
    return person + "-" + unique.substring(0, 13) + "@example.com";
  }

  private HttpResponse<String> send(
      String person, String method, String path, Map<String, String> headers, String body) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> all = new HashMap<>(headers);
    all.put(BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    return browser.send(method, path, all, body);
  }

  private IdentityId signIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(
            browser
                .signInWithEmail(identityProvider, label + "-" + unique, email(label), true)
                .statusCode())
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

  // ---------------------------------------------------------------------------------- resultado

  private static void assertOutcomeUnknown(HttpResponse<String> response) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(500);
    assertThat(problem.code()).as(response.body()).isEqualTo("platform.outcome_unknown");
    assertThat(problem.type()).isEqualTo("/problems/outcome-unknown");
  }

  /**
   * O que as operações da enumeração gravam, linha por linha, para uma gravação a mais, ou a menos,
   * aparecer em qualquer uma delas. Os pagamentos têm a própria leitura.
   */
  private List<String> stored() throws SQLException {
    return PaymentFixture.texts(
        """
        with mine as (
          select id from public.tenants
           where id = ?::uuid
              or slug = ?
        )
        select concat_ws(' ', 'tenant', name, version) from public.tenants
          where id in (select id from mine)
        union all
        select concat_ws(' ', 'request', idempotency_key) from public.provisioning_requests
          where organization_id in (select id from mine)
        union all
        select concat_ws(' ', 'subscription', plan_code, status) from public.subscriptions
          where tenant_id in (select id from mine)
        union all
        select concat_ws(' ', 'membership', identity_id, role, status) from public.memberships
          where tenant_id in (select id from mine)
        union all
        select concat_ws(' ', 'invitation', id, status) from public.invitations
          where tenant_id in (select id from mine)
        union all
        select concat_ws(' ', 'project', id, name, status, version) from public.projects
          where tenant_id in (select id from mine)
        union all
        select concat_ws(' ', 'participant', project_id, identity_id) from public.project_members
          where tenant_id in (select id from mine)
        union all
        select concat_ws(' ', 'task', id, title, status, version, assignee_identity_id)
          from public.tasks
          where tenant_id in (select id from mine)
        union all
        select concat_ws(' ', 'usage', active_projects) from public.usage
          where tenant_id in (select id from mine)
        union all
        select concat_ws(' ', 'audit', action, id) from public.audit_events
          where tenant_id in (select id from mine)
        order by 1
        """,
        a.toString(),
        "d-" + unique.substring(0, 13));
  }

  private static long auditEvents(List<String> stored) {
    return stored.stream().filter(line -> line.startsWith("audit ")).count();
  }
}
