package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Listar e ler projetos (PRJ-02, FR-PRJ-03, FR-PRJ-04) no PostgreSQL, como a role de runtime, pelo
 * resolvedor, pela matriz de permissões e pelas consultas reais.
 *
 * <p>A organização A tem um membro de cada papel e projetos criados em instantes conhecidos, a um
 * segundo um do outro (preparados diretamente, para a ordem ser exata); a B tem o próprio OWNER e o
 * próprio projeto. As participações são gravadas por {@link ProjectFixture}, porque administrar
 * participantes é o assunto de {@code ProjectParticipantsIntegrationTest}. Todo teste também
 * confere que ler nunca toca a quota do plano.
 */
@IntegrationTest
class ProjectListingIntegrationTest {

  // Segundos inteiros: na precisão de microssegundos do banco, para os cursores irem e voltarem
  // iguais.
  private static final Instant BASE = Instant.parse("2026-11-01T12:00:00Z");

  @Autowired private ListProjectsUseCase list;
  @Autowired private GetProjectUseCase get;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario quota;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity viewer;
  private AuthenticatedIdentity ownerOfB;

  @BeforeEach
  void twoOrganizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Listagem A");
    b = quota.organizationOnFree("Listagem B");
    owner = person(a, "owner", MembershipRole.OWNER);
    admin = person(a, "admin", MembershipRole.ADMIN);
    manager = person(a, "manager", MembershipRole.MANAGER);
    member = person(a, "member", MembershipRole.MEMBER);
    viewer = person(a, "viewer", MembershipRole.VIEWER);
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER);
  }

  // ------------------------------------------------------------------------------------- o alcance

  /**
   * Cenários 1 a 5: OWNER e ADMIN veem todos os projetos de A, do mais novo para o mais antigo;
   * MANAGER, MEMBER e VIEWER veem exatamente os projetos de que participam, na mesma ordem; ninguém
   * vê os de B.
   */
  @Test
  void eachRoleSeesExactlyWhatTheMatrixAllows() throws SQLException {
    List<ProjectId> ofA = projects(a, owner, 5);
    ProjectId ofB = ProjectFixture.project(b, ownerOfB.identityId(), "De B", BASE);
    ProjectFixture.assign(a, ofA.get(1), manager.identityId());
    ProjectFixture.assign(a, ofA.get(3), manager.identityId());
    ProjectFixture.assign(a, ofA.get(2), member.identityId());
    ProjectFixture.assign(a, ofA.get(4), viewer.identityId());
    List<ProjectId> newestFirst = ofA.reversed();

    assertThat(ids(all(owner, a))).containsExactlyElementsOf(newestFirst).doesNotContain(ofB);
    assertThat(ids(all(admin, a))).containsExactlyElementsOf(newestFirst);
    assertThat(ids(all(manager, a))).containsExactly(ofA.get(3), ofA.get(1));
    assertThat(ids(all(member, a))).containsExactly(ofA.get(2));
    assertThat(ids(all(viewer, a))).containsExactly(ofA.get(4));
    assertThat(ids(all(ownerOfB, b))).containsExactly(ofB);
    assertNoQuotaChange();
  }

  /**
   * Cenário "os invisíveis primeiro": dez projetos que o MANAGER não pode ver são mais novos que os
   * três que pode. Páginas de dois continuam cheias, e a última tem um: o alcance é filtrado na
   * consulta antes do limite, nunca em linhas lidas para todos.
   */
  @Test
  void invisibleProjectsSortedFirstNeverShortenAPage() throws SQLException {
    List<ProjectId> visible = new ArrayList<>();
    for (int index = 0; index < 3; index++) {
      ProjectId project =
          ProjectFixture.project(
              a, owner.identityId(), "Visivel " + index, BASE.plusSeconds(index));
      ProjectFixture.assign(a, project, manager.identityId());
      visible.add(project);
    }
    for (int index = 0; index < 10; index++) {
      ProjectFixture.project(
          a, owner.identityId(), "Oculto " + index, BASE.plusSeconds(100 + index));
    }

    ProjectPage first = page(manager, a, 2, Optional.empty());
    assertThat(ids(first.projects())).containsExactly(visible.get(2), visible.get(1));
    assertThat(first.continueAfter()).isPresent();
    ProjectPage last = page(manager, a, 2, first.continueAfter());
    assertThat(ids(last.projects())).containsExactly(visible.get(0));
    assertThat(last.continueAfter()).isEmpty();
  }

  // ------------------------------------------------------------------------------------ as páginas

  /** Cenários 6 e 7: nenhum projeto, depois exatamente um; nenhum dos dois tem próxima página. */
  @Test
  void emptyAndSingleListsHaveNoNextPage() throws SQLException {
    ProjectPage empty = page(owner, a, 50, Optional.empty());
    assertThat(empty.projects()).isEmpty();
    assertThat(empty.continueAfter()).isEmpty();

    ProjectId only = ProjectFixture.project(a, owner.identityId(), "Unico", BASE);
    ProjectPage single = page(owner, a, 50, Optional.empty());
    assertThat(ids(single.projects())).containsExactly(only);
    assertThat(single.continueAfter()).isEmpty();
  }

  /**
   * Cenários 8, 15 a 17: sete projetos em páginas de três: a primeira e a do meio estão cheias e
   * apontam adiante, a última tem um e não aponta; nada se repete nem é pulado.
   */
  @Test
  void pagesWalkTheListOnceInOrder() throws SQLException {
    List<ProjectId> newestFirst = projects(a, owner, 7).reversed();
    ProjectPage first = page(owner, a, 3, Optional.empty());
    ProjectPage middle = page(owner, a, 3, first.continueAfter());
    ProjectPage last = page(owner, a, 3, middle.continueAfter());

    assertThat(ids(first.projects())).containsExactlyElementsOf(newestFirst.subList(0, 3));
    assertThat(ids(middle.projects())).containsExactlyElementsOf(newestFirst.subList(3, 6));
    assertThat(ids(last.projects())).containsExactly(newestFirst.get(6));
    assertThat(first.continueAfter()).isPresent();
    assertThat(middle.continueAfter()).isPresent();
    assertThat(last.continueAfter()).isEmpty();
    assertNoQuotaChange();
  }

  /**
   * Cenário 22: seis projetos criados no mesmo microssegundo são ordenados pelo identificador, em
   * ordem decrescente, e páginas de dois cortam essa ordem sem repetir nem pular nenhum.
   */
  @Test
  void tiesOnTheCreationTimeAreBrokenByTheIdentifier() throws SQLException {
    List<ProjectId> tied = new ArrayList<>();
    for (int index = 0; index < 6; index++) {
      tied.add(ProjectFixture.project(a, owner.identityId(), "Empate " + index, BASE));
    }
    List<ProjectId> expected =
        tied.stream()
            .sorted((left, right) -> right.value().toString().compareTo(left.value().toString()))
            .toList();

    List<ProjectId> walked = new ArrayList<>();
    Optional<ProjectCursor> after = Optional.empty();
    do {
      ProjectPage current = page(owner, a, 2, after);
      walked.addAll(ids(current.projects()));
      after = current.continueAfter();
    } while (after.isPresent());

    assertThat(walked).containsExactlyElementsOf(expected);
  }

  /**
   * Cenário 9: uma pessoa com memberships em duas organizações lista cada uma separadamente; os
   * projetos de uma nunca aparecem na lista da outra.
   */
  @Test
  void aPersonInTwoOrganizationsListsEachOneApart() throws SQLException {
    scenario.grant(b, owner.identityId(), MembershipRole.VIEWER);
    ProjectId ofA = ProjectFixture.project(a, owner.identityId(), "Em A", BASE);
    ProjectId ofB = ProjectFixture.project(b, ownerOfB.identityId(), "Em B", BASE);
    ProjectFixture.assign(b, ofB, owner.identityId());

    assertThat(ids(all(owner, a))).containsExactly(ofA);
    assertThat(ids(all(owner, b))).containsExactly(ofB);
  }

  /**
   * Cenário 23: o alcance é decidido de novo a cada página. Entre duas páginas o MANAGER perde uma
   * participação, e o OWNER vira um MANAGER com uma participação: a página seguinte só mostra o que
   * cada um pode ler agora, seja qual for o cursor que tenha.
   */
  @Test
  void aChangeOfPermissionBetweenPagesAppliesToTheNextPage() throws SQLException {
    List<ProjectId> ofA = projects(a, owner, 4);
    for (ProjectId project : ofA) {
      ProjectFixture.assign(a, project, manager.identityId());
    }
    ProjectFixture.assign(a, ofA.get(0), owner.identityId());

    ProjectPage managerFirst = page(manager, a, 2, Optional.empty());
    ProjectPage ownerFirst = page(owner, a, 2, Optional.empty());
    ProjectFixture.unassign(a, ofA.get(1), manager.identityId());
    changeRole(a, owner.identityId(), "MANAGER");

    assertThat(ids(page(manager, a, 2, managerFirst.continueAfter()).projects()))
        .containsExactly(ofA.get(0));
    assertThat(ids(page(owner, a, 2, ownerFirst.continueAfter()).projects()))
        .containsExactly(ofA.get(0));
  }

  /** Cenários 12 e 13: um membro revogado e uma organização suspensa não listam nada. */
  @Test
  void revokedMembersAndSuspendedOrganizationsAreRefusedBeforeAnyRead() throws SQLException {
    projects(a, owner, 2);
    TenantAccessScenario.revoke(a, manager.identityId());
    assertThatThrownBy(() -> resolver.resolve(manager, a))
        .isInstanceOf(TenantNotFoundException.class);

    suspend(a);
    assertThatThrownBy(() -> resolver.resolve(owner, a))
        .isInstanceOf(TenantSuspendedException.class);
  }

  // ------------------------------------------------------------------------------------ um projeto

  /**
   * Cenários 10, 11 e FR-PRJ-04: um projeto que se pode ler é devolvido com a versão dele; um de
   * que quem chama não participa, um de outra organização e um identificador desconhecido respondem
   * todos {@link ProjectNotFoundException}, do mesmo jeito.
   */
  @Test
  void readingAProjectAnswersHiddenForeignAndUnknownTheSameWay() throws SQLException {
    ProjectId ofA = ProjectFixture.project(a, owner.identityId(), "Leitura", BASE);
    ProjectId ofB = ProjectFixture.project(b, ownerOfB.identityId(), "Alheio", BASE);
    ProjectFixture.assign(a, ofA, member.identityId());

    for (AuthenticatedIdentity reader : List.of(owner, admin, member)) {
      ProjectDetails read = read(reader, a, ofA);
      assertThat(read.name()).isEqualTo("Leitura");
      assertThat(read.version()).isZero();
      assertThat(read.status()).isEqualTo(ProjectStatus.ACTIVE);
      assertThat(read.updatedAt()).isEqualTo(read.createdAt());
    }
    for (AuthenticatedIdentity hidden : List.of(manager, viewer)) {
      assertThatThrownBy(() -> read(hidden, a, ofA)).isInstanceOf(ProjectNotFoundException.class);
    }
    assertThatThrownBy(() -> read(owner, a, ofB)).isInstanceOf(ProjectNotFoundException.class);
    assertThatThrownBy(() -> read(owner, a, ProjectFixture.unknown()))
        .isInstanceOf(ProjectNotFoundException.class);
    assertNoQuotaChange();
  }

  /** Um projeto arquivado continua podendo ser lido e listado, com a situação dele (FR-PRJ-07). */
  @Test
  void anArchivedProjectStaysReadable() throws SQLException {
    ProjectId archived = ProjectFixture.project(a, owner.identityId(), "Encerrado", BASE);
    ProjectFixture.archive(a, archived);

    assertThat(read(owner, a, archived).status()).isEqualTo(ProjectStatus.ARCHIVED);
    assertThat(all(owner, a))
        .singleElement()
        .extracting(ProjectDetails::status)
        .isEqualTo(ProjectStatus.ARCHIVED);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private List<ProjectId> projects(TenantId tenant, AuthenticatedIdentity creator, int count)
      throws SQLException {
    List<ProjectId> created = new ArrayList<>();
    for (int index = 0; index < count; index++) {
      created.add(
          ProjectFixture.project(
              tenant, creator.identityId(), "Projeto " + index, BASE.plusSeconds(index)));
    }
    return created;
  }

  private List<ProjectDetails> all(AuthenticatedIdentity reader, TenantId tenant) {
    return page(reader, tenant, PageRequest.MAX_SIZE, Optional.empty()).projects();
  }

  private ProjectPage page(
      AuthenticatedIdentity reader, TenantId tenant, int size, Optional<ProjectCursor> after) {
    return list.execute(
        new ListProjectsQuery(resolver.resolve(reader, tenant), new PageRequest<>(after, size)));
  }

  private ProjectDetails read(AuthenticatedIdentity reader, TenantId tenant, ProjectId project) {
    return get.execute(new GetProjectQuery(resolver.resolve(reader, tenant), project));
  }

  private static List<ProjectId> ids(List<ProjectDetails> projects) {
    return projects.stream().map(ProjectDetails::id).toList();
  }

  // Projetos preparados diretamente nunca mexem no contador, então ele só continua zero se a
  // leitura o deixou em paz.
  private void assertNoQuotaChange() throws SQLException {
    assertThat(counter(a)).as("usage of A").isZero();
    assertThat(counter(b)).as("usage of B").isZero();
  }

  private AuthenticatedIdentity person(TenantId tenant, String label, MembershipRole role) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static void changeRole(TenantId tenant, IdentityId person, String role)
      throws SQLException {
    superuser(
        "update public.memberships set role = ? where tenant_id = ? and identity_id = ?",
        role,
        tenant.value(),
        person.value());
  }

  private static void suspend(TenantId tenant) throws SQLException {
    superuser(
        "update public.tenants set status = 'SUSPENDED', suspended_at = now(),"
            + " suspension_reason = 'TERMS_VIOLATION' where id = ?",
        tenant.value());
  }

  private static void superuser(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(1);
    }
  }
}
