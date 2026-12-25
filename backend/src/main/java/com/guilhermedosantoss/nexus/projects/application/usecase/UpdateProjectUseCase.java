package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Revises the name and the description of a project from a known version (PRJ-03, FR-PRJ-05), and
 * returns the project as stored afterwards. Never touches the plan's quota.
 */
public interface UpdateProjectUseCase extends UseCase<UpdateProjectCommand, ProjectDetails> {}
