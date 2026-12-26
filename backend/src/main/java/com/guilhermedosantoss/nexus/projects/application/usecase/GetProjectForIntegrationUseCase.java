package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * One project of the organization for an integration ({@code API-07}); a project that does not
 * exist or belongs to another organization answers the same {@link ProjectNotFoundException}.
 */
public interface GetProjectForIntegrationUseCase
    extends UseCase<IntegrationProjectQuery, ProjectDetails> {}
