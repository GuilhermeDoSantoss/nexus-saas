package com.guilhermedosantoss.nexus.projects.adapter.config;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultGetProjectForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultGetTaskForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultListProjectsForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultListTasksForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetProjectForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetTaskForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectsForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListTasksForIntegrationUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the reads of the integration API ({@code API-07}). They receive only the read-only
 * integration transaction port, never the read-write tenant runner, so none of them can write.
 */
@Configuration(proxyBeanMethods = false)
class IntegrationReadsConfiguration {

  @Bean
  ListProjectsForIntegrationUseCase listProjectsForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects) {
    return new DefaultListProjectsForIntegrationUseCase(transactions, projects);
  }

  @Bean
  GetProjectForIntegrationUseCase getProjectForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects) {
    return new DefaultGetProjectForIntegrationUseCase(transactions, projects);
  }

  @Bean
  ListTasksForIntegrationUseCase listTasksForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects, TaskQueries tasks) {
    return new DefaultListTasksForIntegrationUseCase(transactions, projects, tasks);
  }

  @Bean
  GetTaskForIntegrationUseCase getTaskForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects, TaskQueries tasks) {
    return new DefaultGetTaskForIntegrationUseCase(transactions, projects, tasks);
  }
}
