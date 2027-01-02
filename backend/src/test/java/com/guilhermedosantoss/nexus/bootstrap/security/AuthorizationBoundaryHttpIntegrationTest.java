package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.adapter.inbound.web.AuditAPI;
import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Action;
import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Caller;
import com.guilhermedosantoss.nexus.bootstrap.security.AuthorizationBoundaryExpectations.Outcome;
import com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web.EntitlementAPI;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.InvitationAPI;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.MemberAPI;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.OrganizationAPI;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.inbound.web.PaymentAPI;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.OrganizationSummaryAPI;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.ProjectAPI;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.TaskAPI;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ServicePrincipalLinkRunbook;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.json.JsonMapper;

/**
 * A fronteira de autorização de toda a API do navegador, por HTTP, contra a aplicação real, o
 * PostgreSQL e o provedor de identidade de testes ({@code ACC-05}: escalada de privilégio,
 * IDOR/BOLA, acesso horizontal e vertical).
 *
 * <p><b>A matriz.</b> Toda rota do produto é chamada por todo tipo de chamador: os cinco papéis da
 * organização A; um membro só de B; um ADMIN de A revogado; o OWNER de uma organização suspensa;
 * ninguém; e três service principals (vinculado a A, sem vínculo, vinculado sem o scope). Cada uma
 * das 384 células é um teste próprio, com o nome da resposta esperada, que vem de {@link
 * AuthorizationBoundaryExpectations}, escrita à mão a partir das decisões aprovadas. Toda escrita
 * age em um alvo novo, então uma célula nunca depende de outra; toda célula recusada lê o estado
 * persistido do alvo antes e depois e exige que não tenha mudado.
 *
 * <p><b>Os cenários.</b> As tentativas de escalada e de acesso a objetos que a matriz não expressa:
 * um ADMIN que promove alguém a OWNER ou age sobre um OWNER, um papel que se promove, o último
 * OWNER que sai, e identificadores da organização B usados pelas rotas da organização A.
 *
 * <p>Os dados de teste só existem aqui: organizações, memberships e vínculos são criados pelos
 * repositórios e pelo runbook do operador, como nas outras suítes; nenhum código de produção sabe
 * deles.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthorizationBoundaryHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final List<Caller> ROLES_OF_A =
      List.of(Caller.OWNER, Caller.ADMIN, Caller.MANAGER, Caller.MEMBER, Caller.VIEWER);

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private CreateInvitationUseCase createInvitation;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private TenantId suspended;

  private IdentityId memberOfSuspended;
  private UUID invitationOfSuspended;
  private UUID invitationOfB;
  private final Map<Caller, BrowserSession> browsers = new EnumMap<>(Caller.class);
  private final Map<Caller, AuthenticatedIdentity> people = new EnumMap<>(Caller.class);
  private final Map<Caller, String> tokens = new EnumMap<>(Caller.class);
  private final Map<TenantId, AuthenticatedIdentity> owners = new HashMap<>();

  AuthorizationBoundaryHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /**
   * A organização A com um membro com sessão em cada papel, a organização B com um membro, um ADMIN
   * de A revogado, uma organização suspensa cujo OWNER tem sessão (com um membro e um convite
   * pendente criados antes da suspensão), e três tokens de service principal.
   */
  @BeforeAll
  void everyKindOfCaller() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Limites A");
    // A cria projetos (PRJ-01), então precisa do que o provisionamento dá a toda organização: a
    // base FREE e o contador de consumo. Três papéis criam um projeto cada: bem dentro de 5.
    startFreePlan.execute(new TenantContext(a, new IdentityId(UUID.randomUUID())));
    b = scenario.organization("Limites B");
    suspended = scenario.organization("Limites S");
    for (Caller role : ROLES_OF_A) {
      join(a, role, MembershipRole.valueOf(role.name()));
    }
    owners.put(a, people.get(Caller.OWNER));
    join(b, Caller.OUTSIDER, MembershipRole.OWNER);
    owners.put(b, people.get(Caller.OUTSIDER));
    invitationOfB = invite(b, MembershipRole.MEMBER);
    join(a, Caller.REVOKED, MembershipRole.ADMIN);
    TenantAccessScenario.revoke(a, people.get(Caller.REVOKED).identityId());
    join(suspended, Caller.SUSPENDED, MembershipRole.OWNER);
    owners.put(suspended, people.get(Caller.SUSPENDED));
    memberOfSuspended = viewer(suspended);
    invitationOfSuspended = invite(suspended, MembershipRole.MEMBER);
    // Suspensa pelo próprio procedimento do operador (ORG-04, GOV-35), como em produção: um
    // operador registrado com o seu próprio login; estado, histórico e auditoria em uma transação.
    // A suíte então prova que toda rota recusa a organização.
    PlatformOperators.register().suspend(suspended.value(), "TERMS_VIOLATION", "OPS-ACC05-0001");
    browsers.put(Caller.ANONYMOUS, new BrowserSession(port));

    String linked = "acc05-linked-" + UUID.randomUUID();
    ServicePrincipalLinkRunbook.run(
        "link",
        Map.of("tenant_id", a.value(), "issuer", TestIdentityProvider.ISSUER, "subject", linked));
    tokens.put(
        Caller.SERVICE_PRINCIPAL_LINKED,
        identityProvider.tokenForServicePrincipal(linked, "projects:read", Map.of()));
    tokens.put(
        Caller.SERVICE_PRINCIPAL_UNLINKED,
        identityProvider.tokenForServicePrincipal(
            "acc05-unlinked-" + UUID.randomUUID(), "projects:read", Map.of()));
    tokens.put(
        Caller.SERVICE_PRINCIPAL_WITHOUT_SCOPE,
        identityProvider.tokenForServicePrincipal(linked, "", Map.of()));
  }

  // -------------------------------------------------------------------------------------- a matriz

  /** Um teste por rota e chamador. */
  @TestFactory
  Stream<DynamicTest> everyRouteAnswersEveryCallerAsTheApprovedMatrixSays() {
    return Arrays.stream(Action.values())
        .flatMap(action ->
            Arrays.stream(Caller.values())
                .map(caller -> {
                  Outcome expected = AuthorizationBoundaryExpectations.expected(action, caller);
                  return DynamicTest.dynamicTest(
                      action + " × " + caller + " → " + expected.label(),
                      () -> check(action, caller, expected));
                }));
  }

  private void check(Action action, Caller caller, Outcome expected) throws Exception {
    TenantId tenant = caller == Caller.SUSPENDED ? suspended : a;
    Request request = prepare(action, caller, tenant);
    String before = request.state().read();

    HttpResponse<String> response = send(caller, request);

    String description = action.route() + " by " + caller + ": " + response.body();
    assertThat(response.statusCode()).as(description).isEqualTo(expected.status());
    if (expected.code() != null) {
      assertThat(ProblemDocument.of(response).code()).as(description).isEqualTo(expected.code());
    }
    if (expected.succeeds()) {
      request.afterSuccess().check(caller, response.body());
    } else {
      assertThat(request.state().read()).as("nothing changed: " + description).isEqualTo(before);
    }
  }

  /**
   * A requisição de uma célula, com um alvo novo quando a ação escreve, uma leitura do estado
   * persistido do alvo, e o que um sucesso também precisa mostrar (nenhum dado de outra
   * organização).
   */
  private Request prepare(Action action, Caller caller, TenantId tenant) throws SQLException {
    return switch (action) {
      case SESSION_READ -> Request.read(BrowserSession.SESSION_PATH);
      case ORGANIZATION_LIST ->
          Request.read(OrganizationAPI.PATH)
              .whenSucceeded((who, body) ->
                  assertThat(body.contains(a.toString()))
                      .as("A is listed only for its members")
                      .isEqualTo(ROLES_OF_A.contains(who)));
      case ORGANIZATION_CREATE -> {
        String slug = "acc05-" + UUID.randomUUID().toString().substring(0, 13);
        yield new Request(
            "POST",
            OrganizationAPI.PATH,
            Map.of("Idempotency-Key", UUID.randomUUID().toString()),
            "{\"name\":\"Limites nova\",\"slug\":\"" + slug + "\"}",
            () -> text("select count(*)::text from public.tenants where slug = ?", slug),
            Request.NO_CHECK);
      }
      case ORGANIZATION_READ -> Request.read(organization(tenant));
      case ORGANIZATION_UPDATE ->
          new Request(
              "PATCH",
              organization(tenant),
              // A etiqueta da representação de quem chama, como o GET dele responderia: a versão e
              // o papel (API-04). Quem não tem papel envia a etiqueta do OWNER; é recusado antes de
              // qualquer precondição ser avaliada.
              Map.of(
                  "If-Match",
                  "\""
                      + text(
                          "select version::text from public.tenants where id = ?", tenant.value())
                      + "."
                      + (EnumSet.of(
                                  Caller.OWNER,
                                  Caller.ADMIN,
                                  Caller.MANAGER,
                                  Caller.MEMBER,
                                  Caller.VIEWER)
                              .contains(caller)
                          ? caller.name().toLowerCase(Locale.ROOT)
                          : "owner")
                      + "\""),
              "{\"name\":\"Limites " + UUID.randomUUID().toString().substring(0, 8) + "\"}",
              () ->
                  text(
                      "select name || ' ' || version from public.tenants where id = ?",
                      tenant.value()),
              Request.NO_CHECK);
      case MEMBER_LIST ->
          Request.read(path(MemberAPI.MEMBERS_PATH, tenant)).whenSucceeded(this::nothingOfB);
      case COLLABORATOR_LIST ->
          Request.read(path(MemberAPI.COLLABORATORS_PATH, tenant)).whenSucceeded(this::nothingOfB);
      case MEMBER_CHANGE_ROLE -> {
        IdentityId target = tenant.equals(suspended) ? memberOfSuspended : viewer(tenant);
        yield new Request(
            "PATCH",
            member(tenant, target),
            Map.of(),
            "{\"role\":\"MEMBER\"}",
            () -> membershipState(tenant, target),
            Request.NO_CHECK);
      }
      case MEMBER_REMOVE -> {
        IdentityId target = tenant.equals(suspended) ? memberOfSuspended : viewer(tenant);
        yield new Request(
            "DELETE",
            member(tenant, target),
            Map.of(),
            null,
            () -> membershipState(tenant, target),
            Request.NO_CHECK);
      }
      case INVITATION_CREATE -> {
        String email = "acc05-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        yield new Request(
            "POST",
            path(InvitationAPI.INVITATIONS_PATH, tenant),
            Map.of(),
            "{\"email\":\"" + email + "\",\"role\":\"MEMBER\"}",
            () ->
                text(
                    "select count(*)::text from public.invitations where tenant_id = ? and email = ?",
                    tenant.value(),
                    email),
            Request.NO_CHECK);
      }
      case PROJECT_CREATE -> {
        String name = "ACC-05 " + UUID.randomUUID().toString().substring(0, 8);
        yield new Request(
            "POST",
            path(ProjectAPI.PROJECTS_PATH, tenant),
            Map.of(),
            "{\"name\":\"" + name + "\"}",
            () ->
                text(
                    "select count(*)::text from public.projects where tenant_id = ? and name = ?",
                    tenant.value(),
                    name),
            Request.NO_CHECK);
      }
      case PROJECT_LIST -> Request.read(path(ProjectAPI.PROJECTS_PATH, tenant));
      case PROJECT_READ ->
          Request.read(
              path(ProjectAPI.PROJECT_PATH, tenant)
                  .replace("{projectId}", unassignedProject(tenant).toString()));
      case PROJECT_UPDATE -> {
        ProjectId target = unassignedProject(tenant);
        yield new Request(
            "PATCH",
            path(ProjectAPI.PROJECT_PATH, tenant).replace("{projectId}", target.toString()),
            Map.of("If-Match", "\"0\""),
            "{\"name\":\"Limites " + UUID.randomUUID().toString().substring(0, 8) + "\"}",
            () ->
                text(
                    "select name || ' ' || version from public.projects where id = ?",
                    target.value()),
            Request.NO_CHECK);
      }
      case PROJECT_ARCHIVE -> {
        // Um projeto que ocupa a sua vaga, como uma criação real o deixa, para uma liberação ter o
        // que devolver; sem participantes, como nas outras células de projeto. A organização
        // suspensa não tem contador e é recusada antes de qualquer comando, então o alvo dela não
        // precisa ocupar uma vaga.
        ProjectId target =
            tenant.equals(suspended)
                ? unassignedProject(tenant)
                : ProjectFixture.counted(
                    tenant, owners.get(tenant).identityId(), "Limites arquivo");
        yield new Request(
            "DELETE",
            path(ProjectAPI.PROJECT_PATH, tenant).replace("{projectId}", target.toString()),
            Map.of("If-Match", "\"0\""),
            null,
            () ->
                text(
                    "select status || ' ' || version from public.projects where id = ?",
                    target.value()),
            Request.NO_CHECK);
      }
      case PROJECT_MEMBER_LIST ->
          Request.read(
              path(ProjectAPI.MEMBERS_PATH, tenant)
                  .replace("{projectId}", unassignedProject(tenant).toString()));
      case PROJECT_HISTORY_READ ->
          Request.read(
              path(ProjectAPI.HISTORY_PATH, tenant)
                  .replace("{projectId}", unassignedProject(tenant).toString()));
      case PROJECT_MEMBER_ASSIGN, PROJECT_MEMBER_UNASSIGN -> {
        // O OWNER da organização, sempre um membro ativo, em um projeto de que ninguém participa;
        // para a remoção ele é atribuído antes, então um sucesso remove de fato uma linha.
        ProjectId target = unassignedProject(tenant);
        IdentityId assignee = owners.get(tenant).identityId();
        boolean removal = action == Action.PROJECT_MEMBER_UNASSIGN;
        if (removal) {
          ProjectFixture.assign(tenant, target, assignee);
        }
        yield new Request(
            removal ? "DELETE" : "PUT",
            path(ProjectAPI.MEMBER_PATH, tenant)
                .replace("{projectId}", target.toString())
                .replace("{identityId}", assignee.toString()),
            Map.of(),
            null,
            () ->
                text(
                    "select count(*)::text from public.project_members where project_id = ?",
                    target.value()),
            Request.NO_CHECK);
      }
      case TASK_CREATE -> {
        ProjectId target = unassignedProject(tenant);
        yield new Request(
            "POST",
            path(TaskAPI.TASKS_PATH, tenant).replace("{projectId}", target.toString()),
            Map.of(),
            "{\"title\":\"Limites tarefa\"}",
            () ->
                text(
                    "select count(*)::text from public.tasks where project_id = ?", target.value()),
            Request.NO_CHECK);
      }
      case TASK_LIST ->
          Request.read(
              path(TaskAPI.TASKS_PATH, tenant)
                  .replace("{projectId}", unassignedProject(tenant).toString()));
      case TASK_READ -> {
        ProjectId target = unassignedProject(tenant);
        UUID task = taskOf(tenant, target);
        yield Request.read(
            path(TaskAPI.TASK_PATH, tenant)
                .replace("{projectId}", target.toString())
                .replace("{taskId}", task.toString()));
      }
      case TASK_UPDATE -> {
        ProjectId target = unassignedProject(tenant);
        UUID task = taskOf(tenant, target);
        yield new Request(
            "PATCH",
            path(TaskAPI.TASK_PATH, tenant)
                .replace("{projectId}", target.toString())
                .replace("{taskId}", task.toString()),
            Map.of("If-Match", "\"0\""),
            "{\"title\":\"Limites alteração\"}",
            () -> text("select title || ' ' || version from public.tasks where id = ?", task),
            Request.NO_CHECK);
      }
      case SUMMARY_READ ->
          Request.read(path(OrganizationSummaryAPI.SUMMARY_PATH, tenant) + "?today=2026-12-28");
      case USAGE_READ -> Request.read(path(EntitlementAPI.USAGE_PATH, tenant));
      case SUBSCRIPTION_READ -> Request.read(path(EntitlementAPI.SUBSCRIPTION_PATH, tenant));
      case PAYMENT_OPTIONS -> Request.read(path(PaymentAPI.PAYMENT_OPTIONS_PATH, tenant));
      case CARD_AUTHENTICATION_OPEN ->
          new Request(
              "POST",
              path(PaymentAPI.CARD_AUTHENTICATIONS_PATH, tenant),
              Map.of(),
              null,
              () ->
                  text(
                      "select count(*)::text from public.payments where tenant_id = ?",
                      tenant.value()),
              Request.NO_CHECK);
      case PAYMENT_CREATE -> {
        String key = "acc05-" + UUID.randomUUID();
        yield new Request(
            "POST",
            path(PaymentAPI.PAYMENTS_PATH, tenant),
            Map.of(PaymentAPI.IDEMPOTENCY_KEY_HEADER, key),
            SyntheticPayer.purchase("PIX"),
            () ->
                text(
                    "select count(*)::text from public.payments"
                        + " where tenant_id = ? and idempotency_key = ?",
                    tenant.value(),
                    key),
            Request.NO_CHECK);
      }
      case PAYMENT_LIST -> {
        UUID ofTenant = PaymentFixture.declined(tenant, owners.get(tenant).identityId());
        UUID ofB = PaymentFixture.declined(b, owners.get(b).identityId());
        yield Request.read(path(PaymentAPI.PAYMENTS_PATH, tenant))
            .whenSucceeded((who, body) ->
                assertThat(body).contains(ofTenant.toString()).doesNotContain(ofB.toString()));
      }
      case PAYMENT_READ ->
          Request.read(
              path(PaymentAPI.PAYMENT_PATH, tenant)
                  .replace(
                      "{paymentId}",
                      PaymentFixture.declined(tenant, owners.get(tenant).identityId()).toString()));
      case AUDIT_LIST ->
          Request.read(path(AuditAPI.AUDIT_PATH, tenant))
              .whenSucceeded(
                  (who, body) -> assertThat(body).contains("\"items\"").doesNotContain("@"));
      case INVITATION_LIST ->
          Request.read(path(InvitationAPI.INVITATIONS_PATH, tenant))
              .whenSucceeded((who, body) ->
                  assertThat(body).doesNotContain(invitationOfB.toString()).isNotEmpty());
      case INVITATION_REVOKE -> {
        UUID target =
            tenant.equals(suspended)
                ? invitationOfSuspended
                : invite(tenant, MembershipRole.MEMBER);
        yield new Request(
            "DELETE",
            path(InvitationAPI.INVITATION_PATH, tenant)
                .replace("{invitationId}", target.toString()),
            Map.of(),
            null,
            () -> text("select status from public.invitations where id = ?", target),
            Request.NO_CHECK);
      }
    };
  }

  /**
   * Um projeto novo de {@code tenant}, criado pelo OWNER e sem participantes (um dado de teste:
   * atribuir participantes é o PRJ-05), para a matriz decidir só pelo papel: OWNER e ADMIN o
   * alcançam, MANAGER, MEMBER e VIEWER não.
   */
  private ProjectId unassignedProject(TenantId tenant) throws SQLException {
    return ProjectFixture.project(
        tenant, owners.get(tenant).identityId(), "Limites projeto", Instant.now());
  }

  /** Uma tarefa de {@code target}, criada pelo OWNER da organização, sem responsável. */
  private UUID taskOf(TenantId tenant, ProjectId target) throws SQLException {
    UUID task = UUID.randomUUID();
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "insert into public.tasks (tenant_id, id, project_id, title, created_by)"
                    + " values (?, ?, ?, 'Limites leitura', ?)")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, task);
      statement.setObject(3, target.value());
      statement.setObject(4, owners.get(tenant).identityId().value());
      statement.executeUpdate();
    }
    return task;
  }

  /** Uma listagem de A nunca mostra o membro de B. */
  private void nothingOfB(Caller who, String body) {
    assertThat(body).doesNotContain(people.get(Caller.OUTSIDER).identityId().toString());
  }

  // ----------------------------------------------------------------------------- escalada vertical

  /**
   * Um ADMIN administra todos menos os OWNERs: não pode tornar ninguém OWNER (nem a si mesmo), nem
   * mudar, remover, convidar ou revogar o convite de um OWNER. Nada muda.
   */
  @Test
  void anAdminCanNeitherCreateAnOwnerNorActOnOne() throws SQLException {
    IdentityId admin = people.get(Caller.ADMIN).identityId();
    IdentityId owner = people.get(Caller.OWNER).identityId();
    IdentityId viewer = viewer(a);
    UUID ownerInvitation = invite(a, MembershipRole.OWNER);
    String before = organizationState(a) + invitationsOf(a);

    for (Request attempt :
        List.of(
            write("PATCH", member(a, admin), "{\"role\":\"OWNER\"}"),
            write("PATCH", member(a, viewer), "{\"role\":\"OWNER\"}"),
            write("PATCH", member(a, owner), "{\"role\":\"MEMBER\"}"),
            write("DELETE", member(a, owner), null),
            write(
                "POST",
                path(InvitationAPI.INVITATIONS_PATH, a),
                "{\"email\":\"acc05-dono@example.com\",\"role\":\"OWNER\"}"),
            write(
                "DELETE",
                path(InvitationAPI.INVITATION_PATH, a)
                    .replace("{invitationId}", ownerInvitation.toString()),
                null))) {
      assertRefused(send(Caller.ADMIN, attempt), 403, "authorization.permission_denied");
    }
    assertThat(organizationState(a) + invitationsOf(a)).isEqualTo(before);
  }

  /** Nenhum papel abaixo de ADMIN se promove, a ADMIN ou a OWNER. */
  @Test
  void noRoleBelowAdminRaisesItself() throws SQLException {
    for (Caller caller : List.of(Caller.MANAGER, Caller.MEMBER, Caller.VIEWER)) {
      IdentityId self = people.get(caller).identityId();
      for (String role : List.of("ADMIN", "OWNER")) {
        assertRefused(
            send(caller, write("PATCH", member(a, self), "{\"role\":\"" + role + "\"}")),
            403,
            "authorization.permission_denied");
      }
      assertThat(membershipState(a, self)).isEqualTo(caller.name() + " ACTIVE");
    }
  }

  /** O último OWNER não pode se rebaixar nem se remover: a organização mantém um proprietário. */
  @Test
  void theLastOwnerCannotLeaveTheOrganizationWithoutOne() throws SQLException {
    TenantId alone = scenario.organization("Limites dono único");
    Caller owner = Caller.OUTSIDER;
    scenario.grant(alone, people.get(owner).identityId(), MembershipRole.OWNER);
    IdentityId self = people.get(owner).identityId();

    assertRefused(
        send(owner, write("PATCH", member(alone, self), "{\"role\":\"ADMIN\"}")),
        409,
        "organization.last_owner");
    assertRefused(
        send(owner, write("DELETE", member(alone, self), null)), 409, "organization.last_owner");
    assertThat(membershipState(alone, self)).isEqualTo("OWNER ACTIVE");
  }

  // ----------------------------------------------------------------------------------- IDOR / BOLA

  /**
   * Identificadores da organização B usados pela organização A, pelo OWNER de A: um membro de B não
   * é membro de A, um convite de B não é convite de A, e as rotas da própria B não existem para o
   * OWNER de A. Cada resposta é a de objeto ou de organização não encontrada, e B não muda.
   */
  @Test
  void objectsOfAnotherOrganizationAreNotFoundThroughThisOne() throws SQLException {
    IdentityId memberOfB = people.get(Caller.OUTSIDER).identityId();
    IdentityId memberOfA = people.get(Caller.VIEWER).identityId();
    String before = organizationState(b) + invitationsOf(b);

    assertRefused(
        send(Caller.OWNER, write("PATCH", member(a, memberOfB), "{\"role\":\"VIEWER\"}")),
        404,
        "organization.member_not_found");
    assertRefused(
        send(Caller.OWNER, write("DELETE", member(a, memberOfB), null)),
        404,
        "organization.member_not_found");
    assertRefused(
        send(
            Caller.OWNER,
            write(
                "DELETE",
                path(InvitationAPI.INVITATION_PATH, a)
                    .replace("{invitationId}", invitationOfB.toString()),
                null)),
        404,
        "invitation.not_found");
    for (Request attempt :
        List.of(
            Request.read(organization(b)),
            Request.read(path(MemberAPI.MEMBERS_PATH, b)),
            Request.read(path(InvitationAPI.INVITATIONS_PATH, b)),
            write("PATCH", member(b, memberOfB), "{\"role\":\"VIEWER\"}"),
            write("PATCH", member(b, memberOfA), "{\"role\":\"VIEWER\"}"),
            write(
                "DELETE",
                path(InvitationAPI.INVITATION_PATH, b)
                    .replace("{invitationId}", invitationOfB.toString()),
                null))) {
      assertRefused(send(Caller.OWNER, attempt), 404, "tenant.not_found");
    }
    assertThat(organizationState(b) + invitationsOf(b)).isEqualTo(before);
  }

  /**
   * Identificadores de tarefa usados pela rota errada pelo OWNER de A ({@code TSK-04}): uma tarefa
   * de B pelo projeto de A, uma tarefa de outro projeto de A por este, e as rotas da própria B.
   * Cada resposta é a de tarefa, projeto ou organização não encontrada; atribuir o membro de B a
   * uma tarefa de A é recusado como não participante; nenhuma tarefa de A ou de B muda.
   */
  @Test
  void tasksOfAnotherOrganizationOrProjectAreNotFoundThroughThisOne() throws SQLException {
    ProjectId projectOfA = unassignedProject(a);
    ProjectId otherProjectOfA = unassignedProject(a);
    ProjectId projectOfB = unassignedProject(b);
    UUID taskOfA = taskOf(a, projectOfA);
    UUID taskOfOtherProject = taskOf(a, otherProjectOfA);
    UUID taskOfB = taskOf(b, projectOfB);
    String before = tasksState(taskOfA, taskOfOtherProject, taskOfB);

    for (UUID wrong : List.of(taskOfB, taskOfOtherProject)) {
      String path = task(a, projectOfA, wrong);
      assertRefused(send(Caller.OWNER, Request.read(path)), 404, "task.not_found");
      assertRefused(
          send(Caller.OWNER, patchTask(path, "{\"title\":\"Tomada\"}")), 404, "task.not_found");
    }
    assertRefused(
        send(
            Caller.OWNER,
            Request.read(
                path(TaskAPI.TASKS_PATH, a).replace("{projectId}", projectOfB.toString()))),
        404,
        "project.not_found");
    for (Request attempt :
        List.of(
            Request.read(task(b, projectOfB, taskOfB)),
            patchTask(task(b, projectOfB, taskOfB), "{\"title\":\"Tomada\"}"),
            write(
                "POST",
                path(TaskAPI.TASKS_PATH, b).replace("{projectId}", projectOfB.toString()),
                "{\"title\":\"Intrusa\"}"))) {
      assertRefused(send(Caller.OWNER, attempt), 404, "tenant.not_found");
    }
    assertRefused(
        send(
            Caller.OWNER,
            patchTask(
                task(a, projectOfA, taskOfA),
                "{\"assigneeId\":\"" + people.get(Caller.OUTSIDER).identityId() + "\"}")),
        422,
        "task.assignee_not_participant");

    assertThat(tasksState(taskOfA, taskOfOtherProject, taskOfB)).isEqualTo(before);
  }

  private String task(TenantId tenant, ProjectId project, UUID task) {
    return path(TaskAPI.TASK_PATH, tenant)
        .replace("{projectId}", project.toString())
        .replace("{taskId}", task.toString());
  }

  private static Request patchTask(String path, String body) {
    return new Request(
        "PATCH", path, Map.of("If-Match", "\"0\""), body, () -> "", Request.NO_CHECK);
  }

  private String tasksState(UUID... tasks) throws SQLException {
    StringBuilder state = new StringBuilder();
    for (UUID one : tasks) {
      state.append(
          text(
              "select title || ' ' || version || ' ' || coalesce(assignee_identity_id::text, '-')"
                  + " from public.tasks where id = ?",
              one));
    }
    return state.toString();
  }

  // ----------------------------------------------------------------------------------------- apoio

  /** Uma requisição HTTP da suíte e como ler o que ela pode mudar. */
  private record Request(
      String method,
      String path,
      Map<String, String> headers,
      String body,
      StateReader state,
      SuccessCheck afterSuccess) {

    static final SuccessCheck NO_CHECK = (who, body) -> {};

    static Request read(String path) {
      return new Request("GET", path, Map.of(), null, () -> "", NO_CHECK);
    }

    Request whenSucceeded(SuccessCheck check) {
      return new Request(method, path, headers, body, state, check);
    }
  }

  @FunctionalInterface
  private interface StateReader {
    String read() throws SQLException;
  }

  @FunctionalInterface
  private interface SuccessCheck {
    void check(Caller who, String body);
  }

  private static Request write(String method, String path, String body) {
    return new Request(method, path, Map.of(), body, () -> "", Request.NO_CHECK);
  }

  /**
   * Envia uma requisição como quem chama: as pessoas pela sessão de navegador, com o token CSRF em
   * uma escrita quando a sessão tem um; os service principals com o bearer token e nada mais.
   */
  private HttpResponse<String> send(Caller caller, Request request) {
    Map<String, String> headers = new HashMap<>(request.headers());
    if (caller.isServicePrincipal()) {
      headers.put("Authorization", "Bearer " + tokens.get(caller));
      return new HttpProbe(port)
          .exchange(request.method(), request.path(), headers, request.body());
    }
    BrowserSession browser = browsers.get(caller);
    if (!request.method().equals("GET")) {
      browser.get(BrowserSession.SESSION_PATH);
      browser
          .cookie(BrowserSession.CSRF_COOKIE)
          .ifPresent(token -> headers.put(BrowserSession.CSRF_HEADER, token));
    }
    return browser.send(request.method(), request.path(), headers, request.body());
  }

  private static void assertRefused(HttpResponse<String> response, int status, String code) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    assertThat(ProblemDocument.of(response).code()).as(response.body()).isEqualTo(code);
  }

  private void join(TenantId tenant, Caller caller, MembershipRole role) {
    BrowserSession browser = new BrowserSession(port);
    String subject = "acc05-" + caller.name().toLowerCase() + "-" + UUID.randomUUID();
    assertThat(browser.signIn(identityProvider, subject).statusCode()).isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    scenario.grant(tenant, identity, role);
    browsers.put(caller, browser);
    people.put(caller, new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject));
  }

  /**
   * Uma identidade nova, VIEWER da organização: um alvo em que qualquer administrador pode agir.
   */
  private IdentityId viewer(TenantId tenant) {
    IdentityId identity =
        identities
            .register(
                new ExternalIdentity(
                    TestIdentityProvider.ISSUER, "acc05-target-" + UUID.randomUUID()))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.VIEWER);
    return identity;
  }

  /** Um convite pendente criado pelo OWNER da organização pelo caso de uso real. */
  private UUID invite(TenantId tenant, MembershipRole role) {
    String email = "acc05-alvo-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    return createInvitation
        .execute(
            new CreateInvitationCommand(
                resolver.resolve(owners.get(tenant), tenant), InvitationEmail.of(email), role))
        .invitation()
        .id();
  }

  private static String organization(TenantId tenant) {
    return OrganizationAPI.ORGANIZATION_PATH.replace("{tenantId}", tenant.toString());
  }

  private static String path(String template, TenantId tenant) {
    return template.replace("{tenantId}", tenant.toString());
  }

  private static String member(TenantId tenant, IdentityId identity) {
    return path(MemberAPI.MEMBER_PATH, tenant).replace("{identityId}", identity.toString());
  }

  private static String membershipState(TenantId tenant, IdentityId identity) throws SQLException {
    return text(
        "select role || ' ' || status from public.memberships where tenant_id = ? and identity_id = ?",
        tenant.value(),
        identity.value());
  }

  /** O nome, a versão e todas as memberships da organização, em ordem estável. */
  private static String organizationState(TenantId tenant) throws SQLException {
    return text(
        "select t.name || ' ' || t.version || ' ' || string_agg("
            + "m.identity_id || ':' || m.role || ':' || m.status, ',' order by m.identity_id)"
            + " from public.tenants t join public.memberships m on m.tenant_id = t.id"
            + " where t.id = ? group by t.name, t.version",
        tenant.value());
  }

  private static String invitationsOf(TenantId tenant) throws SQLException {
    return text(
        "select coalesce(string_agg(id || ':' || status, ',' order by id), '')"
            + " from public.invitations where tenant_id = ?",
        tenant.value());
  }

  private static String text(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        return rows.next() ? String.valueOf(rows.getString(1)) : "none";
      }
    }
  }
}
