package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Changes the organization's settings: its display name ({@code ORG-03}, UC-ORG-03, FR-ORG-06).
 *
 * <p>Only the OWNER, and only from the current version: a change made from an older version is
 * refused and writes nothing, so two administrators never overwrite each other silently. The change
 * and its audit event commit together or not at all. The slug, the identifier, the status, the plan
 * and the members are not settings and cannot be changed here. A request for the name the
 * organization already has changes and records nothing.
 */
public interface UpdateOrganizationSettingsUseCase
    extends UseCase<UpdateOrganizationSettingsCommand, OrganizationDetails> {}
