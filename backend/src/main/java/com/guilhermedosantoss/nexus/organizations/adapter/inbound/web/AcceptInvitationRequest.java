package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of an acceptance: the token from the invitation link, and nothing else ({@code ACC-04}).
 * Organization, role and identity are never accepted from the client. The size bound refuses
 * oversized input before anything is hashed; {@link #toString()} never prints the token.
 */
public record AcceptInvitationRequest(
    @Schema(example = "kq3J9vX2mN8pL5rT7wY1zB4cF6hD0gS2aE9uI3oQ8xV") @NotNull @Size(max = 128)
        String token) {

  @Override
  public String toString() {
    return "AcceptInvitationRequest[token=<redacted>]";
  }
}
