package com.guilhermedosantoss.nexus.shared.application.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A context without a tenant or without an actor must be impossible to build. */
class TenantContextTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId IDENTITY = new IdentityId(UUID.randomUUID());

  @Test
  void carriesTheTenantAndTheActor() {
    TenantContext context = new TenantContext(TENANT, IDENTITY);

    assertThat(context.tenantId()).isEqualTo(TENANT);
    assertThat(context.identityId()).isEqualTo(IDENTITY);
  }

  @Test
  void requiresBothComponents() {
    assertThatNullPointerException().isThrownBy(() -> new TenantContext(null, IDENTITY));
    assertThatNullPointerException().isThrownBy(() -> new TenantContext(TENANT, null));
  }
}
