package com.guilhermedosantoss.nexus.access.adapter.config;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantAccessResolver;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the tenant access resolver ({@code ISO-06}): the implementation in this module behind the
 * contract of the shared kernel, on the membership lookup published by {@code organizations}.
 *
 * <p>Other modules depend on {@link TenantAccessResolver} only; none of them imports this module.
 * The HTTP edge of the resolver is registered by {@code TenantAccessWebConfiguration}.
 */
@Configuration(proxyBeanMethods = false)
class TenantAccessConfiguration {

  @Bean
  TenantAccessResolver tenantAccessResolver(FindActiveMembershipUseCase findActiveMembership) {
    return new DefaultTenantAccessResolver(findActiveMembership);
  }
}
