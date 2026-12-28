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
 * Wires the summary of an organization ({@code WEB-05}). The number of members comes from {@code
 * organizations} through its use case; no table of that module is read here.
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
