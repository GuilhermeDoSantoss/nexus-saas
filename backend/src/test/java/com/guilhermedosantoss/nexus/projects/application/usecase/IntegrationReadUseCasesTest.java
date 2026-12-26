package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * The four reads of the integration API ({@code API-07}) without a database: every read runs in the
 * read-only integration transaction of the linked organization, reads the whole organization, and
 * answers "not found" exactly as the browser API does. The database side is proven by {@code
 * IntegrationProjectApiHttpIntegrationTest} and {@code IntegrationTransactionIntegrationTest}.
 */
class IntegrationReadUseCasesTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IntegrationAccess ACCESS =
      new IntegrationAccess(TENANT, new ServicePrincipal("https://id.example.test", "client"));
  private static final Instant AT = Instant.parse("2026-12-26T10:00:00Z");

  private final List<String> calls = new ArrayList<>();
  private Optional<ProjectDetails> project = Optional.empty();
  private List<ProjectDetails> projectRows = List.of();
  private Optional<TaskDetails> task = Optional.empty();

  private final IntegrationTransactionRunner transactions =
      new IntegrationTransactionRunner() {
        @Override
        public <T> T read(IntegrationAccess access, Supplier<T> work) {
          assertThat(access).isSameAs(ACCESS);
          calls.add("read-only " + access.tenantId().equals(TENANT));
          return work.get();
        }
      };

  private final ProjectQueries projects =
      new ProjectQueries() {
        @Override
        public List<ProjectDetails> page(
            TenantId tenantId,
            IdentityId reader,
            ProjectReadScope scope,
            PageRequest<ProjectCursor> page) {
          throw new AssertionError("an integration never pages as a member");
        }

        @Override
        public Optional<VisibleProject> find(
            TenantId tenantId, ProjectId projectId, IdentityId reader) {
          throw new AssertionError("an integration never reads as a member");
        }

        @Override
        public List<ProjectDetails> organizationPage(
            TenantId tenantId, PageRequest<ProjectCursor> page) {
          calls.add("organization page " + page.rowsToRead());
          return projectRows;
        }

        @Override
        public Optional<ProjectDetails> findInOrganization(TenantId tenantId, ProjectId id) {
          calls.add("project");
          return project;
        }
      };

  private final TaskQueries tasks =
      new TaskQueries() {
        @Override
        public List<TaskDetails> page(
            TenantId tenantId, ProjectId projectId, TaskFilter filter, PageRequest<TaskCursor> p) {
          calls.add("tasks page");
          return List.of();
        }

        @Override
        public Optional<TaskDetails> find(TenantId tenantId, ProjectId projectId, TaskId taskId) {
          calls.add("task");
          return task;
        }
      };

  @Test
  void aProjectPageReadsTheWholeOrganizationAndContinuesAfterTheLastItem() {
    projectRows = List.of(details("newest", 2), details("older", 1));

    ProjectPage page =
        new DefaultListProjectsForIntegrationUseCase(transactions, projects)
            .execute(new IntegrationProjectsQuery(ACCESS, new PageRequest<>(Optional.empty(), 1)));

    assertThat(calls).containsExactly("read-only true", "organization page 2");
    assertThat(page.projects()).extracting(ProjectDetails::name).containsExactly("newest");
    assertThat(page.continueAfter()).isPresent();
  }

  @Test
  void anAbsentProjectIsNotFound() {
    assertThatThrownBy(() ->
            new DefaultGetProjectForIntegrationUseCase(transactions, projects)
                .execute(new IntegrationProjectQuery(ACCESS, ProjectId.generate())))
        .isInstanceOf(ProjectNotFoundException.class);
  }

  @Test
  void theTasksOfAnAbsentProjectAreNeverRead() {
    IntegrationTasksQuery query =
        new IntegrationTasksQuery(
            ACCESS,
            ProjectId.generate(),
            TaskFilter.none(),
            new PageRequest<>(Optional.empty(), 10));

    assertThatThrownBy(() ->
            new DefaultListTasksForIntegrationUseCase(transactions, projects, tasks).execute(query))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThat(calls).containsExactly("read-only true", "project");
  }

  @Test
  void aTaskOfAnExistingProjectIsReadInTheSameTransaction() {
    project = Optional.of(details("site", 1));
    task = Optional.of(task());

    TaskDetails read =
        new DefaultGetTaskForIntegrationUseCase(transactions, projects, tasks)
            .execute(new IntegrationTaskQuery(ACCESS, ProjectId.generate(), TaskId.generate()));

    assertThat(read.title()).isEqualTo("Revisar");
    assertThat(calls).containsExactly("read-only true", "project", "task");
  }

  @Test
  void aTaskAbsentFromAnExistingProjectIsNotFound() {
    project = Optional.of(details("site", 1));

    assertThatThrownBy(() ->
            new DefaultGetTaskForIntegrationUseCase(transactions, projects, tasks)
                .execute(new IntegrationTaskQuery(ACCESS, ProjectId.generate(), TaskId.generate())))
        .isInstanceOf(TaskNotFoundException.class);
  }

  private static ProjectDetails details(String name, int minutes) {
    Instant at = AT.plusSeconds(60L * minutes);
    return new ProjectDetails(
        ProjectId.generate(), name, Optional.empty(), ProjectStatus.ACTIVE, 1, at, at);
  }

  private static TaskDetails task() {
    IdentityId creator = new IdentityId(UUID.randomUUID());
    return new TaskDetails(
        TaskId.generate(),
        ProjectId.generate(),
        "Revisar",
        Optional.empty(),
        TaskStatus.TODO,
        Optional.empty(),
        Optional.empty(),
        creator,
        AT,
        AT,
        1);
  }
}
