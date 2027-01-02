package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Objects;

/**
 * Pedido para rever o nome e a descrição de um projeto (PRJ-03). Nada mais de um projeto é editável
 * aqui: a organização, o identificador, quem criou, a situação, a versão, as datas e a quota do
 * plano nunca vêm do cliente.
 *
 * @param access o acesso já resolvido de quem chama; nunca montado com entrada do cliente
 * @param projectId o projeto que a rota nomeia
 * @param name o novo nome, ou manter; enviá-lo como {@code null} é inválido
 * @param description a nova descrição, ou manter; {@code null} ou em branco a retira
 * @param condition o que o cabeçalho {@code If-Match} aceita, avaliado depois da autorização
 */
public record UpdateProjectCommand(
    TenantAccess access,
    ProjectId projectId,
    FieldChange<String> name,
    FieldChange<String> description,
    VersionCondition condition) {

  public UpdateProjectCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(condition, "condition");
  }
}
