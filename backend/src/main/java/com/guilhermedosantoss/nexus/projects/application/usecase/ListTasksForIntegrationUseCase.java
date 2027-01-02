package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma página das tarefas de um projeto para uma integração ({@code API-07}), com os filtros da API
 * do navegador. Um projeto que não está na organização responde {@link ProjectNotFoundException}.
 */
public interface ListTasksForIntegrationUseCase
    extends UseCase<IntegrationTasksQuery, KeysetSlice<TaskDetails>> {}
