package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Cria uma tarefa num projeto ativo (TSK-02, FR-TSK-01): nasce {@code TODO}, com um participante do
 * projeto como responsável e um prazo, os dois opcionais, e é auditada como {@code task.created}.
 */
public interface CreateTaskUseCase extends UseCase<CreateTaskCommand, TaskDetails> {}
