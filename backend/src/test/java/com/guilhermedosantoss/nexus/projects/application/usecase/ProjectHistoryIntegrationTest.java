package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.ProjectTrailQuery;
import com.guilhermedosantoss.nexus.audit.application.usecase.ReadProjectTrailUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectHistoryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry.Person;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * O histórico de um projeto em PostgreSQL, como a role da aplicação (PRJ-06): conta a vida inteira
 * do projeto em ordem cronológica, com quem fez e com quem entrou e saiu; não mostra nada de outro
 * projeto, de tarefa, de pagamento ou de outra organização; pagina sem lacuna nem repetição mesmo
 * com eventos do mesmo instante dos dois lados da consulta; e custa os eventos do projeto, não o
 * tamanho da trilha.
 */
@IntegrationTest
class ProjectHistoryIntegrationTest {

  private static final Instant START = Instant.parse("2026-12-01T09:00:00Z");
  private static final String FIRST_IDENTITY = "00000000-0000-4000-8000-000000000000";
  private static final String LAST_IDENTITY = "ffffffff-ffff-4fff-bfff-ffffffffffff";

  @Autowired private ListProjectHistoryUseCase history;
  @Autowired private ReadProjectTrailUseCase trail;
  @Autowired private CreateProjectUseCase create;
  @Autowired private UpdateProjectUseCase update;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private AssignProjectMemberUseCase assign;
  @Autowired private UnassignProjectMemberUseCase unassign;
  @Autowired private RemoveMemberUseCase removeMember;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private DataSource dataSource;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity ownerOfB;

