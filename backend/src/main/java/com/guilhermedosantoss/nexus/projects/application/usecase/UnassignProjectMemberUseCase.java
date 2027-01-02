package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Retira a participação de um membro num projeto ativo (PRJ-05, UC-PRJ-05 A4). O membro deixa de
 * ver o projeto na próxima requisição, a menos que o papel dele leia todo projeto. Retirar uma
 * participação que não existe não muda nada.
 */
public interface UnassignProjectMemberUseCase extends UnitUseCase<ProjectMemberCommand> {}
