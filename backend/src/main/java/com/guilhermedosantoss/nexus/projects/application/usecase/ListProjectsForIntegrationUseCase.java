package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * A page of every project of the organization, newest first, for an integration ({@code API-07}).
 * The integration acts for the organization, so it reads what OWNER and ADMIN read: all projects,
 * active and archived. What it may call was decided by the scope ({@code projects:read}) and which
 * organization by the link, both before this use case runs.
 */
public interface ListProjectsForIntegrationUseCase
    extends UseCase<IntegrationProjectsQuery, ProjectPage> {}
