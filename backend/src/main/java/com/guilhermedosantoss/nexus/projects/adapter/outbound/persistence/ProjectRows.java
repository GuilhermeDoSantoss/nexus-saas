package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Lê, num lugar só, as colunas que todo comando de projeto deste pacote devolve, para a lista, a
 * leitura de um projeto e a mudança montarem um projeto do mesmo jeito.
 *
 * <p>Os valores vêm de linhas que as constraints de {@code projects} já aceitaram; uma situação
 * desconhecida falha, em vez de ser adivinhada.
 */
final class ProjectRows {

  /** As colunas, qualificadas pelo apelido {@code p}, na ordem em que todo comando as seleciona. */
  static final String COLUMNS =
      "p.id, p.name, p.description, p.status, p.version, p.created_at, p.updated_at";

  private ProjectRows() {}

  static ProjectDetails details(ResultSet row) throws SQLException {
    return new ProjectDetails(
        new ProjectId(row.getObject("id", UUID.class)),
        row.getString("name"),
        Optional.ofNullable(row.getString("description")),
        status(row.getString("status")),
        row.getLong("version"),
        instant(row, "created_at"),
        instant(row, "updated_at"));
  }

  static Instant instant(ResultSet row, String column) throws SQLException {
    return row.getObject(column, OffsetDateTime.class).toInstant();
  }

  // Caso padrão inalcançável enquanto projects_status_valid valer; falhar é a resposta segura se um
  // dia não valer.
  static ProjectStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> ProjectStatus.ACTIVE;
      case "ARCHIVED" -> ProjectStatus.ARCHIVED;
      default -> throw new IllegalStateException("Unknown project status: " + stored);
    };
  }
}
