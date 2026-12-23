package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import java.util.Optional;

/**
 * The published way for {@code access} to learn which organization an invitation token leads to, so
 * it can open the acceptance transaction there ({@code ACC-04}). Takes the SHA-256 of the token,
 * never the token.
 */
public interface FindInvitationByTokenHashUseCase {

  /** The invitation carrying exactly {@code tokenHash} (32 bytes), if any. */
  Optional<InvitationLocator> find(byte[] tokenHash);
}
