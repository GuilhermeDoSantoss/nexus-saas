package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListInvitationsQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/** Lists the invitations of an organization ({@code ACC-03}, {@code GOV-29}). */
public interface ListInvitationsUseCase extends UseCase<ListInvitationsQuery, InvitationPage> {}
