package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetOrganizationSummaryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.OrganizationSummary;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Os números com que o painel de uma organização abre ({@code WEB-05}, {@code GOV-41}): projetos
 * ativos, tarefas por situação, tarefas atrasadas e membros ativos, cada um limitado ao que quem
 * chama pode ler.
 *
 * <p>Todo papel pode perguntar. OWNER e ADMIN recebem a organização inteira; MANAGER, MEMBER e
 * VIEWER recebem os projetos de que participam, e a resposta diz qual dos dois é. O uso do plano e
 * a atividade recente não estão aqui: têm leituras e permissões próprias ({@code ENT-05}, {@code
 * AUD-03}).
 */
public interface GetOrganizationSummaryUseCase
    extends UseCase<GetOrganizationSummaryQuery, OrganizationSummary> {}
