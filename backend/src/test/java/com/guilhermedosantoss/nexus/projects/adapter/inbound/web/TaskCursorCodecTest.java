package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The task list cursor (TSK-02): it round-trips at microsecond precision, and a cursor of another
 * project, organization or filter, or an edited one, is refused with {@code task.invalid_cursor}.
 */
class TaskCursorCodecTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final TaskCursor POSITION =
      new TaskCursor(Instant.parse("2026-12-25T18:00:00.123456Z"), TaskId.generate());
  private static final TaskFilter TODO_ONLY =
      new TaskFilter(Optional.of(TaskStatus.TODO), Optional.empty());

  @Test
  void aCursorRoundTripsForItsOwnList() {
    String cursor = TaskCursorCodec.encode(POSITION, TENANT, PROJECT, TODO_ONLY);

    assertThat(TaskCursorCodec.decode(cursor, TENANT, PROJECT, TODO_ONLY)).isEqualTo(POSITION);
    assertThat(cursor).doesNotContain(POSITION.id().toString()).hasSizeLessThanOrEqualTo(128);
  }

  @Test
  void aCursorOfAnotherListIsRefused() {
    String cursor = TaskCursorCodec.encode(POSITION, TENANT, PROJECT, TODO_ONLY);
    TaskFilter byAssignee =
        new TaskFilter(
            Optional.of(TaskStatus.TODO), Optional.of(new IdentityId(UUID.randomUUID())));

    for (Runnable misuse :
        new Runnable[] {
          () -> TaskCursorCodec.decode(cursor, TENANT, ProjectId.generate(), TODO_ONLY),
          () -> TaskCursorCodec.decode(cursor, new TenantId(UUID.randomUUID()), PROJECT, TODO_ONLY),
          () -> TaskCursorCodec.decode(cursor, TENANT, PROJECT, TaskFilter.none()),
          () -> TaskCursorCodec.decode(cursor, TENANT, PROJECT, byAssignee),
          () -> TaskCursorCodec.decode(cursor + "x", TENANT, PROJECT, TODO_ONLY)
        }) {
      assertThatThrownBy(misuse::run).isInstanceOf(InvalidTaskCursorException.class);
    }
  }
}
