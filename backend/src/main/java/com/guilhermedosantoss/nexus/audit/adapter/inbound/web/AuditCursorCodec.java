package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * The opaque cursor of the audit trail query (AUD-03, {@code API-02}): the time of the last event
 * shown in epoch microseconds (the database's precision), its identifier, and a fingerprint of the
 * organization and of every filter. Kind {@code audit}.
 *
 * <p>The fingerprint ({@link CursorScope}) makes a cursor reused with other filters, or in another
 * organization, fail with {@code 400 audit.invalid_cursor} instead of silently positioning a
 * different list.
 */
final class AuditCursorCodec {

  private static final String KIND = "audit";

  private AuditCursorCodec() {}

  static String encode(AuditCursor cursor, TenantId tenantId, AuditFilter filter) {
    long micros = ChronoUnit.MICROS.between(Instant.EPOCH, cursor.occurredAt());
    return OpaqueCursor.encode(
        KIND,
        List.of(Long.toString(micros), cursor.id().toString(), fingerprint(tenantId, filter)));
  }

  /**
   * @throws InvalidAuditCursorException for anything this API did not issue for this list
   */
  static AuditCursor decode(String cursor, TenantId tenantId, AuditFilter filter) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidAuditCursorException::new);
    if (!fields.get(2).equals(fingerprint(tenantId, filter))) {
      throw new InvalidAuditCursorException();
    }
    try {
      return new AuditCursor(
          Instant.EPOCH.plus(Long.parseLong(fields.get(0)), ChronoUnit.MICROS),
          UUID.fromString(fields.get(1)));
    } catch (IllegalArgumentException | ArithmeticException | DateTimeException notAPosition) {
      throw new InvalidAuditCursorException();
    }
  }

  // Every filter is part of the scope, with "*" for an absent one; the values are already the
  // closed shapes or ISO instants, so the separator cannot occur inside them.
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
