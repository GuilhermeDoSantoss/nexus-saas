package com.guilhermedosantoss.nexus.access.adapter.config;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultIntegrationAccessResolver;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultSystemTenantAccess;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantAccessResolver;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantJoining;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantProvisioning;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindInvitationByTokenHashUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.IntegrationAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantJoining;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the decisions of this module behind the contracts of the shared kernel: the tenant access
 * resolver ({@code ISO-06}), on the membership lookup published by {@code organizations}, its
 * integration counterpart ({@code IAM-05}), on the service principal links of the same module, and
 * the permission guard ({@code ACC-01}), on the standard permission matrix.
 *
 * <p>Other modules depend only on the shared contracts wired here ({@link TenantAccessResolver},
 * {@link IntegrationAccessResolver}, {@link PermissionGuard}, {@link TenantProvisioning}, {@link
 * TenantJoining} and {@link SystemTenantAccess}); none of them imports this module. The HTTP edge
 * of the resolver is registered by {@code TenantAccessWebConfiguration}.
 */
@Configuration(proxyBeanMethods = false)
class TenantAccessConfiguration {

  @Bean
  TenantAccessResolver tenantAccessResolver(FindActiveMembershipUseCase findActiveMembership) {
    return new DefaultTenantAccessResolver(findActiveMembership);
  }

  /** The machine counterpart: integration requests resolved through service principal links. */
  @Bean
  IntegrationAccessResolver integrationAccessResolver(FindServicePrincipalLinkUseCase findLink) {
    return new DefaultIntegrationAccessResolver(findLink);
  }

  /**
   * The only producer of a tenant context without a membership: one transaction for a newly
   * generated organization, used by provisioning (ORG-02).
   */
  @Bean
  TenantProvisioning tenantProvisioning(TenantTransactionRunner transactions) {
    return new DefaultTenantProvisioning(transactions);
  }

  /**
   * The only producer of a tenant context for someone not yet a member: one transaction in the
   * organization of the invitation whose token hash is given (ACC-04).
   */
  @Bean
  TenantJoining tenantJoining(
      FindInvitationByTokenHashUseCase findInvitation, TenantTransactionRunner transactions) {
    return new DefaultTenantJoining(findInvitation, transactions);
  }

  /** The context of the platform's own routines, with nobody behind it (PAY-06). */
  @Bean
  SystemTenantAccess systemTenantAccess() {
    return new DefaultSystemTenantAccess();
  }

  @Bean
  PermissionGuard permissionGuard() {
    return new DefaultPermissionGuard(RolePermissionMatrix.standard());
  }
}
