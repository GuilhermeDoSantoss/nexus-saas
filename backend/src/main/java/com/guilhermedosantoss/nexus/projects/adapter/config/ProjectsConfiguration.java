package com.guilhermedosantoss.nexus.projects.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.usecase.ArchiveProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultArchiveProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultCreateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultGetProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultListProjectsUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultUpdateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectsUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.UpdateProjectUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the project use cases (PRJ-01 to PRJ-04). They depend on other modules only through their
 * use cases: the quota of {@code entitlements} (creation and archiving), the membership check of
 * {@code organizations} and the trail of {@code audit}.
 */
@Configuration(proxyBeanMethods = false)
class ProjectsConfiguration {

  @Bean
  CreateProjectUseCase createProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ReserveProjectSlotUseCase quota,
      LockMembershipRoleUseCase membershipRole,
      ProjectRepository projects,
      RecordAuditEventUseCase audit) {
    return new DefaultCreateProjectUseCase(
        guard, transactions, quota, membershipRole, projects, audit);
  }

  @Bean
  ListProjectsUseCase listProjectsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, ProjectQueries queries) {
    return new DefaultListProjectsUseCase(guard, transactions, queries);
  }

  @Bean
  GetProjectUseCase getProjectUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, ProjectQueries queries) {
    return new DefaultGetProjectUseCase(guard, transactions, queries);
  }

  @Bean
  ArchiveProjectUseCase archiveProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      LockProjectQuotaUseCase lockQuota,
      ReleaseProjectSlotUseCase releaseSlot,
      ProjectRevisions revisions,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    return new DefaultArchiveProjectUseCase(
        guard, transactions, lockQuota, releaseSlot, revisions, membershipRole, audit);
  }

  @Bean
  UpdateProjectUseCase updateProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions revisions,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    return new DefaultUpdateProjectUseCase(guard, transactions, revisions, membershipRole, audit);
  }
}
