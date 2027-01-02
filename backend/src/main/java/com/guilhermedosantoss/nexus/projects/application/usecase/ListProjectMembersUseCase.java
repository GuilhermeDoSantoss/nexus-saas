package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectMembersQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Os participantes de um projeto que quem chama pode ler (PRJ-05), uma página por vez. Quem lê o
 * projeto vê quem trabalha nele; um projeto que quem chama não pode ler responde como ausente.
 */
public interface ListProjectMembersUseCase
    extends UseCase<ListProjectMembersQuery, KeysetSlice<ProjectMember>> {}
