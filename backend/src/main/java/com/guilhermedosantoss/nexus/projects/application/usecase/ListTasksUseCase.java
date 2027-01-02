package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma página das tarefas de um projeto que quem chama pode ler (TSK-02, FR-TSK-02), da mais recente
 * à mais antiga, com filtros opcionais de situação e responsável. Um projeto que quem chama não
 * pode ler responde como ausente.
 */
public interface ListTasksUseCase extends UseCase<ListTasksQuery, KeysetSlice<TaskDetails>> {}
