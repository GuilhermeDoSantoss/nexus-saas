package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Arquiva um projeto a partir de uma versão conhecida e devolve a vaga dele na quota do plano, numa
 * transação só (PRJ-04, FR-PRJ-07, UC-PRJ-06). O projeto continua podendo ser lido, com o histórico
 * dele; nada é apagado. Arquivar um projeto já arquivado não muda nada.
 */
public interface ArchiveProjectUseCase extends UnitUseCase<ArchiveProjectCommand> {}
