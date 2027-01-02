package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Um projeto da organização para uma integração ({@code API-07}); um projeto que não existe ou é de
 * outra organização responde a mesma {@link ProjectNotFoundException}.
 */
public interface GetProjectForIntegrationUseCase
    extends UseCase<IntegrationProjectQuery, ProjectDetails> {}
