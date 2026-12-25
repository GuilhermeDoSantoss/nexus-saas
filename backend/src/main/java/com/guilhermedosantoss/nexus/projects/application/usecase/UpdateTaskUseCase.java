package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Changes a task's details, status or assignee in one request (TSK-03, FR-TSK-03, FR-TSK-04), with
 * the {@code If-Match} precondition of {@code API-04}. Returns the task as stored with its new
 * version, or as it was when the request changes nothing.
 */
public interface UpdateTaskUseCase extends UseCase<UpdateTaskCommand, TaskDetails> {}
