package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma mudança parcial de uma tarefa (TSK-03). Cada campo é mantido se não for enviado; a
 * organização, o projeto, o identificador, quem criou, a versão e as datas nunca vêm do cliente.
 *
 * @param access o acesso já resolvido de quem chama; nunca montado com entrada do cliente
 * @param projectId o projeto que a rota nomeia
 * @param taskId a tarefa que a rota nomeia
 * @param title o novo título, ou manter; enviá-lo como {@code null} é inválido
 * @param description a nova descrição, ou manter; {@code null} ou em branco a retira
 * @param status a situação para a qual passar, se enviada
 * @param assignee o novo responsável, ou manter; {@code null} retira o responsável
 * @param dueDate o novo prazo, ou manter; {@code null} o retira (GOV-13)
 * @param condition o que o cabeçalho {@code If-Match} aceita, avaliado depois da autorização
 */
public record UpdateTaskCommand(
    TenantAccess access,
    ProjectId projectId,
    TaskId taskId,
    FieldChange<String> title,
    FieldChange<String> description,
    Optional<TaskStatus> status,
    FieldChange<IdentityId> assignee,
    FieldChange<LocalDate> dueDate,
    VersionCondition condition) {

  public UpdateTaskCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(taskId, "taskId");
    Objects.requireNonNull(title, "title");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(assignee, "assignee");
    Objects.requireNonNull(dueDate, "dueDate");
    Objects.requireNonNull(condition, "condition");
  }

  /** Se o título, a descrição ou o prazo foi enviado. */
  public boolean changesDetails() {
    return title.requested() || description.requested() || dueDate.requested();
  }
}
