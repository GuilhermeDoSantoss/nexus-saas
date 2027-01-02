package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import java.util.Optional;

/**
 * O caminho publicado para {@code access} saber a que organização um token de convite leva, para
 * poder abrir ali a transação da aceitação ({@code ACC-04}). Recebe o SHA-256 do token, nunca o
 * token.
 */
public interface FindInvitationByTokenHashUseCase {

  /** O convite que tem exatamente {@code tokenHash} (32 bytes), se houver. */
  Optional<InvitationLocator> find(byte[] tokenHash);
}
