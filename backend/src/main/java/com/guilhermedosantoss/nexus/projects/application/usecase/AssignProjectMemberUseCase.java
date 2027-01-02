package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Coloca um membro ativo da organização num projeto ativo (PRJ-05, FR-PRJ-06, UC-PRJ-05). É a
 * participação que permite a um MANAGER, MEMBER ou VIEWER ver o projeto e trabalhar nele, conforme
 * o papel. Colocar quem já participa não muda nada.
 */
public interface AssignProjectMemberUseCase extends UnitUseCase<ProjectMemberCommand> {}
