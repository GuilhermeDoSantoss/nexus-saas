package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.List;

/**
 * Lists the organizations of the authenticated person ({@code ORG-03}, UC-ORG-02, FR-ORG-04).
 *
 * <p>The person is always the one of the session, never a parameter a client can choose. Each
 * organization comes with its name, slug, status and the person's role there; revoked memberships
 * are absent and suspended organizations are present with their status. An empty list is a normal
 * answer: it is what a person sees before creating or joining an organization.
 *
 * <p>Listing authorizes nothing: opening one of these organizations is a new request, resolved
 * again by the server against the membership as it is then.
 */
public interface ListMyOrganizationsUseCase
    extends UseCase<AuthenticatedIdentity, List<MyOrganization>> {}
