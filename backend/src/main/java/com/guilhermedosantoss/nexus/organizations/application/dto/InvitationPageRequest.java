package com.guilhermedosantoss.nexus.organizations.application.dto;

import java.util.Objects;
import java.util.Optional;

/** Which page of invitations to read: after which one, and how many. */
public record InvitationPageRequest(Optional<InvitationCursor> after, int size) {

  /** Size of a page when the caller does not choose one. */
  public static final int DEFAULT_SIZE = 50;

  /** Largest page a caller may ask for. */
  public static final int MAX_SIZE = 100;

  /** Rejects a page outside the bounds. */
  public InvitationPageRequest {
    Objects.requireNonNull(after, "after");
    if (size < 1 || size > MAX_SIZE) {
      throw new IllegalArgumentException("A page holds 1 to " + MAX_SIZE + " invitations");
    }
  }
}
