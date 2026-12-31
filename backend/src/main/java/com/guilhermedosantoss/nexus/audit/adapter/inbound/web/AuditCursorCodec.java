package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ClientInstant;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * O cursor opaco da consulta à trilha de auditoria (AUD-03, {@code API-02}): a hora do último
 * evento mostrado ({@link ClientInstant}), o identificador dele e a impressão digital da
 * organização e de todos os filtros. Tipo {@code audit}.
 *
 * <p>A impressão digital ({@link CursorScope}) faz um cursor reaproveitado com outros filtros, ou
 * em outra organização, falhar com {@code 400 audit.invalid_cursor} em vez de posicionar em
 * silêncio uma lista diferente.
 */
final class AuditCursorCodec {

  private static final String KIND = "audit";

  private AuditCursorCodec() {}

  static String encode(AuditCursor cursor, TenantId tenantId, AuditFilter filter) {
    return OpaqueCursor.encode(
        KIND,
        List.of(
            ClientInstant.toMicros(cursor.occurredAt()),
            cursor.id().toString(),
            fingerprint(tenantId, filter)));
  }

  /**
   * @throws InvalidAuditCursorException quando o cursor não é desta lista ou não guarda uma posição
   */
  static AuditCursor decode(String cursor, TenantId tenantId, AuditFilter filter) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidAuditCursorException::new);
    if (!fields.get(2).equals(fingerprint(tenantId, filter))) {
      throw new InvalidAuditCursorException();
    }
    try {
      return new AuditCursor(
          ClientInstant.ofMicros(fields.get(0)).orElseThrow(InvalidAuditCursorException::new),
          UUID.fromString(fields.get(1)));
    } catch (IllegalArgumentException notAnIdentifier) {
      throw new InvalidAuditCursorException();
    }
  }

  // Todos os filtros entram na impressão, com "*" no lugar do ausente. Os valores já estão nos
  // formatos fechados ou são horas ISO, então o separador não aparece dentro deles.
  private static String fingerprint(TenantId tenantId, AuditFilter filter) {
    return CursorScope.fingerprint(
        tenantId.toString(),
        filter.action().orElse("*"),
        filter.resourceType().orElse("*"),
        filter.resourceId().orElse("*"),
        filter.from().map(Instant::toString).orElse("*"),
        filter.to().map(Instant::toString).orElse("*"));
  }
}
