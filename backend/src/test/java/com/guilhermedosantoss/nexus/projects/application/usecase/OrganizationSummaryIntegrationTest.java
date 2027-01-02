package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus.BLOCKED;
import static com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus.CANCELED;
import static com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus.DONE;
import static com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus.IN_PROGRESS;
import static com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus.TODO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.GetOrganizationSummaryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.OrganizationSummary;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.dto.WorkIndicators;
import com.guilhermedosantoss.nexus.projects.application.port.WorkIndicatorQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TaskFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O resumo de uma organização ({@code WEB-05}) no PostgreSQL, como a role de runtime, pelo
 * resolvedor, pela matriz de permissões e pelas consultas reais.
 *
 * <p>A organização A tem um membro de cada papel; a B tem o próprio OWNER. O MEMBER de A também é
 * de B, com a mesma pessoa participando dos dois lados, então uma contagem que esquecesse a
 * organização apareceria. As quantidades dos cenários são todas diferentes entre si: dois números
 * trocados, ou um contado duas vezes, não passam por coincidência.
 */
@IntegrationTest
class OrganizationSummaryIntegrationTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);
  private static final WorkIndicators NOTHING = new WorkIndicators(0, 0, 0, 0, 0, 0, 0, 0);

  @Autowired private GetOrganizationSummaryUseCase summary;
  @Autowired private WorkIndicatorQueries queries;
  @Autowired private MemberDirectory directory;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity viewer;
  private AuthenticatedIdentity ownerOfB;

  @BeforeEach
  void twoOrganizationsSharingOnePerson() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Resumo A");
    b = quota.organizationOnFree("Resumo B");
    owner = person(a, "owner", MembershipRole.OWNER);
    admin = person(a, "admin", MembershipRole.ADMIN);
    manager = person(a, "manager", MembershipRole.MANAGER);
    member = person(a, "member", MembershipRole.MEMBER);
    viewer = person(a, "viewer", MembershipRole.VIEWER);
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER);
    scenario.grant(b, member.identityId(), MembershipRole.MEMBER);
  }

  /** Uma organização que acabou de ser criada: todo número é zero, nenhum falta. */
  @Test
  void aNewOrganizationHasNoWorkAndItsMembers() {
    OrganizationSummary seen = summary(owner, a);

    assertThat(seen)
        .isEqualTo(
            new OrganizationSummary(ProjectReadScope.ORGANIZATION, NOTHING, OptionalLong.of(5)));
  }

  /**
   * OWNER e ADMIN contam a organização inteira; MANAGER, MEMBER e VIEWER contam exatamente os
   * projetos de que participam e as tarefas deles, seja quem for o responsável por cada tarefa.
   */
  @Test
  void eachRoleCountsExactlyWhatItMayRead() throws SQLException {
    ProjectId site = project(a, "Site");
    ProjectId app = project(a, "App");
    ProjectId hidden = project(a, "Sem participantes");
    tasks(a, site, TODO, 1);
    tasks(a, site, IN_PROGRESS, 2);
    tasks(a, app, BLOCKED, 3);
    tasks(a, app, DONE, 4);
    tasks(a, hidden, CANCELED, 5);
    tasks(a, hidden, TODO, 6);
    ProjectFixture.assign(a, site, manager.identityId());
    ProjectFixture.assign(a, app, manager.identityId());
    ProjectFixture.assign(a, app, member.identityId());
    ProjectFixture.assign(a, site, viewer.identityId());

    WorkIndicators everything = new WorkIndicators(3, 0, 7, 2, 3, 4, 5, 0);
    assertThat(summary(owner, a).work()).isEqualTo(everything);
    assertThat(summary(admin, a).work()).isEqualTo(everything);
    assertThat(summary(manager, a).work()).isEqualTo(new WorkIndicators(2, 0, 1, 2, 3, 4, 0, 0));
    assertThat(summary(member, a).work()).isEqualTo(new WorkIndicators(1, 0, 0, 0, 3, 4, 0, 0));
    assertThat(summary(viewer, a).work()).isEqualTo(new WorkIndicators(1, 0, 1, 2, 0, 0, 0, 0));
    assertThat(List.of(owner, admin))
        .allSatisfy(
            who -> assertThat(summary(who, a).scope()).isEqualTo(ProjectReadScope.ORGANIZATION));
    assertThat(List.of(manager, member, viewer))
        .allSatisfy(
            who -> assertThat(summary(who, a).scope()).isEqualTo(ProjectReadScope.ASSIGNED));
  }

  /**
   * O trabalho de outra organização nunca é contado: nem para o OWNER dela nem para uma pessoa que
   * é das duas e participa de um projeto em cada.
   */
  @Test
  void theOtherOrganizationIsNeverCounted() throws SQLException {
    ProjectId ofA = project(a, "De A");
    ProjectId ofB = ProjectFixture.project(b, ownerOfB.identityId(), "De B", Instant.now());
    ProjectFixture.assign(a, ofA, member.identityId());
    ProjectFixture.assign(b, ofB, member.identityId());
    tasks(a, ofA, TODO, 1);
    for (int index = 0; index < 4; index++) {
      TaskFixture.task(b, ofB, ownerOfB.identityId(), TODO, TODAY.minusDays(3));
    }

    WorkIndicators workOfA = new WorkIndicators(1, 0, 1, 0, 0, 0, 0, 0);
    WorkIndicators workOfB = new WorkIndicators(1, 0, 4, 0, 0, 0, 0, 4);
    assertThat(summary(owner, a).work()).isEqualTo(workOfA);
    assertThat(summary(member, a).work()).isEqualTo(workOfA);
    assertThat(summary(ownerOfB, b).work()).isEqualTo(workOfB);
    assertThat(summary(member, b).work()).isEqualTo(workOfB);
    assertThat(summary(ownerOfB, b).activeMembers()).hasValue(2);
  }

  /**
   * Atrasada é uma tarefa aberta cujo dia já passou para quem lê: não a que vence hoje, não a sem
   * data, não uma concluída ou cancelada. O dia pedido move o limite.
   */
  @Test
  void overdueFollowsTheDayOfTheReaderAndOnlyOpenTasks() throws SQLException {
    ProjectId project = project(a, "Prazos");
    for (TaskStatus status : TaskStatus.values()) {
      TaskFixture.task(a, project, owner.identityId(), status, TODAY.minusDays(1));
      TaskFixture.task(a, project, owner.identityId(), status, TODAY);
      TaskFixture.task(a, project, owner.identityId(), status, TODAY.plusDays(1));
      TaskFixture.task(a, project, owner.identityId(), status, null);
    }

    WorkIndicators seen = summary(owner, a).work();
    assertThat(seen).isEqualTo(new WorkIndicators(1, 0, 4, 4, 4, 4, 4, 3));
    assertThat(on(TODAY.minusDays(1)).overdue()).isZero();
    assertThat(on(TODAY.plusDays(1)).overdue()).isEqualTo(6);
    assertThat(on(TODAY.plusDays(2)).overdue()).isEqualTo(9);
  }

  /**
   * Um projeto arquivado sai dos ativos junto com as tarefas dele, em que ninguém mais pode
   * trabalhar; ainda é contado como arquivado, para quem pode lê-lo.
   */
  @Test
  void archivingTakesTheTasksOutOfTheNumbers() throws SQLException {
    ProjectId kept = project(a, "Ativo");
    ProjectId finished = project(a, "Encerrado");
    tasks(a, kept, TODO, 1);
    TaskFixture.task(a, finished, owner.identityId(), BLOCKED, TODAY.minusDays(9));
    tasks(a, finished, DONE, 2);
    ProjectFixture.assign(a, finished, member.identityId());
    assertThat(summary(member, a).work()).isEqualTo(new WorkIndicators(1, 0, 0, 0, 1, 2, 0, 1));

    ProjectFixture.archive(a, finished);

    assertThat(summary(owner, a).work()).isEqualTo(new WorkIndicators(1, 1, 1, 0, 0, 0, 0, 0));
    assertThat(summary(member, a).work()).isEqualTo(new WorkIndicators(0, 1, 0, 0, 0, 0, 0, 0));
    assertThat(summary(viewer, a).work()).isEqualTo(NOTHING);
  }

  /** Sair de um projeto, ou mudar de papel, é visto já na leitura seguinte. */
  @Test
  void losingTheAssignmentOrGainingARoleIsImmediate() throws SQLException {
    ProjectId project = project(a, "Rotativo");
    tasks(a, project, TODO, 2);
    ProjectFixture.assign(a, project, member.identityId());
    assertThat(summary(member, a).work().todo()).isEqualTo(2);

    ProjectFixture.unassign(a, project, member.identityId());
    assertThat(summary(member, a).work()).isEqualTo(NOTHING);

    TenantAccessScenario.changeRole(a, member.identityId(), "ADMIN");
    OrganizationSummary asAdmin = summary(member, a);
    assertThat(asAdmin.scope()).isEqualTo(ProjectReadScope.ORGANIZATION);
    assertThat(asAdmin.work().todo()).isEqualTo(2);
  }

  /**
   * Os membros contados são os ativos da organização; a um VIEWER, que não pode ver os
   * colaboradores, não se diz quantos são.
   */
  @Test
  void onlyActiveMembersAreCountedAndNotForAViewer() throws SQLException {
    assertThat(summary(member, a).activeMembers()).hasValue(5);

    TenantAccessScenario.revoke(a, admin.identityId());

    for (AuthenticatedIdentity who : List.of(owner, manager, member)) {
      assertThat(summary(who, a).activeMembers()).hasValue(4);
    }
    assertThat(summary(viewer, a).activeMembers()).isEmpty();
  }

  /** Nenhuma das contagens roda sem a transação da organização que ela nomeia. */
  @Test
  void countingOutsideTheTransactionOfTheOrganizationIsRefused() {
    IdentityId reader = owner.identityId();
    assertThatThrownBy(() -> queries.indicators(a, reader, ProjectReadScope.ORGANIZATION, TODAY))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> directory.countActiveMembers(a))
        .isInstanceOf(TenantTransactionViolationException.class);

    TenantContext inB = new TenantContext(b, ownerOfB.identityId());
    assertThatThrownBy(() ->
            transactions.read(
                inB, () -> queries.indicators(a, reader, ProjectReadScope.ORGANIZATION, TODAY)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> transactions.read(inB, () -> directory.countActiveMembers(a)))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private OrganizationSummary summary(AuthenticatedIdentity reader, TenantId tenant) {
    return summary.execute(
        new GetOrganizationSummaryQuery(resolver.resolve(reader, tenant), TODAY));
  }

  private WorkIndicators on(LocalDate day) {
    return summary.execute(new GetOrganizationSummaryQuery(resolver.resolve(owner, a), day)).work();
  }

  private ProjectId project(TenantId tenant, String name) throws SQLException {
    return ProjectFixture.project(tenant, owner.identityId(), name, Instant.now());
  }

  // Sem prazo, então estas nunca contam como atrasadas.
  private void tasks(TenantId tenant, ProjectId project, TaskStatus status, int count)
      throws SQLException {
    for (int index = 0; index < count; index++) {
      TaskFixture.task(tenant, project, owner.identityId(), status, null);
    }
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
}
