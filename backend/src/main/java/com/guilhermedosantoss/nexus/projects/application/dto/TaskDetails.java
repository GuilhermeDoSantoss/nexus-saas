package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma tarefa como a API a mostra (TSK-02), com a versão que o {@code ETag} dela nomeia.
 *
 * @param id a tarefa
 * @param projectId o projeto a que ela pertence
 * @param title o título
 * @param description a descrição, se houver
 * @param status a situação; é o progresso dela (GOV-05)
 * @param assignee o participante responsável por ela, se houver
 * @param dueDate o prazo, se houver (GOV-13)
 * @param createdBy quem a criou
 * @param createdAt quando, pela hora do banco
 * @param updatedAt quando mudou pela última vez, pela hora do banco
 * @param version a versão que uma mudança tem de nomear
 */
public record TaskDetails(
    TaskId id,
    ProjectId projectId,
    String title,
    Optional<String> description,
    TaskStatus status,
    Optional<IdentityId> assignee,
    Optional<LocalDate> dueDate,
    IdentityId createdBy,
    Instant createdAt,
    Instant updatedAt,
    long version) {

  public TaskDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(title, "title");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(assignee, "assignee");
    Objects.requireNonNull(dueDate, "dueDate");
    Objects.requireNonNull(createdBy, "createdBy");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
  }
}
