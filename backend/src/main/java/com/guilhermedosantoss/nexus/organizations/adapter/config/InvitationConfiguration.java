package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationTokenLookup;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationStatusLock;
import com.guilhermedosantoss.nexus.organizations.application.usecase.AcceptInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultAcceptInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultCreateInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindInvitationByTokenHashUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultListInvitationsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultRevokeInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindInvitationByTokenHashUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListInvitationsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RevokeInvitationUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantJoining;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires invitations ({@code ACC-03}) and their acceptance ({@code ACC-04}): the use cases of this
 * module, the permission guard of {@code access} through its shared contract, the tenant
 * transaction, the published audit use case, which joins the same transaction, and the application
 * clock, so the seven-day validity is computed and checked from one injectable source of time.
 */
@Configuration(proxyBeanMethods = false)
class InvitationConfiguration {

  @Bean
  CreateInvitationUseCase createInvitationUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      InvitationRepository invitations,
      RecordAuditEventUseCase audit,
      Clock clock) {
    return new DefaultCreateInvitationUseCase(
        guard, transactions, memberships, invitations, audit, clock);
  }

  @Bean
  RevokeInvitationUseCase revokeInvitationUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      InvitationRepository invitations,
      RecordAuditEventUseCase audit,
      Clock clock) {
    return new DefaultRevokeInvitationUseCase(
        guard, transactions, memberships, invitations, audit, clock);
  }

  @Bean
  ListInvitationsUseCase listInvitationsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      InvitationRepository invitations,
      Clock clock) {
    return new DefaultListInvitationsUseCase(guard, transactions, invitations, clock);
  }

  @Bean
  FindInvitationByTokenHashUseCase findInvitationByTokenHashUseCase(InvitationTokenLookup lookup) {
    return new DefaultFindInvitationByTokenHashUseCase(lookup);
  }

  @Bean
  AcceptInvitationUseCase acceptInvitationUseCase(
      TenantJoining joining,
      MembershipRepository memberships,
      InvitationRepository invitations,
      OrganizationStatusLock organizations,
      PermissionGuard guard,
      RecordAuditEventUseCase audit,
      Clock clock) {
    return new DefaultAcceptInvitationUseCase(
        joining, memberships, invitations, organizations, guard, audit, clock);
  }
}
