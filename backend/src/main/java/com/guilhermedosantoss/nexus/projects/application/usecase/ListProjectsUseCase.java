package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma página dos projetos da organização de quem chama que ele pode ler (PRJ-02, FR-PRJ-03): todo
 * projeto para um papel que a matriz deixa ler a organização, só os de que participa para os
 * outros. Ler nunca muda nada, nem a quota.
 */
public interface ListProjectsUseCase extends UseCase<ListProjectsQuery, ProjectPage> {}
