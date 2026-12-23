package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.DisplayNameDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultListCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultListMembersUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultRemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListMembersUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires member administration ({@code ACC-02}): the use cases of this module, the permission guard
 * of {@code access} through its shared contract, the tenant transaction and the published audit use
 * case, which joins the same transaction.
 */
@Configuration(proxyBeanMethods = false)
class MemberAdministrationConfiguration {

  @Bean
  ListMembersUseCase listMembersUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MemberDirectory directory,
      DisplayNameDirectory displayNames) {
    return new DefaultListMembersUseCase(guard, transactions, directory, displayNames);
  }

  @Bean
  ListCollaboratorsUseCase listCollaboratorsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MemberDirectory directory,
      DisplayNameDirectory displayNames) {
    return new DefaultListCollaboratorsUseCase(guard, transactions, directory, displayNames);
  }

  @Bean
  ChangeMemberRoleUseCase changeMemberRoleUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit) {
    return new DefaultChangeMemberRoleUseCase(guard, transactions, memberships, audit);
  }

  @Bean
  RemoveMemberUseCase removeMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit) {
    return new DefaultRemoveMemberUseCase(guard, transactions, memberships, audit);
  }
}