  @BeforeEach
  void organizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Histórico A");
    b = quota.organizationOnFree("Histórico B");
    owner = person(a, "owner", MembershipRole.OWNER, "Ana Souza");
    admin = person(a, "admin", MembershipRole.ADMIN, null);
    manager = person(a, "manager", MembershipRole.MANAGER, "Marcos Reis");
    member = person(a, "member", MembershipRole.MEMBER, "Bruno Lima");
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER, "Carla Dias");
  }

  // ------------------------------------------------------------------------------ o que conta

  /**
   * O ciclo inteiro pelos casos de uso reais: criação, alteração, entrada, saída e arquivamento, em
   * ordem, cada um com o autor certo e, nos dois de participação, com quem entrou e saiu. Uma
   * alteração sem efeito e uma entrada repetida não aconteceram, então não aparecem.
   */
  @Test
  void theHistoryTellsTheWholeLifeOfTheProjectInOrder() {
    ProjectId project = created(owner);
    update.execute(change(admin, project, 0, "Portal do cliente"));
    update.execute(change(admin, project, 1, "Portal do cliente"));
    assign.execute(participation(owner, project, member));
    assign.execute(participation(owner, project, member));
    unassign.execute(participation(admin, project, member));
    archive.execute(
        new ArchiveProjectCommand(
            resolver.resolve(owner, a), project, VersionCondition.anyOf(Set.of(1L))));

    List<ProjectHistoryEntry> told = all(owner, project);

    assertThat(told)
        .extracting(ProjectHistoryEntry::action)
        .containsExactly(
            "project.created",
            "project.updated",
            "project.member_assigned",
            "project.member_unassigned",
            "project.archived");
    Optional<Person> ana = Optional.of(new Person(owner.identityId(), Optional.of("Ana Souza")));
    Optional<Person> unnamed = Optional.of(new Person(admin.identityId(), Optional.empty()));
    Optional<Person> bruno =
        Optional.of(new Person(member.identityId(), Optional.of("Bruno Lima")));
    assertThat(told)
        .extracting(ProjectHistoryEntry::actor)
        .containsExactly(ana, unnamed, ana, unnamed, ana);
    assertThat(told)
        .extracting(ProjectHistoryEntry::member)
        .containsExactly(Optional.empty(), Optional.empty(), bruno, bruno, Optional.empty());
    assertThat(told).extracting(ProjectHistoryEntry::occurredAt).isSorted();
  }

  /**
   * Quem é removido da organização sai também dos projetos, e o histórico diz quem o removeu. O
   * nome deixa de existir para a organização; o identificador fica, então o evento continua a dizer
   * que foi a mesma pessoa que tinha entrado.
   */
  @Test
  void whoLeavesTheOrganizationLeavesTheProjectAndKeepsOnlyTheIdentifier() {
    ProjectId project = created(owner);
    assign.execute(participation(owner, project, member));
    removeMember.execute(new RemoveMemberCommand(resolver.resolve(admin, a), member.identityId()));

    List<ProjectHistoryEntry> told = all(owner, project);

    assertThat(told)
        .extracting(ProjectHistoryEntry::action)
        .containsExactly("project.created", "project.member_assigned", "project.member_unassigned");
    assertThat(told.getLast().actor().orElseThrow().identityId()).isEqualTo(admin.identityId());
    Optional<Person> gone = Optional.of(new Person(member.identityId(), Optional.empty()));
    assertThat(told)
        .extracting(ProjectHistoryEntry::member)
        .containsExactly(Optional.empty(), gone, gone);
  }

  /**
   * O arquivamento não encerra o histórico: quem sai da organização depois dele sai também dos
   * projetos arquivados, e essa saída é o último registro.
   */
  @Test
  void anArchivedProjectStillTellsWhoLeftTheOrganizationAfterwards() {
    ProjectId project = created(owner);
    assign.execute(participation(owner, project, member));
    archive.execute(
        new ArchiveProjectCommand(
            resolver.resolve(owner, a), project, VersionCondition.anyOf(Set.of(0L))));
    removeMember.execute(new RemoveMemberCommand(resolver.resolve(admin, a), member.identityId()));

    assertThat(all(owner, project))
        .extracting(ProjectHistoryEntry::action)
        .containsExactly(
            "project.created",
            "project.member_assigned",
            "project.archived",
            "project.member_unassigned");
  }

  /**
   * Só o que aconteceu com este projeto. Os vizinhos são os mais próximos que a faixa de
   * identificadores tem: o projeto imediatamente antes e o imediatamente depois, com participantes
   * nos dois extremos. Um evento de tarefa ou de pagamento com o mesmo identificador, e o do mesmo
   * projeto em outra organização, também ficam de fora.
   */
  @Test
  void nothingOfAnotherProjectKindOrOrganizationAppears() throws SQLException {
    ProjectId project = projectNamed("7c1d2e3f-4a5b-4c6d-8e7f-90a1b2c3d4e5");
    String before = "7c1d2e3f-4a5b-4c6d-8e7f-90a1b2c3d4e4";
    String after = "7c1d2e3f-4a5b-4c6d-8e7f-90a1b2c3d4e6";
    String mine = project.toString();
    UUID created = event(a, "project.created", "project", mine, 0);
    UUID first =
        event(a, "project.member_assigned", "project_member", mine + ":" + FIRST_IDENTITY, 1);
    UUID last =
        event(a, "project.member_assigned", "project_member", mine + ":" + LAST_IDENTITY, 2);
    for (String neighbour : List.of(before, after)) {
      event(a, "project.created", "project", neighbour, 1);
      for (String identity : List.of(FIRST_IDENTITY, LAST_IDENTITY)) {
        event(a, "project.member_assigned", "project_member", neighbour + ":" + identity, 1);
      }
    }
    event(a, "task.created", "task", mine, 1);
    event(a, "payment.created", "payment", mine, 1);
    event(a, "organization.renamed", "organization", mine, 1);
    event(b, "project.updated", "project", mine, 1);
    event(b, "project.member_assigned", "project_member", mine + ":" + FIRST_IDENTITY, 1);

    assertThat(all(owner, project))
        .extracting(ProjectHistoryEntry::id)
        .containsExactly(created, first, last);
  }

  // ------------------------------------------------------------------------------ paginação

  /**
   * Sete eventos do mesmo instante, dos dois tipos de recurso, entre um mais antigo e um mais novo:
   * em páginas de qualquer tamanho aparecem todos, uma vez cada, sempre na mesma ordem.
   */
  @Test
  void pagesAreCompleteAndDeterministicWhenEventsShareAnInstant() throws SQLException {
    ProjectId project = projectNamed(UUID.randomUUID().toString());
    String mine = project.toString();
    List<UUID> written = new ArrayList<>();
    written.add(event(a, "project.created", "project", mine, 0));
    for (int index = 0; index < 7; index++) {
      written.add(
          index % 2 == 0
              ? event(a, "project.updated", "project", mine, 5)
              : event(
                  a,
                  "project.member_assigned",
                  "project_member",
                  mine + ":" + UUID.randomUUID(),
                  5));
    }
    written.add(event(a, "project.archived", "project", mine, 9));

    List<UUID> whole = identifiers(all(owner, project));
    assertThat(whole).containsExactlyInAnyOrderElementsOf(written);
    assertThat(whole.getFirst()).isEqualTo(written.getFirst());
    assertThat(whole.getLast()).isEqualTo(written.getLast());
    for (int size : List.of(1, 2, 3, 8, 9)) {
      assertThat(identifiers(paged(owner, project, size))).as("pages of " + size).isEqualTo(whole);
    }
  }

  /** A posição guarda o microssegundo: dois eventos vizinhos nele não se perdem na virada. */
  @Test
  void twoEventsAMicrosecondApartAreBothShown() throws SQLException {
    ProjectId project = projectNamed(UUID.randomUUID().toString());
    Instant at = START.plusNanos(123_456_000);
    UUID first = event(a, "project.created", "project", project.toString(), at);
    UUID second = event(a, "project.updated", "project", project.toString(), at.plusNanos(1_000));

    assertThat(identifiers(paged(owner, project, 1))).containsExactly(first, second);
  }

  // ------------------------------------------------------------------------------ quem lê

  /**
   * OWNER e ADMIN leem sem participar; o MANAGER só enquanto participa. O projeto de outra
   * organização responde como inexistente mesmo a quem lê todos os da sua.
   */
  @Test
  void whoMayReadIsDecidedWithTheAssignmentOfNow() {
    ProjectId project = created(owner);

    assertThat(all(admin, project)).hasSize(1);
    assertThatThrownBy(() -> all(manager, project)).isInstanceOf(ProjectNotFoundException.class);
    assign.execute(participation(owner, project, manager));
    assertThat(all(manager, project)).hasSize(2);
    unassign.execute(participation(owner, project, manager));
    assertThatThrownBy(() -> all(manager, project)).isInstanceOf(ProjectNotFoundException.class);

    ProjectId foreign =
        create
            .execute(new CreateProjectCommand(resolver.resolve(ownerOfB, b), "De fora", null))
            .id();
    assertThatThrownBy(() -> all(owner, foreign)).isInstanceOf(ProjectNotFoundException.class);
  }

  @Test
  void onlyATenantTransactionReadsTheTrail() {
    ProjectId project = created(owner);
    ProjectTrailQuery outside = new ProjectTrailQuery(a, project.value(), PageRequest.first(50));

    assertThatThrownBy(() -> trail.execute(outside))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  // ------------------------------------------------------------------------------ custo

  /**
   * O custo é o do próprio projeto. A trilha tem 20.000 eventos de outros projetos e, no fim, as
   * 300 entradas deste: percorrê-la por data leria tudo antes de achar a primeira.
   *
   * <p>São três medidas: o plano feito para estes valores; o genérico, que o banco guarda depois de
   * algumas execuções na mesma conexão e que as do pool podem acabar usando; e o plano feito com a
   * ordenação desaconselhada, que é o que empurra o planejador para percorrer a trilha. A consulta
   * não lhe dá essa opção, e a terceira medida reprova se alguém puser um limite no lado das
   * participações. É assim, e não com mais dados, porque a escolha do banco pelo volume muda de uma
   * execução para outra.
   */
  @Test
  void aPageCostsTheEventsOfTheProjectAndNotTheTrail() throws SQLException {
    ProjectId project = projectNamed(UUID.randomUUID().toString());
    fill(
        "select ?, gen_random_uuid(), ?, case when g % 2 = 0 then 'project.updated'"
            + " else 'project.member_assigned' end,"
            + " case when g % 2 = 0 then 'project' else 'project_member' end,"
            + " p.id || case when g % 2 = 0 then '' else ':' || gen_random_uuid() end,"
            + " timestamptz '2026-11-01Z' + g * interval '1 second'"
            + " from generate_series(1, 20000) g,"
            + " lateral (select md5((g % 500)::text)::uuid::text as id) p where ? <> ''",
        project);
    fill(
        "select ?, gen_random_uuid(), ?, 'project.member_assigned', 'project_member',"
            + " ? || ':' || gen_random_uuid(),"
            + " timestamptz '2026-12-01Z' + g * interval '1 second' from generate_series(1, 300) g",
        project);
    superuser("analyze public.audit_events");

    assertThat(auditRowsReadByAPage(project, "force_custom_plan", "on")).isBetween(50L, 301L);
    assertThat(auditRowsReadByAPage(project, "force_generic_plan", "on")).isBetween(50L, 301L);
    assertThat(auditRowsReadByAPage(project, "force_custom_plan", "off")).isBetween(50L, 301L);
  }

  // ------------------------------------------------------------------------------ apoio

  /**
   * O banco conta as linhas lidas pela própria conexão, então o que se mede é a consulta real, e
   * não uma cópia dela. O contador traz também as transações anteriores da conexão que ainda não
   * foram descarregadas: por isso vale a diferença, e não o total.
   */
  private long auditRowsReadByAPage(ProjectId project, String planning, String sorting) {
    JdbcClient runtime = JdbcClient.create(dataSource);
    return transactions.read(
        new TenantContext(a, owner.identityId()),
        () -> {
          runtime
              .sql(
                  "select set_config('plan_cache_mode', ?, true) || set_config('enable_sort', ?, true)")
              .param(planning)
              .param(sorting)
              .query(String.class)
              .single();
          long before = auditRowsRead(runtime);
          assertThat(
                  trail
                      .execute(new ProjectTrailQuery(a, project.value(), PageRequest.first(50)))
                      .items())
              .hasSize(50);
          return auditRowsRead(runtime) - before;
        });
  }

  private static long auditRowsRead(JdbcClient runtime) {
    return runtime
        .sql(
            "select coalesce(seq_tup_read, 0) + coalesce(idx_tup_fetch, 0)"
                + " from pg_stat_xact_user_tables where relid = 'public.audit_events'::regclass")
        .query(Long.class)
        .single();
  }

  private ProjectId created(AuthenticatedIdentity author) {
    return create
        .execute(new CreateProjectCommand(resolver.resolve(author, a), "Portal", null))
        .id();
  }

  private UpdateProjectCommand change(
      AuthenticatedIdentity author, ProjectId project, long version, String name) {
    return new UpdateProjectCommand(
        resolver.resolve(author, a),
        project,
        FieldChange.to(name),
        FieldChange.keep(),
        VersionCondition.anyOf(Set.of(version)));
  }

  private ProjectMemberCommand participation(
      AuthenticatedIdentity author, ProjectId project, AuthenticatedIdentity target) {
    return new ProjectMemberCommand(resolver.resolve(author, a), project, target.identityId());
  }

  private KeysetSlice<ProjectHistoryEntry> page(
      AuthenticatedIdentity reader, ProjectId project, PageRequest<AuditCursor> page) {
    return history.execute(new ListProjectHistoryQuery(resolver.resolve(reader, a), project, page));
  }

  private List<ProjectHistoryEntry> all(AuthenticatedIdentity reader, ProjectId project) {
    return page(reader, project, PageRequest.first(100)).items();
  }

  // Uma posição que não anda repetiria a mesma página para sempre: o limite reprova em vez de
  // travar.
  private List<ProjectHistoryEntry> paged(
      AuthenticatedIdentity reader, ProjectId project, int size) {
    List<ProjectHistoryEntry> told = new ArrayList<>();
    Optional<AuditCursor> after = Optional.empty();
    do {
      KeysetSlice<ProjectHistoryEntry> page = page(reader, project, new PageRequest<>(after, size));
      told.addAll(page.items());
      assertThat(told).as("events read in pages of " + size).hasSizeLessThan(50);
      after = page.continueAfter(event -> new AuditCursor(event.occurredAt(), event.id()));
    } while (after.isPresent());
    return told;
  }

  private static List<UUID> identifiers(List<ProjectHistoryEntry> events) {
    return events.stream().map(ProjectHistoryEntry::id).toList();
  }

  // Um projeto com identificador escolhido e sem evento nenhum: os do teste são os únicos.
  private ProjectId projectNamed(String identifier) throws SQLException {
    ProjectId any = ProjectFixture.project(a, owner.identityId(), "Portal", START);
    superuser(
        "update public.projects set id = ?::uuid where id = ?::uuid", identifier, any.toString());
    return ProjectId.parse(identifier).orElseThrow();
  }

  private UUID event(
      TenantId tenant, String action, String resourceType, String resourceId, int minutes)
      throws SQLException {
    return event(tenant, action, resourceType, resourceId, START.plusSeconds(60L * minutes));
  }

  // Direto no banco, porque a hora de um evento é a da transação e nenhum caminho a escolhe.
  private UUID event(
      TenantId tenant, String action, String resourceType, String resourceId, Instant at)
      throws SQLException {
    UUID id = UUID.randomUUID();
    superuser(
        "insert into public.audit_events (tenant_id, id, actor_identity_id, action, resource_type,"
            + " resource_id, occurred_at) values (?::uuid, ?::uuid, ?::uuid, ?, ?, ?,"
            + " ?::timestamptz)",
        tenant.toString(),
        id.toString(),
        owner.identityId().toString(),
        action,
        resourceType,
        resourceId,
        at.toString());
    return id;
  }

  private void fill(String rows, ProjectId project) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "insert into public.audit_events (tenant_id, id, actor_identity_id, action,"
                    + " resource_type, resource_id, occurred_at) "
                    + rows)) {
      statement.setObject(1, a.value());
      statement.setObject(2, owner.identityId().value());
      statement.setString(3, project.toString());
      statement.executeUpdate();
    }
  }

  private static void superuser(String sql, String... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setString(index + 1, parameters[index]);
      }
      statement.execute();
    }
  }

  private AuthenticatedIdentity person(
      TenantId tenant, String label, MembershipRole role, String displayName) throws SQLException {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, role);
    if (displayName != null) {
      superuser(
          "update public.identities set display_name = ? where id = ?::uuid",
          displayName,
          identity.toString());
    }
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }
}
