package com.guilhermedosantoss.nexus.audit.application.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A record that would put anything but a catalog action and a well-shaped identifier in the trail
 * cannot be built (AUD-04): the resource type is always the action's, roles go only with the role
 * change and always in pairs, and a batch is never a role change.
 */
class AuditRecordTest {

  private final TenantContext context =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private final String id = UUID.randomUUID().toString();

  @Test
  void theResourceTypeIsAlwaysTheActions() {
    assertThat(new AuditRecord(context, AuditAction.PROJECT_CREATED, id).resourceType())
        .isEqualTo("project");
    assertThat(new AuditRecords(context, AuditAction.TASK_UNASSIGNED, List.of(id)).resourceType())
        .isEqualTo("task");
  }

  @Test
  void rolesGoOnlyWithTheRoleChangeAndAlwaysInPairs() {
    assertThat(
            AuditRecord.roleChange(
                    context,
                    AuditAction.MEMBERSHIP_ROLE_CHANGED,
                    id,
                    TenantRole.MEMBER,
                    TenantRole.VIEWER)
                .newRole())
        .isEqualTo(TenantRole.VIEWER);
    assertThatThrownBy(() -> new AuditRecord(context, AuditAction.MEMBERSHIP_ROLE_CHANGED, id))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            AuditRecord.roleChange(
                context, AuditAction.PROJECT_CREATED, id, TenantRole.MEMBER, TenantRole.VIEWER))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuditRecord(
                context, AuditAction.MEMBERSHIP_ROLE_CHANGED, id, TenantRole.MEMBER, null, false))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** An action is of the person in the context unless the caller says that nobody did it. */
  @Test
  void onlyARecordThatSaysSoIsOfThePlatform() {
    assertThat(new AuditRecord(context, AuditAction.PAYMENT_CREATED, id).bySystem()).isFalse();
    assertThat(
            AuditRecord.roleChange(
                    context,
                    AuditAction.MEMBERSHIP_ROLE_CHANGED,
                    id,
                    TenantRole.MEMBER,
                    TenantRole.VIEWER)
                .bySystem())
        .isFalse();

    AuditRecord confirmed = AuditRecord.bySystem(context, AuditAction.PAYMENT_CONFIRMED, id);

    assertThat(confirmed.bySystem()).isTrue();
    assertThat(confirmed.context()).isEqualTo(context);
    assertThatThrownBy(() -> AuditRecord.bySystem(context, AuditAction.PAYMENT_CONFIRMED, "x y"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aSensitiveIdentifierOrARoleChangeBatchIsRefused() {
    assertThatThrownBy(
            () -> new AuditRecord(context, AuditAction.INVITATION_CREATED, "ana@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining("ana@example.com");
    assertThatThrownBy(() ->
            new AuditRecords(context, AuditAction.INVITATION_REVOKED, List.of(id, "Ana Souza")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new AuditRecords(context, AuditAction.MEMBERSHIP_ROLE_CHANGED, List.of(id)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuditRecord(context, null, id))
        .isInstanceOf(NullPointerException.class);
  }
}
