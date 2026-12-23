package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/** Invites a person to an organization with a role ({@code ACC-03}). */
public interface CreateInvitationUseCase
    extends UseCase<CreateInvitationCommand, IssuedInvitation> {}
