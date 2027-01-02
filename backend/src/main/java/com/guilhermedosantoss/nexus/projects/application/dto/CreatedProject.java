package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Um projeto como a criação o gravou: o que o domínio decidiu e o que o banco atribuiu.
 *
 * @param id o identificador gerado pelo servidor
 * @param name o nome normalizado
 * @param description a descrição normalizada, se houver
 * @param status a situação que o banco gravou (sempre ativo na criação)
 * @param version a versão que o banco atribuiu (0 na criação)
 * @param createdAt a hora do banco na transação da criação
 */
public record CreatedProject(
    ProjectId id,
    String name,
    Optional<String> description,
    ProjectStatus status,
    long version,
    Instant createdAt) {

  public CreatedProject {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(createdAt, "createdAt");
  }
}
