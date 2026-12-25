package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Assigns an active member of the organization to an active project (PRJ-05, FR-PRJ-06, UC-PRJ-05).
 * The assignment is what lets a MANAGER, MEMBER or VIEWER see and work on the project. Assigning
 * someone already assigned changes nothing.
 */
public interface AssignProjectMemberUseCase extends UnitUseCase<ProjectMemberCommand> {}
