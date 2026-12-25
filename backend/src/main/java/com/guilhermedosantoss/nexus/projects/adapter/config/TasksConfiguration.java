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
 * Wires the task use cases (TSK-02, TSK-03). They depend on other modules only through their use
 * cases: the membership locks of {@code organizations} and the trail of {@code audit}.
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
