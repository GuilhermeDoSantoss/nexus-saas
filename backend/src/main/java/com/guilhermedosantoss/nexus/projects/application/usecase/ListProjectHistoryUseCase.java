package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectHistoryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * O histórico de um projeto (PRJ-06, FR-PRJ-09): criação, alterações, arquivamento e quem entrou e
 * saiu, em ordem cronológica, com autor e data. OWNER e ADMIN leem o de qualquer projeto, MANAGER o
 * dos projetos de que participa, MEMBER e VIEWER nenhum.
 */
public interface ListProjectHistoryUseCase
    extends UseCase<ListProjectHistoryQuery, KeysetSlice<ProjectHistoryEntry>> {}
