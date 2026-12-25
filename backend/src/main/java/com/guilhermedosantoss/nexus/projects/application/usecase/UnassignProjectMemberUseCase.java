package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Removes a member's assignment to an active project (PRJ-05, UC-PRJ-05 A4). The member stops
 * seeing the project at the next request unless its role reads every project. Removing an
 * assignment that does not exist changes nothing.
 */
public interface UnassignProjectMemberUseCase extends UnitUseCase<ProjectMemberCommand> {}
