package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Creates an organization for the authenticated person ({@code ORG-02}, {@code UC-ORG-01}).
 *
 * <p>All or nothing, in one transaction: the idempotency record, the organization, the OWNER
 * membership of the creator, the FREE plan, the usage counter and the audit event. Repeating the
 * request with the same key and the same name and slug returns the same result without creating
 * anything; the same key with another name or slug is a conflict.
 */
public interface CreateOrganizationUseCase
    extends UseCase<CreateOrganizationInput, CreatedOrganization> {}
