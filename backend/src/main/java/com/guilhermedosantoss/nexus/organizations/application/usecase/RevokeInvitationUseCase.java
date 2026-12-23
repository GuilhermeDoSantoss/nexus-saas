package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/** Revokes a pending invitation ({@code ACC-03}). */
public interface RevokeInvitationUseCase extends UnitUseCase<RevokeInvitationCommand> {}
