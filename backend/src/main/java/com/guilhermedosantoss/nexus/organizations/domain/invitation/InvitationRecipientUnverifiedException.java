package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A pessoa que entrou não tem um endereço de e-mail verificado pelo provedor de identidade ({@code
 * ACC-04}, {@code GOV-30}): sem a claim {@code email}, com {@code email_verified} ausente ou falso,
 * ou com uma sessão aberta antes de o provedor enviá-las. É conferido antes de o token ser olhado,
 * então não revela nada sobre convite nenhum.
 */
public final class InvitationRecipientUnverifiedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.recipient_unverified");

  public InvitationRecipientUnverifiedException() {
    super(
        CODE,
        ErrorCategory.ACCESS_DENIED,
        "Your e-mail address must be verified by the identity provider to accept an invitation. Verify it and sign in again.");
  }
}
