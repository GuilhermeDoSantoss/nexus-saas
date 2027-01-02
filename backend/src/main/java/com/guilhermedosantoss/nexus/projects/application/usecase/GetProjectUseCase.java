package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Um projeto da organização de quem chama, com a versão dele (PRJ-02, FR-PRJ-04). Um projeto que
 * quem chama não pode ler responde exatamente como um que não existe.
 */
public interface GetProjectUseCase extends UseCase<GetProjectQuery, ProjectDetails> {}
