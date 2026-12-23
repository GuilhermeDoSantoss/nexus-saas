package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;

/**
 * Which page of a member list to read ({@code ACC-02}).
 *
 * <p>The size is bounded here as a programming contract; the HTTP edge validates the same bounds as
 * published input. A page never costs more than {@link #MAX_SIZE} rows, whatever the caller asks.
 *
 * @param after list only identities after this one; empty for the first page
 * @param size how many members, from 1 to {@link #MAX_SIZE}
 */
public record MemberPageRequest(Optional<IdentityId> after, int size) {

  /** Size of a page when the caller does not choose one. */
  public static final int DEFAULT_SIZE = 50;

  /** Largest page a caller may ask for. */
  public static final int MAX_SIZE = 100;

  /** Rejects a page outside the bounds. */
  public MemberPageRequest {
    Objects.requireNonNull(after, "after");
    if (size < 1 || size > MAX_SIZE) {
      throw new IllegalArgumentException("A page holds 1 to " + MAX_SIZE + " members");
    }
  }
}
