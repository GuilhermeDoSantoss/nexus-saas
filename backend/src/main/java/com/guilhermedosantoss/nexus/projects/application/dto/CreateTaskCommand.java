package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * Pedido para criar uma tarefa num projeto (TSK-02): {@code POST .../projects/{projectId}/tasks}.
 *
 * @param access o acesso já resolvido de quem chama; nunca montado com entrada do cliente
 * @param projectId o projeto que a rota nomeia
 * @param title o título como recebido; o domínio o normaliza e valida
 * @param description a descrição como recebida, ou {@code null}
 * @param assignee o participante que será responsável, se houver
 * @param dueDate o prazo opcional (GOV-13)
 */
public record CreateTaskCommand(
    TenantAccess access,
    ProjectId projectId,
    String title,
    String description,
    Optional<IdentityId> assignee,
    Optional<LocalDate> dueDate) {

  public CreateTaskCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(assignee, "assignee");
    Objects.requireNonNull(dueDate, "dueDate");
  }
}
