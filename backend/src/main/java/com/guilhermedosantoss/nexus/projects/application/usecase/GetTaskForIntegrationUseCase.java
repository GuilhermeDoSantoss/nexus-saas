package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * One task of a project for an integration ({@code API-07}). Absent project: {@link
 * ProjectNotFoundException}; task absent or of another project: {@link TaskNotFoundException}.
 */
public interface GetTaskForIntegrationUseCase extends UseCase<IntegrationTaskQuery, TaskDetails> {}
