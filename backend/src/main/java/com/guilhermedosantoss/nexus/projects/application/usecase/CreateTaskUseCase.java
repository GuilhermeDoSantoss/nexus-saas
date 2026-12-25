package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Creates a task in an active project (TSK-02, FR-TSK-01): born {@code TODO}, optionally assigned
 * to a participant of the project and with an optional due date, audited as {@code task.created}.
 */
public interface CreateTaskUseCase extends UseCase<CreateTaskCommand, TaskDetails> {}
