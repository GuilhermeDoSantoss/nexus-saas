package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import java.util.Optional;

/**
 * Finds the invitation a token belongs to, before any tenant context exists ({@code ACC-04},
 * ADR-013): an exact match on the SHA-256 of the token, through a restricted function.
 */
public interface InvitationTokenLookup {

  /** The invitation carrying exactly {@code tokenHash}, if any. */
  Optional<InvitationLocator> find(byte[] tokenHash);
}
