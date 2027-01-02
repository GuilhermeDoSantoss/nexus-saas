package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.Objects;

/**
 * Um participante de um projeto, como a lista de participantes o mostra (PRJ-05): quem é, e desde
 * quando. Nomes e papéis são de {@code organizations}; um cliente os junta a partir da lista de
 * membros.
 *
 * @param identityId o membro que participa
 * @param assignedAt quando a participação foi gravada, pela hora do banco
 */
public record ProjectMember(IdentityId identityId, Instant assignedAt) {

  public ProjectMember {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(assignedAt, "assignedAt");
  }
}
