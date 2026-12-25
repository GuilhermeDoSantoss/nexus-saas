package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * A page of the tasks of a project the caller may read (TSK-02, FR-TSK-02), newest first, with
 * optional status and assignee filters. A project the caller may not read answers as absent.
 */
public interface ListTasksUseCase extends UseCase<ListTasksQuery, KeysetSlice<TaskDetails>> {}
