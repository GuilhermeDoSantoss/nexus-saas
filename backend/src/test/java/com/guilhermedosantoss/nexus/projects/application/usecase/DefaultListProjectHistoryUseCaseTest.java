package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditActorKind;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectHistoryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry.Person;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Quem lê o histórico de um projeto, e em que ordem isso é decidido (PRJ-06), com a matriz de
 * permissões real e substitutos que registram as chamadas: o que é recusado antes de qualquer
 * transação, o que responde como inexistente, e quantas consultas uma página custa. O comportamento
 * no banco está em {@code ProjectHistoryIntegrationTest}.
 */
class DefaultListProjectHistoryUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId READER = new IdentityId(UUID.randomUUID());
  private static final IdentityId AUTHOR = new IdentityId(UUID.randomUUID());
  private static final IdentityId PARTICIPANT = new IdentityId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final Instant AT = Instant.parse("2026-12-31T12:00:00Z");
  private static final PageRequest<AuditCursor> PAGE = PageRequest.first(10);

  private final List<String> calls = new ArrayList<>();
  private boolean projectExists = true;
  private boolean readerAssigned;
  private KeysetSlice<AuditEntry> events = new KeysetSlice<>(List.of(), false);
  private Map<IdentityId, String> names = Map.of();

  private final ListProjectHistoryUseCase history =
      new DefaultListProjectHistoryUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new ReadOnlyRunner(),
          new OneProject(),
          query -> {
            assertThat(query.tenantId()).isEqualTo(TENANT);
            assertThat(query.projectId()).isEqualTo(PROJECT.value());
            assertThat(query.page()).isEqualTo(PAGE);
            calls.add("trail");
            return events;
          },
          (tenantId, identities) -> {
            assertThat(tenantId).isEqualTo(TENANT);
            calls.add("names " + identities.size());
            return names;
          });

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"OWNER", "ADMIN"})
  void ownerAndAdminReadTheHistoryOfAProjectTheyAreNotIn(TenantRole role) {
    history.execute(query(role));

    assertThat(calls).containsExactly("begin", "find", "trail", "names 0", "end");
  }

  @Test
  void aManagerReadsOnlyTheHistoryOfAProjectItTakesPartIn() {
    readerAssigned = true;
    history.execute(query(TenantRole.MANAGER));
    assertThat(calls).contains("trail");

    calls.clear();
    readerAssigned = false;
    assertThatThrownBy(() -> history.execute(query(TenantRole.MANAGER)))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThat(calls).doesNotContain("trail");
  }

  /**
   * MEMBER e VIEWER não leem histórico nem do projeto de que participam. A recusa vem antes da
   * conexão: a mesma resposta para um projeto que existe e para um que não existe.
   */
  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"MEMBER", "VIEWER"})
  void memberAndViewerAreRefusedBeforeAnythingIsRead(TenantRole role) {
    readerAssigned = true;

    assertThatThrownBy(() -> history.execute(query(role)))
        .isInstanceOf(PermissionDeniedException.class);

    assertThat(calls).isEmpty();
  }

  @Test
  void aProjectThatDoesNotExistAnswersAsAbsentToWhoeverReadsEveryProject() {
    projectExists = false;

    assertThatThrownBy(() -> history.execute(query(TenantRole.OWNER)))
        .isInstanceOf(ProjectNotFoundException.class);

    assertThat(calls).doesNotContain("trail");
  }

  /**
   * Autores e participantes da página inteira são nomeados em um só lote, cada pessoa uma vez, e
   * dentro da transação. Quem não tem nome atual fica com o identificador.
   */
  @Test
  void everyoneOnThePageIsNamedInOneBatch() {
    names = Map.of(AUTHOR, "Ana Souza");
    events =
        new KeysetSlice<>(
            List.of(
                event("project.created", "project", PROJECT.toString()),
                event("project.member_assigned", "project_member", PROJECT + ":" + PARTICIPANT),
                event("project.member_unassigned", "project_member", PROJECT + ":" + PARTICIPANT)),
            true);

    KeysetSlice<ProjectHistoryEntry> page = history.execute(query(TenantRole.OWNER));

    assertThat(calls).containsExactly("begin", "find", "trail", "names 2", "end");
    assertThat(page.hasNext()).isTrue();
    Optional<Person> ana = Optional.of(new Person(AUTHOR, Optional.of("Ana Souza")));
    Optional<Person> unnamed = Optional.of(new Person(PARTICIPANT, Optional.empty()));
    assertThat(page.items()).extracting(ProjectHistoryEntry::actor).containsExactly(ana, ana, ana);
    assertThat(page.items())
        .extracting(ProjectHistoryEntry::member)
        .containsExactly(Optional.empty(), unnamed, unnamed);
  }

  /** O que não foi feito por uma pessoa diz o tipo do autor, sem identificador nem nome. */
  @Test
  void anEventWithoutAPersonBehindItKeepsTheKindOfItsAuthor() {
    events =
        new KeysetSlice<>(
            List.of(
                new AuditEntry(
                    UUID.randomUUID(),
                    AT,
                    "project.archived",
                    "project",
                    PROJECT.toString(),
                    AuditActorKind.SYSTEM,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty())),
            false);

    ProjectHistoryEntry only = history.execute(query(TenantRole.OWNER)).items().getFirst();

    assertThat(only.actorKind()).isEqualTo(AuditActorKind.SYSTEM);
    assertThat(only.actor()).isEmpty();
  }

  private static AuditEntry event(String action, String resourceType, String resourceId) {
    return new AuditEntry(
        UUID.randomUUID(),
        AT,
        action,
        resourceType,
        resourceId,
        AuditActorKind.IDENTITY,
        Optional.of(AUTHOR),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  private static ListProjectHistoryQuery query(TenantRole role) {
    return new ListProjectHistoryQuery(
        new TenantAccess(new TenantContext(TENANT, READER), role), PROJECT, PAGE);
  }

  /** Só abre transação de leitura: o banco recusaria qualquer gravação feita por este caminho. */
  private final class ReadOnlyRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      throw new AssertionError("a history must be read in a read-only transaction");
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      assertThat(context).isEqualTo(new TenantContext(TENANT, READER));
      calls.add("begin");
      T result = work.get();
      calls.add("end");
      return result;
    }
  }

  private final class OneProject implements ProjectQueries {

    @Override
    public Optional<VisibleProject> find(
        TenantId tenantId, ProjectId projectId, IdentityId reader) {
      assertThat(tenantId).isEqualTo(TENANT);
      assertThat(projectId).isEqualTo(PROJECT);
      assertThat(reader).isEqualTo(READER);
      calls.add("find");
      return projectExists
          ? Optional.of(
              new VisibleProject(
                  new ProjectDetails(
                      PROJECT, "Portal", Optional.empty(), ProjectStatus.ACTIVE, 0, AT, AT),
                  readerAssigned))
          : Optional.empty();
    }

    @Override
    public List<ProjectDetails> page(
        TenantId tenantId,
        IdentityId reader,
        ProjectReadScope scope,
        PageRequest<ProjectCursor> page) {
      throw new AssertionError("not used");
    }

    @Override
    public List<ProjectDetails> organizationPage(
        TenantId tenantId, PageRequest<ProjectCursor> page) {
      throw new AssertionError("not used");
    }

    @Override
    public Optional<ProjectDetails> findInOrganization(TenantId tenantId, ProjectId projectId) {
      throw new AssertionError("not used");
    }
  }
}
