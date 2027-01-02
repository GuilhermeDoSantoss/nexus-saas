package com.guilhermedosantoss.nexus.audit.domain.event;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O vocabulário da auditoria é fechado e só leva identificadores: texto livre é recusado de saída.
 */
class AuditEventTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId ACTOR = new IdentityId(UUID.randomUUID());

  @ParameterizedTest
  @ValueSource(strings = {"organization.provisioned", "member.role_changed", "a.b.c"})
  void dottedLowerCaseActionsAreAccepted(String action) {
    assertThatCode(() -> event(action, "organization", UUID.randomUUID().toString()))
        .doesNotThrowAnyException();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "provisioned",
        "Organization.Provisioned",
        "organization provisioned",
        "organization.",
        ".provisioned",
        "organization.provisioned by alice@example.com",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.bbb"
      })
  void anythingElseAsActionIsRefused(String action) {
    assertThatThrownBy(() -> event(action, "organization", UUID.randomUUID().toString()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "Organization", "organization.member", "org anization"})
  void theResourceTypeIsOneLowerCaseWord(String type) {
    assertThatThrownBy(() -> event("organization.provisioned", type, UUID.randomUUID().toString()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "two words",
        "name=<script>",
        "line\nbreak",
        "id",
        "ana@example.com",
        "A2B3C4D5-0000-4000-8000-000000000000",
        "a2b3c4d5-0000-4000-8000-000000000000:",
        "a2b3c4d5-0000-4000-8000-000000000000:x"
      })
  void theResourceIdIsABoundedTokenWithoutSpaces(String id) {
    assertThatThrownBy(() -> event("organization.provisioned", "organization", id))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> event("organization.provisioned", "organization", "x".repeat(129)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static AuditEvent event(String action, String type, String id) {
    return new AuditEvent(TENANT, UUID.randomUUID(), ACTOR, action, type, id);
  }

  /**
   * Uma mudança de papel leva os dois papéis, nunca um só, nunca o mesmo duas vezes; os outros
   * eventos não levam nenhum.
   */
  @Test
  void aRoleChangeCarriesTwoDifferentRolesOrNone() {
    assertThatCode(() ->
            new AuditEvent(
                TENANT,
                UUID.randomUUID(),
                Optional.of(ACTOR),
                "membership.role_changed",
                "membership",
                ACTOR.toString(),
                TenantRole.MEMBER,
                TenantRole.ADMIN))
        .doesNotThrowAnyException();
    assertThatCode(() -> event("membership.removed", "membership", ACTOR.toString()))
        .doesNotThrowAnyException();
    assertThatThrownBy(() ->
            new AuditEvent(
                TENANT,
                UUID.randomUUID(),
                Optional.of(ACTOR),
                "membership.role_changed",
                "membership",
                ACTOR.toString(),
                TenantRole.MEMBER,
                null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuditEvent(
                TENANT,
                UUID.randomUUID(),
                Optional.of(ACTOR),
                "membership.role_changed",
                "membership",
                ACTOR.toString(),
                TenantRole.OWNER,
                TenantRole.OWNER))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
