package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * A page of a project's tasks for an integration ({@code API-07}), with the browser API's filters.
 * A project absent from the organization answers {@link ProjectNotFoundException}.
 */
public interface ListTasksForIntegrationUseCase
    extends UseCase<IntegrationTasksQuery, KeysetSlice<TaskDetails>> {}
