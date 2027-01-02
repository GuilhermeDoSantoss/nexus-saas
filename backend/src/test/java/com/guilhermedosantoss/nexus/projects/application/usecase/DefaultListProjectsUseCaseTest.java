package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Listar e ler projetos com a matriz de permissões real e um substituto que registra no lugar das
 * consultas: que alcance cada papel recebe (perguntado à matriz, nunca escrito por papel), uma
 * consulta por página numa transação só, a página cortada de {@code size + 1} linhas, e um projeto
 * oculto respondido como ausente. O SQL está provado no PostgreSQL em {@code
 * ProjectListingIntegrationTest}.
 */
class DefaultListProjectsUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final Instant AT = Instant.parse("2026-12-24T10:00:00Z");

  private final List<String> calls = new ArrayList<>();
  private List<ProjectDetails> rows = List.of();
  private boolean readerAssigned;
  private final DefaultPermissionGuard guard =
      new DefaultPermissionGuard(RolePermissionMatrix.standard());

  private final ProjectQueries queries =
      new ProjectQueries() {
        @Override
        public List<ProjectDetails> page(
            TenantId tenantId,
            IdentityId reader,
            ProjectReadScope scope,
            PageRequest<ProjectCursor> page) {
          assertThat(tenantId).isEqualTo(TENANT);
          assertThat(reader).isEqualTo(CALLER);
          calls.add("page " + scope + " " + page.rowsToRead());
          return rows;
        }

        @Override
        public Optional<VisibleProject> find(
            TenantId tenantId, ProjectId projectId, IdentityId reader) {
          calls.add("find");
          return rows.stream().findFirst().map(found -> new VisibleProject(found, readerAssigned));
        }

        @Override
        public List<ProjectDetails> organizationPage(
            TenantId tenantId, PageRequest<ProjectCursor> page) {
          throw new AssertionError("a person's list never reads the whole organization this way");
        }

        @Override
        public Optional<ProjectDetails> findInOrganization(TenantId tenantId, ProjectId projectId) {
          throw new AssertionError("not used");
        }
      };

  private final TenantTransactionRunner runner =
      new TenantTransactionRunner() {
        // Uma leitura nunca abre uma transação de escrita: é o próprio banco que garante que a
        // listagem não grava nada.
        @Override
        public <T> T execute(TenantContext context, Supplier<T> work) {
          throw new AssertionError("a listing must run in a read-only transaction");
        }

        @Override
        public <T> T read(TenantContext context, Supplier<T> work) {
          calls.add("begin");
          return work.get();
        }
      };

  private final ListProjectsUseCase list = new DefaultListProjectsUseCase(guard, runner, queries);
  private final GetProjectUseCase get = new DefaultGetProjectUseCase(guard, runner, queries);

  @ParameterizedTest
  @CsvSource({
    "OWNER, ORGANIZATION",
    "ADMIN, ORGANIZATION",
    "MANAGER, ASSIGNED",
    "MEMBER, ASSIGNED",
    "VIEWER, ASSIGNED"
  })
  void eachRoleGetsTheScopeTheMatrixAllowsInOneQuery(TenantRole role, ProjectReadScope scope) {
    list.execute(new ListProjectsQuery(access(role), PageRequest.first(10)));

    assertThat(calls).containsExactly("begin", "page " + scope + " 11");
  }

  @Test
  void anExtraRowMeansAnotherPageStartingAfterTheLastShown() {
    rows = IntStream.range(0, 4).mapToObj(index -> project(AT.minusSeconds(index))).toList();

    ProjectPage page =
        list.execute(new ListProjectsQuery(access(TenantRole.OWNER), PageRequest.first(3)));

    assertThat(page.projects()).containsExactlyElementsOf(rows.subList(0, 3));
    assertThat(page.continueAfter())
        .contains(new ProjectCursor(rows.get(2).createdAt(), rows.get(2).id()));
  }

  @Test
  void withoutAnExtraRowThePageIsTheLast() {
    rows = List.of(project(AT));

    ProjectPage page =
        list.execute(new ListProjectsQuery(access(TenantRole.OWNER), PageRequest.first(3)));

    assertThat(page.continueAfter()).isEmpty();
  }

  @Test
  void aProjectTheCallerMayNotReadAnswersAsAbsent() {
    rows = List.of(project(AT));
    readerAssigned = false;
    Assertions.assertThatThrownBy(() ->
            get.execute(new GetProjectQuery(access(TenantRole.MANAGER), rows.getFirst().id())))
        .isInstanceOf(ProjectNotFoundException.class);

    readerAssigned = true;
    assertThat(get.execute(new GetProjectQuery(access(TenantRole.VIEWER), rows.getFirst().id())))
        .isEqualTo(rows.getFirst());
    readerAssigned = false;
    assertThat(get.execute(new GetProjectQuery(access(TenantRole.ADMIN), rows.getFirst().id())))
        .isEqualTo(rows.getFirst());
  }

  @Test
  void anUnknownProjectAnswersAsAbsent() {
    Assertions.assertThatThrownBy(
            () -> get.execute(new GetProjectQuery(access(TenantRole.OWNER), ProjectId.generate())))
        .isInstanceOf(ProjectNotFoundException.class);
  }

  private static ProjectDetails project(Instant createdAt) {
    return new ProjectDetails(
        ProjectId.generate(), "P", Optional.empty(), ProjectStatus.ACTIVE, 0, createdAt, createdAt);
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, CALLER), role);
  }
}
