package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationTokenLookup;
import java.util.Objects;
import java.util.Optional;

/**
 * Encontra um convite pelo SHA-256 do token dele ({@code ACC-04}). Um valor que não é um SHA-256
 * (32 bytes) não pode corresponder e é respondido como nenhum convite, sem perguntar ao banco.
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
