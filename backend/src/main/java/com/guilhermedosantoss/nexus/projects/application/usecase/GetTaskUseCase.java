package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma tarefa de um projeto que quem chama pode ler (TSK-02, FR-TSK-02), com a versão dela. Uma
 * tarefa de outro projeto, mesmo da mesma organização, responde como ausente.
 */
public interface GetTaskUseCase extends UseCase<GetTaskQuery, TaskDetails> {}
