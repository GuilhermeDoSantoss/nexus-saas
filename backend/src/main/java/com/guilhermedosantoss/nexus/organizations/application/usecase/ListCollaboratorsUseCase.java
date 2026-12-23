package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.CollaboratorPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Lists the people a member works with: the collaboration view ({@code ACC-02}, {@code GOV-25} A).
 *
 * <p>Allowed by {@code MEMBER_LIST_COLLABORATORS} (every role but VIEWER). Only active members, and
 * only their public identifier: no role, status, dates, issuer, subject or administrative fact, so
 * the least privileged reader learns only who is in the team.
 */
public interface ListCollaboratorsUseCase
    extends UseCase<ListCollaboratorsQuery, CollaboratorPage> {}
