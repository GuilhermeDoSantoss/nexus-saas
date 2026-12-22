package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the membership lookup that the tenant access resolver relies on ({@code ISO-06}).
 *
 * <p>Only the use case is meant for other modules, through {@link FindActiveMembershipUseCase}. No
 * HTTP route exposes it.
 */
@Configuration(proxyBeanMethods = false)
class MembershipLookupConfiguration {

  @Bean
  FindActiveMembershipUseCase findActiveMembershipUseCase(ActiveMembershipLookup lookup) {
    return new DefaultFindActiveMembershipUseCase(lookup);
  }
}
