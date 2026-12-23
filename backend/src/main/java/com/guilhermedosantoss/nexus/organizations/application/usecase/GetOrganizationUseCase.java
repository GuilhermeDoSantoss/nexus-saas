package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Reads the organization the access was resolved for ({@code ORG-03}), with the caller's role and
 * the version a change must name. Allowed to every member ({@code ORGANIZATION_READ}).
 */
public interface GetOrganizationUseCase extends UseCase<TenantAccess, OrganizationDetails> {}
