package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma página de todos os projetos da organização, do mais recente ao mais antigo, para uma
 * integração ({@code API-07}). A integração age pela organização, então lê o que OWNER e ADMIN
 * leem: todos os projetos, ativos e arquivados. O que ela pode chamar foi decidido pelo scope
 * ({@code projects:read}), e em qual organização, pelo vínculo, os dois antes de este caso de uso
 * rodar.
 */
public interface ListProjectsForIntegrationUseCase
    extends UseCase<IntegrationProjectsQuery, ProjectPage> {}
