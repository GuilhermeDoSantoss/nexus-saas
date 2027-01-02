package com.guilhermedosantoss.nexus.projects.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.usecase.CountCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.WorkIndicatorQueries;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultGetOrganizationSummaryUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetOrganizationSummaryUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Monta o resumo de uma organização ({@code WEB-05}). O número de membros vem de {@code
 * organizations}, pelo caso de uso dele; nenhuma tabela daquele módulo é lida aqui.
 */
@Configuration(proxyBeanMethods = false)
class OrganizationSummaryConfiguration {

  @Bean
  GetOrganizationSummaryUseCase getOrganizationSummaryUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      WorkIndicatorQueries queries,
      CountCollaboratorsUseCase collaborators) {
    return new DefaultGetOrganizationSummaryUseCase(guard, transactions, queries, collaborators);
  }
}
