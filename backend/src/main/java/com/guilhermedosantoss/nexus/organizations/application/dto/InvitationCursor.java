package com.guilhermedosantoss.nexus.organizations.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Position in the newest-first listing of invitations: the creation instant and the identifier of
 * the last invitation shown. The identifier breaks ties between invitations created in the same
 * instant, so no invitation is skipped or repeated between pages.
 */
public record InvitationCursor(Instant createdAt, UUID id) {

  public InvitationCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}
