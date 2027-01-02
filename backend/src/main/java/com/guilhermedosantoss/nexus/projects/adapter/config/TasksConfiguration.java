package com.guilhermedosantoss.nexus.projects.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateTaskUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultCreateTaskUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultGetTaskUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultListTasksUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultUpdateTaskUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetTaskUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListTasksUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.UpdateTaskUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Monta os casos de uso das tarefas (TSK-02, TSK-03). Eles só dependem de outros módulos pelos
 * casos de uso deles: os locks de membership de {@code organizations} e a trilha de {@code audit}.
 */
@Configuration(proxyBeanMethods = false)
class TasksConfiguration {

  @Bean
  CreateTaskUseCase createTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions projects,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    return new DefaultCreateTaskUseCase(
        guard, transactions, projects, assignments, tasks, memberPair, membershipRole, audit);
  }

  @Bean
  UpdateTaskUseCase updateTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions projects,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      RecordAuditEventUseCase audit) {
    return new DefaultUpdateTaskUseCase(
        guard, transactions, projects, assignments, tasks, memberPair, audit);
  }

  @Bean
  ListTasksUseCase listTasksUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectQueries projects,
      TaskQueries tasks) {
    return new DefaultListTasksUseCase(guard, transactions, projects, tasks);
  }

  @Bean
  GetTaskUseCase getTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectQueries projects,
      TaskQueries tasks) {
    return new DefaultGetTaskUseCase(guard, transactions, projects, tasks);
  }
}
