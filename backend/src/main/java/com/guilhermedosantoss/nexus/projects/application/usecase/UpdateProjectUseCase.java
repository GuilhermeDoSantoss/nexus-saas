package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Revê o nome e a descrição de um projeto a partir de uma versão conhecida (PRJ-03, FR-PRJ-05) e
 * devolve o projeto como ficou gravado. Nunca toca a quota do plano.
 */
public interface UpdateProjectUseCase extends UseCase<UpdateProjectCommand, ProjectDetails> {}
