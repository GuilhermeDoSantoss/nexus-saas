package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipLock;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultLockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultLockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires what other modules ask about memberships: the lookup the tenant access resolver relies on
 * ({@code ISO-06}), and the in-transaction role check of capabilities that must act with the role
 * still held at commit ({@code PRJ-01}).
 *
 * <p>Only the use cases are meant for other modules, through {@link FindActiveMembershipUseCase}
 * and {@link LockMembershipRoleUseCase} and {@link LockMemberPairUseCase}. No HTTP route exposes
 * them.
 */
@Configuration(proxyBeanMethods = false)
class MembershipLookupConfiguration {

  @Bean
  FindActiveMembershipUseCase findActiveMembershipUseCase(ActiveMembershipLookup lookup) {
    return new DefaultFindActiveMembershipUseCase(lookup);
  }

  @Bean
  LockMembershipRoleUseCase lockMembershipRoleUseCase(MembershipLock memberships) {
    return new DefaultLockMembershipRoleUseCase(memberships);
  }

  @Bean
  LockMemberPairUseCase lockMemberPairUseCase(MembershipLock memberships) {
    return new DefaultLockMemberPairUseCase(memberships);
  }
}
