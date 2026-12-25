package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Archives a project from a known version and gives its slot of the plan's quota back, in one
 * transaction (PRJ-04, FR-PRJ-07, UC-PRJ-06). The project stays readable with its history; nothing
 * is deleted. Archiving an archived project changes nothing.
 */
public interface ArchiveProjectUseCase extends UnitUseCase<ArchiveProjectCommand> {}
