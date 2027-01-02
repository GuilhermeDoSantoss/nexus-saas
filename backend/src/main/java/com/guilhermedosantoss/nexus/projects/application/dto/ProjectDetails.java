package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Um projeto como todo membro que pode lê-lo o vê (PRJ-02, PRJ-03). Nada aqui depende de quem lê, e
 * é isso que permite que só a versão seja um validador forte ({@code API-04}); um campo que mudasse
 * conforme quem lê (as permissões dele, por exemplo) teria de entrar na tag.
 *
 * <p>Ficam de fora, de propósito: quem criou e quem participa (os participantes são PRJ-05) e
 * qualquer contagem ou progresso de tarefas, que são lidas pelas próprias rotas (TSK-02).
 *
 * @param id o identificador do projeto
 * @param name o nome normalizado
 * @param description a descrição normalizada, se houver
 * @param status ativo ou arquivado
 * @param version a versão gravada, publicada só como o {@code ETag}
 * @param createdAt a hora do banco na criação
 * @param updatedAt a hora do banco na última revisão; igual a {@code createdAt} até ela acontecer
 */
public record ProjectDetails(
    ProjectId id,
    String name,
    Optional<String> description,
    ProjectStatus status,
    long version,
    Instant createdAt,
    Instant updatedAt) {

  public ProjectDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
  }
}
