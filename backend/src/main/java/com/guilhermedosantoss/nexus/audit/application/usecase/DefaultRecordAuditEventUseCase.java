package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * O {@link RecordAuditEventUseCase} padrão: monta o evento a partir do registro, com a identidade
 * do contexto de tenant como autor, ou ninguém quando a plataforma fez sozinha, e o acrescenta. Não
 * recebe quem roda transações, de propósito: a transação tem de ser a de quem chama, o que {@link
 * AuditTrail} impõe.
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
