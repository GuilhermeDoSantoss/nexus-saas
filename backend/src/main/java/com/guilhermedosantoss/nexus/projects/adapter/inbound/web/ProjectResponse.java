package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;

/**
 * Um projeto como o navegador o vê: depois de criá-lo, numa lista, ao lê-lo e depois de mudá-lo. O
 * corpo é o mesmo para todo membro que pode ler o projeto (nenhum papel, permissão ou participação
 * de quem chama aparece), então só a versão dele já é um validador forte correto ({@code ETag}); um
 * campo que mudasse conforme quem chama teria de entrar na tag (API-04). A versão viaja só no
 * cabeçalho {@code ETag}.
 *
 * @param id o identificador gerado pelo servidor
 * @param name o nome normalizado
 * @param description a descrição normalizada, ou {@code null} quando não há
 * @param status {@code ACTIVE} ou {@code ARCHIVED}
 * @param createdAt a hora do banco na criação, em ISO 8601 e UTC
 * @param updatedAt a hora do banco na última mudança, em ISO 8601 e UTC; igual a {@code createdAt}
 *     até a primeira mudança
 */
public record ProjectResponse(
    String id, String name, String description, String status, String createdAt, String updatedAt) {

  // As duas datas de um projeto novo são o mesmo valor padrão de coluna, da mesma transação.
  static ProjectResponse of(CreatedProject project) {
    return new ProjectResponse(
        project.id().toString(),
        project.name(),
        project.description().orElse(null),
        project.status().name(),
        project.createdAt().toString(),
        project.createdAt().toString());
  }

  static ProjectResponse of(ProjectDetails project) {
    return new ProjectResponse(
        project.id().toString(),
        project.name(),
        project.description().orElse(null),
        project.status().name(),
        project.createdAt().toString(),
        project.updatedAt().toString());
  }
}
