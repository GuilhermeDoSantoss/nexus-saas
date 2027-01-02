package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Muda os detalhes, a situação ou o responsável de uma tarefa numa requisição só (TSK-03,
 * FR-TSK-03, FR-TSK-04), com a precondição {@code If-Match} de {@code API-04}. Devolve a tarefa
 * como gravada, com a nova versão, ou como estava quando a requisição não muda nada.
 */
public interface UpdateTaskUseCase extends UseCase<UpdateTaskCommand, TaskDetails> {}
