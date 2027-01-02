package com.guilhermedosantoss.nexus.organizations.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Posição na listagem de convites, do mais recente ao mais antigo: o instante de criação e o
 * identificador do último convite mostrado. O identificador desempata convites criados no mesmo
 * instante, para nenhum ser pulado ou repetido entre páginas.
 */
public record InvitationCursor(Instant createdAt, UUID id) {

  public InvitationCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}
