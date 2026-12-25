package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * One page of the projects of the caller's organization that the caller may read (PRJ-02,
 * FR-PRJ-03): every project for a role the matrix lets read the organization, only assigned
 * projects for the others. Reading never changes anything, quota included.
 */
public interface ListProjectsUseCase extends UseCase<ListProjectsQuery, ProjectPage> {}
