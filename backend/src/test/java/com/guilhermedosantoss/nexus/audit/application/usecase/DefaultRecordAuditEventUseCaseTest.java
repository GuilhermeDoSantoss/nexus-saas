package com.guilhermedosantoss.nexus.audit.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The actor and the organization of an event always come from the tenant context. */
class DefaultRecordAuditEventUseCaseTest {

  private final List<AuditEvent> appended = new ArrayList<>();
  private final RecordAuditEventUseCase useCase =
      new DefaultRecordAuditEventUseCase(
          new AuditTrail() {
            @Override
            public void append(AuditEvent event) {
              appended.add(event);
            }

            @Override
            public void appendAll(List<AuditEvent> events) {
              throw new AssertionError("a single record is never appended as a batch");
            }
          });

  @Test
  void theEventBelongsToTheContextsOrganizationAndActor() {
    TenantContext context =
        new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));

    String resource = UUID.randomUUID().toString();
    useCase.execute(new AuditRecord(context, AuditAction.ORGANIZATION_PROVISIONED, resource));

    assertThat(appended).hasSize(1);
    AuditEvent event = appended.get(0);
    assertThat(event.tenantId()).isEqualTo(context.tenantId());
    assertThat(event.actor()).contains(context.identityId());
    assertThat(event.action()).isEqualTo("organization.provisioned");
    assertThat(event.resourceType()).isEqualTo("organization");
    assertThat(event.resourceId()).isEqualTo(resource);
  }

  /** The person in the context did not do it, so the event does not name them. */
  @Test
  void anActionOfThePlatformHasNoActor() {
    TenantContext context =
        new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));

    useCase.execute(
        AuditRecord.bySystem(context, AuditAction.PAYMENT_CONFIRMED, UUID.randomUUID().toString()));

    assertThat(appended).hasSize(1);
    assertThat(appended.get(0).tenantId()).isEqualTo(context.tenantId());
    assertThat(appended.get(0).actor()).isEmpty();
  }

  @Test
  void anInvalidRecordAppendsNothing() {
    TenantContext context =
        new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));

    assertThatThrownBy(() ->
            useCase.execute(
                new AuditRecord(context, AuditAction.ORGANIZATION_PROVISIONED, "free text")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuditRecord(
                null, AuditAction.ORGANIZATION_PROVISIONED, UUID.randomUUID().toString()))
        .isInstanceOf(NullPointerException.class);
    assertThat(appended).isEmpty();
  }
}
