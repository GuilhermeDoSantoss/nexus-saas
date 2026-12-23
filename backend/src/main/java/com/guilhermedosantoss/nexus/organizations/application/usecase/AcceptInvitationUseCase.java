package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptedInvitation;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/** Accepts an invitation as its verified recipient ({@code ACC-04}). */
public interface AcceptInvitationUseCase
    extends UseCase<AcceptInvitationCommand, AcceptedInvitation> {}
