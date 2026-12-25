package com.guilhermedosantoss.nexus.projects.domain.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The task domain (TSK-01, GOV-05, GOV-13): every one of the 25 pairs of statuses against the
 * approved state machine, the text rules of title and description, the optional due date, and that
 * a change which changes nothing is no change.
 */
class TaskRulesTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final IdentityId CREATOR = new IdentityId(UUID.randomUUID());
  private static final IdentityId PARTICIPANT = new IdentityId(UUID.randomUUID());

  // The approved table (GOV-05, 2026-12-25), written out independently of TaskStatus.
  private static final Map<TaskStatus, Set<TaskStatus>> APPROVED =
      Map.of(
          TaskStatus.TODO, EnumSet.of(TaskStatus.IN_PROGRESS, TaskStatus.CANCELED),
          TaskStatus.IN_PROGRESS,
              EnumSet.of(TaskStatus.TODO, TaskStatus.BLOCKED, TaskStatus.DONE, TaskStatus.CANCELED),
          TaskStatus.BLOCKED,
              EnumSet.of(TaskStatus.IN_PROGRESS, TaskStatus.DONE, TaskStatus.CANCELED),
          TaskStatus.DONE, EnumSet.of(TaskStatus.IN_PROGRESS),
          TaskStatus.CANCELED, EnumSet.noneOf(TaskStatus.class));

  static Stream<Arguments> everyPairOfStatuses() {
    return Stream.of(TaskStatus.values())
        .flatMap(from -> Stream.of(TaskStatus.values()).map(to -> Arguments.of(from, to)));
  }

  /**
   * 25 pairs: an approved move yields the task in the new status, staying put is no change, and
   * every other move is refused, leaving nothing changed.
   */
  @ParameterizedTest(name = "{0} → {1}")
  @MethodSource("everyPairOfStatuses")
  void everyPairFollowsTheApprovedStateMachine(TaskStatus from, TaskStatus to) {
    Task task = stored(from);

    if (from == to) {
      assertThat(task.transitionTo(to)).isEmpty();
    } else if (APPROVED.get(from).contains(to)) {
      Task moved = task.transitionTo(to).orElseThrow();
      assertThat(moved.status()).isEqualTo(to);
      assertThat(moved.id()).isEqualTo(task.id());
      assertThat(moved.title()).isEqualTo(task.title());
      assertThat(moved.assignee()).isEqualTo(task.assignee());
      assertThat(moved.createdBy()).isEqualTo(CREATOR);
    } else {
      assertThatThrownBy(() -> task.transitionTo(to))
          .isInstanceOf(InvalidTaskTransitionException.class)
          .satisfies(refused ->
              assertThat(((InvalidTaskTransitionException) refused).code().value())
                  .isEqualTo("task.invalid_transition"));
    }
    assertThat(task.status()).as("the task itself never changes").isEqualTo(from);
  }

  @Test
  void onlyCanceledIsTerminalAndDoneLeadsOnlyBackToInProgress() {
    assertThat(EnumSet.allOf(TaskStatus.class).stream().filter(TaskStatus::isTerminal))
        .containsExactly(TaskStatus.CANCELED);
    assertThat(EnumSet.allOf(TaskStatus.class).stream().filter(TaskStatus.DONE::allowsTransitionTo))
        .containsExactly(TaskStatus.IN_PROGRESS);
  }

  @Test
  void aNewTaskIsTodoWithAFreshIdentifierAndItsOptionalDetails() {
    LocalDate due = LocalDate.of(2027, 3, 31);

    Task task =
        Task.create(
            TENANT,
            PROJECT,
            TaskTitle.of("  Revisar   contrato "),
            TaskDescription.of("Cláusulas\r\nde prazo"),
            Optional.of(PARTICIPANT),
            Optional.of(due),
            CREATOR);

    assertThat(task.status()).isEqualTo(TaskStatus.TODO);
    assertThat(task.title().value()).isEqualTo("Revisar contrato");
    assertThat(task.description()).map(TaskDescription::value).contains("Cláusulas\nde prazo");
    assertThat(task.assignee()).contains(PARTICIPANT);
    assertThat(task.dueDate()).contains(due);
    assertThat(task.id())
        .isNotEqualTo(
            Task.create(
                    TENANT,
                    PROJECT,
                    task.title(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    CREATOR)
                .id());
  }

  @Test
  void theDueDateIsOptionalAndCanBeSetChangedAndCleared() {
    Task task = stored(TaskStatus.TODO);
    LocalDate due = LocalDate.of(2027, 1, 15);

    Task withDue = task.revise(task.title(), task.description(), Optional.of(due)).orElseThrow();
    Task cleared = withDue.revise(task.title(), task.description(), Optional.empty()).orElseThrow();

    assertThat(task.dueDate()).isEmpty();
    assertThat(withDue.dueDate()).contains(due);
    assertThat(cleared.dueDate()).isEmpty();
    assertThat(withDue.revise(task.title(), task.description(), Optional.of(due))).isEmpty();
  }

  @Test
  void changesThatChangeNothingAreNoChange() {
    Task task = stored(TaskStatus.IN_PROGRESS);

    assertThat(task.revise(task.title(), task.description(), task.dueDate())).isEmpty();
    assertThat(task.assignTo(PARTICIPANT)).isEmpty();
    assertThat(task.unassign().orElseThrow().unassign()).isEmpty();
    assertThat(task.unassign().orElseThrow().assignTo(PARTICIPANT).orElseThrow().assignee())
        .contains(PARTICIPANT);
  }

  @Test
  void revisingKeepsStatusAndAssignee() {
    Task task = stored(TaskStatus.BLOCKED);

    Task revised =
        task.revise(TaskTitle.of("Outro título"), Optional.empty(), Optional.empty()).orElseThrow();

    assertThat(revised.status()).isEqualTo(TaskStatus.BLOCKED);
    assertThat(revised.assignee()).contains(PARTICIPANT);
    assertThat(revised.description()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   ", "controle\u0007", "direção\u202Eoculta"})
  void invalidTitlesAreRefused(String title) {
    assertThatThrownBy(() -> TaskTitle.of(title))
        .isInstanceOf(InvalidTaskTitleException.class)
        .satisfies(refused ->
            assertThat(((InvalidTaskTitleException) refused).code().value())
                .isEqualTo("task.invalid_title"));
  }

  @Test
  void aTitleIsOneLineSoLineBreaksBecomeSpaces() {
    assertThat(TaskTitle.of("linha\nquebrada\r\naqui").value()).isEqualTo("linha quebrada aqui");
  }

  @Test
  void titlesAndDescriptionsAreBoundedInCodePoints() {
    assertThat(TaskTitle.of("é".repeat(150)).value()).hasSize(150);
    assertThatThrownBy(() -> TaskTitle.of("x".repeat(151)))
        .isInstanceOf(InvalidTaskTitleException.class);
    assertThat(TaskDescription.of("😀".repeat(2000))).isPresent();
    assertThatThrownBy(() -> TaskDescription.of("x".repeat(2001)))
        .isInstanceOf(InvalidTaskDescriptionException.class);
    assertThat(TaskDescription.of("   ")).isEmpty();
    assertThat(TaskDescription.of(null)).isEmpty();
    assertThatThrownBy(() -> TaskDescription.of("tab\tinterno"))
        .isInstanceOf(InvalidTaskDescriptionException.class)
        .satisfies(refused ->
            assertThat(((InvalidTaskDescriptionException) refused).code().value())
                .isEqualTo("task.invalid_description"));
  }

  @Test
  void onlyCanonicalVersionFourIdentifiersAreTasks() {
    TaskId id = TaskId.generate();

    assertThat(TaskId.parse(id.toString())).contains(id);
    assertThat(TaskId.parse(id.toString().toUpperCase())).isEmpty();
    assertThat(TaskId.parse("not-a-uuid")).isEmpty();
    assertThat(TaskId.parse(null)).isEmpty();
    assertThatThrownBy(() -> new TaskId(UUID.nameUUIDFromBytes(new byte[] {1})))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Task stored(TaskStatus status) {
    return Task.stored(
        TENANT,
        TaskId.generate(),
        PROJECT,
        TaskTitle.of("Preparar proposta"),
        TaskDescription.of("Escopo e preço"),
        status,
        Optional.of(PARTICIPANT),
        Optional.empty(),
        CREATOR);
  }
}
