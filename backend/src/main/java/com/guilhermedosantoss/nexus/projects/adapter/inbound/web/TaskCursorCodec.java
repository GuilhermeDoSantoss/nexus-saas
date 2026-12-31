package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ClientInstant;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * O cursor opaco da lista de tarefas de um projeto (TSK-02, {@code API-02}): a hora de criação
 * ({@link ClientInstant}), o identificador da última tarefa mostrada e a impressão digital da
 * organização, do projeto e dos filtros para os quais foi emitido. Tipo {@code task}.
 *
 * <p>A impressão digital ({@link CursorScope}) faz o cursor de outro projeto, organização ou filtro
 * falhar com {@code 400 task.invalid_cursor} em vez de posicionar em silêncio uma lista diferente.
 */
final class TaskCursorCodec {

  private static final String KIND = "task";

  private TaskCursorCodec() {}

  static String encode(
      TaskCursor cursor, TenantId tenantId, ProjectId projectId, TaskFilter filter) {
    return OpaqueCursor.encode(
        KIND,
        List.of(
            ClientInstant.toMicros(cursor.createdAt()),
            cursor.id().toString(),
            fingerprint(tenantId, projectId, filter)));
  }

  /**
   * @throws InvalidTaskCursorException quando o cursor não é desta lista ou não guarda uma posição
   */
  static TaskCursor decode(
      String cursor, TenantId tenantId, ProjectId projectId, TaskFilter filter) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidTaskCursorException::new);
    if (!fields.get(2).equals(fingerprint(tenantId, projectId, filter))) {
      throw new InvalidTaskCursorException();
    }
    return new TaskCursor(
        ClientInstant.ofMicros(fields.get(0)).orElseThrow(InvalidTaskCursorException::new),
        TaskId.parse(fields.get(1)).orElseThrow(InvalidTaskCursorException::new));
  }

  private static String fingerprint(TenantId tenantId, ProjectId projectId, TaskFilter filter) {
    return CursorScope.fingerprint(
        tenantId.toString(),
        projectId.toString(),
        filter.status().map(Enum::name).orElse("*"),
        filter.assignee().map(IdentityId::toString).orElse("*"));
  }
}
