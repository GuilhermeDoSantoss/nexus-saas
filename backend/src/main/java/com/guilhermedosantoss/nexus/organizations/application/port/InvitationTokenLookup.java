package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import java.util.Optional;

/**
 * Encontra o convite a que um token pertence, antes de existir um contexto de tenant ({@code
 * ACC-04}, ADR-013): uma correspondência exata do SHA-256 do token, por uma função restrita.
 */
public interface InvitationTokenLookup {

  /** O convite que tem exatamente {@code tokenHash}, se houver. */
  Optional<InvitationLocator> find(byte[] tokenHash);
}
