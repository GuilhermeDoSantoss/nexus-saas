package com.guilhermedosantoss.nexus.projects.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.application.usecase.ArchiveProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.AssignProjectMemberUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultArchiveProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultAssignProjectMemberUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultCreateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultGetProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultListProjectMembersUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultListProjectsUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultUnassignProjectMemberUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.DefaultUpdateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectMembersUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectsUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ReleaseAssignmentsOnMembershipEnd;
import com.guilhermedosantoss.nexus.projects.application.usecase.ReleaseTasksOnRoleChange;
import com.guilhermedosantoss.nexus.projects.application.usecase.UnassignProjectMemberUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.UpdateProjectUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipEndedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the project use cases (PRJ-01 to PRJ-05). They depend on other modules only through their
 * use cases: the quota of {@code entitlements} (creation and archiving), the membership checks of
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
  ListProjectMembersUseCase listProjectMembersUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectQueries queries,
      ProjectAssignments assignments) {
    return new DefaultListProjectMembersUseCase(guard, transactions, queries, assignments);
  }

  @Bean
  AssignProjectMemberUseCase assignProjectMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions revisions,
      ProjectAssignments assignments,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    return new DefaultAssignProjectMemberUseCase(
        guard, transactions, revisions, assignments, memberPair, membershipRole, audit);
  }

  @Bean
  UnassignProjectMemberUseCase unassignProjectMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions revisions,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    return new DefaultUnassignProjectMemberUseCase(
        guard, transactions, revisions, assignments, tasks, memberPair, membershipRole, audit);
  }

  /**
   * The project side of a member leaving the organization (GOV-05 Q6): {@code organizations} calls
   * it through the {@code shared} contract, inside the removal's transaction.
   */
  @Bean
  MembershipEndedHandler membershipEndedHandler(
      ProjectAssignments assignments, TaskStore tasks, RecordAuditEventUseCase audit) {
    return new ReleaseAssignmentsOnMembershipEnd(assignments, tasks, audit);
  }

  @Bean
  MembershipRoleChangedHandler membershipRoleChangedHandler(
      PermissionGuard guard, TaskStore tasks, RecordAuditEventUseCase audit) {
    return new ReleaseTasksOnRoleChange(guard, tasks, audit);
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
