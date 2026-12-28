package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.DisplayNameDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CountCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CurrentMemberDisplayNames;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultCountCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultListCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultListMembersUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultRemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.IssuedInvitationRevocation;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListMembersUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipEndedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.time.Clock;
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

  /** The size of the collaborators list, which the organization's summary shows (WEB-05). */
  @Bean
  CountCollaboratorsUseCase countCollaboratorsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, MemberDirectory directory) {
    return new DefaultCountCollaboratorsUseCase(guard, transactions, directory);
  }

  /**
   * The batch of current display names other modules show (AUD-03), through the shared contract.
   */
  @Bean
  MemberDisplayNames memberDisplayNames(DisplayNameDirectory displayNames) {
    return new CurrentMemberDisplayNames(displayNames);
  }

  @Bean
  ChangeMemberRoleUseCase changeMemberRoleUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit,
      IssuedInvitationRevocation invitationRevocation,
      MembershipRoleChangedHandler roleChanged) {
    return new DefaultChangeMemberRoleUseCase(
        guard, transactions, memberships, audit, invitationRevocation, roleChanged);
  }

  @Bean
  RemoveMemberUseCase removeMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit,
      IssuedInvitationRevocation invitationRevocation,
      MembershipEndedHandler membershipEnded) {
    return new DefaultRemoveMemberUseCase(
        guard, transactions, memberships, audit, invitationRevocation, membershipEnded);
  }

  /**
   * The revocation of invitations an issuer may no longer grant ({@code GOV-33}), shared by the two
   * operations that can take authority away.
   */
  @Bean
  IssuedInvitationRevocation issuedInvitationRevocation(
      PermissionGuard guard,
      InvitationRepository invitations,
      RecordAuditEventsUseCase audit,
      Clock clock) {
    return new IssuedInvitationRevocation(guard, invitations, audit, clock);
  }
}
