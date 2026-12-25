package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The audit trail cursor (AUD-03): it round-trips at microsecond precision without showing the
 * event identifier, and a cursor of another organization, of other filters, or edited, is refused
 * with {@code audit.invalid_cursor}.
 */
class AuditCursorCodecTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final AuditCursor POSITION =
      new AuditCursor(Instant.parse("2026-12-25T18:00:00.123456Z"), UUID.randomUUID());
  private static final AuditFilter ROLE_CHANGES =
      new AuditFilter(
          Optional.of("membership.role_changed"),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty());

  @Test
  void aCursorRoundTripsForItsOwnList() {
    String cursor = AuditCursorCodec.encode(POSITION, TENANT, ROLE_CHANGES);

    assertThat(AuditCursorCodec.decode(cursor, TENANT, ROLE_CHANGES)).isEqualTo(POSITION);
    assertThat(cursor).doesNotContain(POSITION.id().toString());
  }

  @Test
  void aCursorOfAnotherListIsRefused() {
    String cursor = AuditCursorCodec.encode(POSITION, TENANT, ROLE_CHANGES);
    AuditFilter sinceYesterday =
        new AuditFilter(
            Optional.of("membership.role_changed"),
            Optional.empty(),
            Optional.empty(),
            Optional.of(Instant.parse("2026-12-24T00:00:00Z")),
            Optional.empty());

    for (Runnable misuse :
        new Runnable[] {
          () -> AuditCursorCodec.decode(cursor, new TenantId(UUID.randomUUID()), ROLE_CHANGES),
          () -> AuditCursorCodec.decode(cursor, TENANT, AuditFilter.none()),
          () -> AuditCursorCodec.decode(cursor, TENANT, sinceYesterday),
          () -> AuditCursorCodec.decode(cursor + "x", TENANT, ROLE_CHANGES)
        }) {
      assertThatThrownBy(misuse::run).isInstanceOf(InvalidAuditCursorException.class);
    }
  }
}
