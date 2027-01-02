package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Objects;

/**
 * Pedido para arquivar um projeto (PRJ-04): {@code DELETE} no projeto, que nunca o apaga.
 *
 * @param access o acesso já resolvido de quem chama; nunca montado com entrada do cliente
 * @param projectId o projeto que a rota nomeia
 * @param condition o que o cabeçalho {@code If-Match} aceita, avaliado depois da autorização
 */
public record ArchiveProjectCommand(
    TenantAccess access, ProjectId projectId, VersionCondition condition) {

  public ArchiveProjectCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(condition, "condition");
  }
}
