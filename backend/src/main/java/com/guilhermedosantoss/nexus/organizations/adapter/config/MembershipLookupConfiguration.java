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
 * Monta o que outros módulos perguntam sobre memberships: a consulta em que o resolvedor de acesso
 * à organização se apoia ({@code ISO-06}) e a conferência de papel dentro da transação, das
 * capacidades que têm de agir com o papel que a pessoa ainda tem na confirmação ({@code PRJ-01}).
 *
 * <p>Só os casos de uso são para outros módulos: {@link FindActiveMembershipUseCase}, {@link
 * LockMembershipRoleUseCase} e {@link LockMemberPairUseCase}. Nenhuma rota HTTP os expõe.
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
