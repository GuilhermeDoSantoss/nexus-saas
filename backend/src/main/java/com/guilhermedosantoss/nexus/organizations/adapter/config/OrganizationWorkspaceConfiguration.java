package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationsOfPrincipalLookup;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultGetOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultListMyOrganizationsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultUpdateOrganizationSettingsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.GetOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListMyOrganizationsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.UpdateOrganizationSettingsUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the person's organizations ({@code ORG-03}): the list through the restricted lookup, and
 * the read and settings change through the tenant transaction, the permission guard of {@code
 * access} and the published audit use case.
 */
@Configuration(proxyBeanMethods = false)
class OrganizationWorkspaceConfiguration {

  @Bean
  ListMyOrganizationsUseCase listMyOrganizationsUseCase(OrganizationsOfPrincipalLookup lookup) {
    return new DefaultListMyOrganizationsUseCase(lookup);
  }

  @Bean
  GetOrganizationUseCase getOrganizationUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      OrganizationRepository organizations) {
    return new DefaultGetOrganizationUseCase(guard, transactions, organizations);
  }

  @Bean
  UpdateOrganizationSettingsUseCase updateOrganizationSettingsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      OrganizationRepository organizations,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit) {
    return new DefaultUpdateOrganizationSettingsUseCase(
        guard, transactions, organizations, memberships, audit);
  }
}
