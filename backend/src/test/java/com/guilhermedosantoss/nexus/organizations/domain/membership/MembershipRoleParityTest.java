package com.guilhermedosantoss.nexus.organizations.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * O papel da membership de {@code organizations} e o papel do contrato de autorização nomeiam os
 * mesmos cinco papéis ({@code ISO-06}).
 *
 * <p>Os dois tipos são mantidos separados de propósito (o domínio de um módulo é privado), e a
 * consulta converte explicitamente os valores gravados para o contrato. Um papel acrescentado só de
 * um lado não poderia ser lido pelo resolvedor, que o recusaria por segurança; este teste torna a
 * divergência visível no build.
 */
class MembershipRoleParityTest {

  @Test
  void bothTypesNameTheSameRolesInTheSameOrder() {
    assertThat(Arrays.stream(MembershipRole.values()).map(Enum::name))
        .containsExactlyElementsOf(Arrays.stream(TenantRole.values()).map(Enum::name).toList());
  }
}
