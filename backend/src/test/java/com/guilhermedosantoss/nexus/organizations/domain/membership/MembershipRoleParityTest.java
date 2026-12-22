package com.guilhermedosantoss.nexus.organizations.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * The membership role of {@code organizations} and the role of the authorization contract name the
 * same five roles ({@code ISO-06}).
 *
 * <p>The two types are kept apart on purpose (the domain of a module stays private), and the lookup
 * maps stored values to the contract explicitly. A role added on one side only would be unreadable
 * by the resolver, which fails closed; this test makes the divergence visible at build time
 * instead.
 */
class MembershipRoleParityTest {

  @Test
  void bothTypesNameTheSameRolesInTheSameOrder() {
    assertThat(Arrays.stream(MembershipRole.values()).map(Enum::name))
        .containsExactlyElementsOf(Arrays.stream(TenantRole.values()).map(Enum::name).toList());
  }
}
