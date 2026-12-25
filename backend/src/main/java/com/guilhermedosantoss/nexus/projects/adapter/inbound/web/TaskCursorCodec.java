package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;

/**
 * The opaque cursor of a project's task list (TSK-02, {@code API-02}): the creation time in epoch
 * microseconds (the database's precision), the identifier of the last task shown, and a fingerprint
 * of the organization, the project and the filters it was issued for. Kind {@code task}.
 *
 * <p>The fingerprint (first 64 bits of the SHA-256 of "tenant/project/status/assignee") makes a
 * cursor of another project, organization or filter fail with {@code 400 task.invalid_cursor}
 * instead of silently positioning a different list. It isolates nothing (Row-Level Security does)
 * and grants nothing.
 */
final class TaskCursorCodec {

  private static final String KIND = "task";
  private static final int FINGERPRINT_BYTES = 8;

  private TaskCursorCodec() {}

  static String encode(
      TaskCursor cursor, TenantId tenantId, ProjectId projectId, TaskFilter filter) {
    long micros = ChronoUnit.MICROS.between(Instant.EPOCH, cursor.createdAt());
    return OpaqueCursor.encode(
        KIND,
        List.of(
            Long.toString(micros),
            cursor.id().toString(),
            fingerprint(tenantId, projectId, filter)));
  }

  /**
   * @throws InvalidTaskCursorException for anything this API did not issue for this list
   */
  static TaskCursor decode(
      String cursor, TenantId tenantId, ProjectId projectId, TaskFilter filter) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidTaskCursorException::new);
    if (!fields.get(2).equals(fingerprint(tenantId, projectId, filter))) {
      throw new InvalidTaskCursorException();
    }
    try {
      Instant createdAt = Instant.EPOCH.plus(Long.parseLong(fields.get(0)), ChronoUnit.MICROS);
      TaskId id = TaskId.parse(fields.get(1)).orElseThrow(InvalidTaskCursorException::new);
      return new TaskCursor(createdAt, id);
    } catch (IllegalArgumentException | ArithmeticException | DateTimeException notAPosition) {
      throw new InvalidTaskCursorException();
    }
  }

  private static String fingerprint(TenantId tenantId, ProjectId projectId, TaskFilter filter) {
    String scope =
        tenantId
            + "/"
            + projectId
            + "/"
            + filter.status().map(Enum::name).orElse("*")
            + "/"
            + filter.assignee().map(IdentityId::toString).orElse("*");
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(scope.getBytes(StandardCharsets.US_ASCII));
      return HexFormat.of().formatHex(digest, 0, FINGERPRINT_BYTES);
    } catch (NoSuchAlgorithmException unavailable) {
      // Every Java platform must provide SHA-256; its absence is a broken runtime.
      throw new IllegalStateException("SHA-256 is unavailable", unavailable);
    }
  }
}
