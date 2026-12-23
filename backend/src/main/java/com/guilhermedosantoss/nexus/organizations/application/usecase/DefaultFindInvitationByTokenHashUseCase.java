package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationTokenLookup;
import java.util.Objects;
import java.util.Optional;

/**
 * Finds an invitation by the SHA-256 of its token ({@code ACC-04}). A value that is not a SHA-256
 * (32 bytes) cannot match and is answered as no invitation, without asking the database.
 */
public final class DefaultFindInvitationByTokenHashUseCase
    implements FindInvitationByTokenHashUseCase {

  private static final int SHA_256_BYTES = 32;

  private final InvitationTokenLookup lookup;

  public DefaultFindInvitationByTokenHashUseCase(InvitationTokenLookup lookup) {
    this.lookup = Objects.requireNonNull(lookup, "lookup");
  }

  @Override
  public Optional<InvitationLocator> find(byte[] tokenHash) {
    if (tokenHash == null || tokenHash.length != SHA_256_BYTES) {
      return Optional.empty();
    }
    return lookup.find(tokenHash.clone());
  }
}
