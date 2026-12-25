package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * One project of the caller's organization, with its version (PRJ-02, FR-PRJ-04). A project the
 * caller may not read answers exactly like one that does not exist.
 */
public interface GetProjectUseCase extends UseCase<GetProjectQuery, ProjectDetails> {}
