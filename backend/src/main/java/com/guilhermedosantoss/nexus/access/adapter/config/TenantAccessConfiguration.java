package com.guilhermedosantoss.nexus.access.adapter.config;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantAccessResolver;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the two decisions of this module behind the contracts of the shared kernel: the tenant
 * access resolver ({@code ISO-06}), on the membership lookup published by {@code organizations},
 * and the permission guard ({@code ACC-01}), on the standard permission matrix.
 *
 * <p>Other modules depend on {@link TenantAccessResolver} and {@link PermissionGuard} only; none of
 * them imports this module. The HTTP edge of the resolver is registered by {@code
 * TenantAccessWebConfiguration}.
 */
@Configuration(proxyBeanMethods = false)
class TenantAccessConfiguration {

  @Bean
  TenantAccessResolver tenantAccessResolver(FindActiveMembershipUseCase findActiveMembership) {
    return new DefaultTenantAccessResolver(findActiveMembership);
  }

  @Bean
  PermissionGuard permissionGuard() {
    return new DefaultPermissionGuard(RolePermissionMatrix.standard());
  }
}
