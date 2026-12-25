package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * One task of a project the caller may read (TSK-02, FR-TSK-02), with its version. A task of
 * another project, even of the same organization, answers as absent.
 */
public interface GetTaskUseCase extends UseCase<GetTaskQuery, TaskDetails> {}
