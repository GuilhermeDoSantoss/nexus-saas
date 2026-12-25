package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;

/**
 * The opaque cursor of the project list (PRJ-02, {@code API-02}): the creation time in epoch
 * microseconds (the database's precision), the identifier of the last project shown, and a
 * fingerprint of the organization it was issued for. Kind {@code project}.
 *
 * <p><b>Why the organization.</b> FR-API-04 asks that a cursor issued for another organization be
 * refused with {@code 400}. Row-Level Security would already keep the other organization's projects
 * out, so this is not what isolates tenants; it makes a misused cursor fail loudly instead of
 * silently positioning a different list. The fingerprint is the first 64 bits of the SHA-256 of the
 * organization identifier: it detects a mismatch and keeps the cursor short; it is not a secret and
 * grants nothing.
 *
 * <p>The cursor names no reader, role or scope: the scope is decided again on every page, so a
 * cursor passed to another member of the same organization only positions that member's own list.
 */
final class ProjectCursorCodec {

  private static final String KIND = "project";
  private static final int FINGERPRINT_BYTES = 8;

  private ProjectCursorCodec() {}

  static String encode(ProjectCursor cursor, TenantId tenantId) {
    long micros = ChronoUnit.MICROS.between(Instant.EPOCH, cursor.createdAt());
    return OpaqueCursor.encode(
        KIND, List.of(Long.toString(micros), cursor.id().toString(), fingerprint(tenantId)));
  }

  /**
   * @throws InvalidProjectCursorException for anything this API did not issue for {@code tenantId}
   */
  static ProjectCursor decode(String cursor, TenantId tenantId) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidProjectCursorException::new);
    if (!fields.get(2).equals(fingerprint(tenantId))) {
      throw new InvalidProjectCursorException();
    }
    try {
      Instant createdAt = Instant.EPOCH.plus(Long.parseLong(fields.get(0)), ChronoUnit.MICROS);
      ProjectId id = ProjectId.parse(fields.get(1)).orElseThrow(InvalidProjectCursorException::new);
      return new ProjectCursor(createdAt, id);
    } catch (IllegalArgumentException | ArithmeticException | DateTimeException notAPosition) {
      throw new InvalidProjectCursorException();
    }
  }

  private static String fingerprint(TenantId tenantId) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(tenantId.toString().getBytes(StandardCharsets.US_ASCII));
      return HexFormat.of().formatHex(digest, 0, FINGERPRINT_BYTES);
    } catch (NoSuchAlgorithmException unavailable) {
      // Every Java platform must provide SHA-256; its absence is a broken runtime.
      throw new IllegalStateException("SHA-256 is unavailable", unavailable);
    }
  }
}
