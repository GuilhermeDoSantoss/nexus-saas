package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Default {@link RecordAuditEventUseCase}: builds the event from the record, with the identity of
 * the tenant context as the actor, or nobody when the platform did it by itself, and appends it.
 * Deliberately without a transaction runner: the transaction must be the caller's, which {@link
 * AuditTrail} enforces.
 */
public final class DefaultRecordAuditEventUseCase implements RecordAuditEventUseCase {

  private final AuditTrail trail;

  public DefaultRecordAuditEventUseCase(AuditTrail trail) {
    this.trail = Objects.requireNonNull(trail, "trail");
  }

  @Override
  public void execute(AuditRecord record) {
    Objects.requireNonNull(record, "record");
    trail.append(
        new AuditEvent(
            record.context().tenantId(),
            UUID.randomUUID(),
            record.bySystem() ? Optional.empty() : Optional.of(record.context().identityId()),
            record.action().code(),
            record.resourceType(),
            record.resourceId(),
            record.previousRole(),
            record.newRole()));
  }
}
