package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

/**
 * Opaque text form of an {@link InvitationCursor}: URL-safe Base64 of {@code invitation:<epoch
 * microseconds>:<uuid>}. The prefix keeps a member cursor from being accepted here. Anything else
 * is refused with {@code 400 invitation.invalid_cursor}. Opaque is not secret: the cursor only says
 * where a page of the caller's own organization ends.
 */
final class InvitationCursorCodec {

  private static final String PREFIX = "invitation:";
  private static final int MAX_LENGTH = 96;

  private InvitationCursorCodec() {}

  static String encode(InvitationCursor cursor) {
    long micros = ChronoUnit.MICROS.between(Instant.EPOCH, cursor.createdAt());
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString((PREFIX + micros + ":" + cursor.id()).getBytes(StandardCharsets.US_ASCII));
  }

  static InvitationCursor decode(String cursor) {
    if (cursor.isEmpty() || cursor.length() > MAX_LENGTH) {
      throw new InvalidInvitationCursorException();
    }
    try {
      String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
      if (!text.startsWith(PREFIX)) {
        throw new InvalidInvitationCursorException();
      }
      String[] parts = text.substring(PREFIX.length()).split(":", -1);
      if (parts.length != 2) {
        throw new InvalidInvitationCursorException();
      }
      Instant createdAt = Instant.EPOCH.plus(Long.parseLong(parts[0]), ChronoUnit.MICROS);
      UUID id = UUID.fromString(parts[1]);
      if (!id.toString().equals(parts[1])) {
        throw new InvalidInvitationCursorException();
      }
      return new InvitationCursor(createdAt, id);
    } catch (IllegalArgumentException | ArithmeticException | java.time.DateTimeException bad) {
      throw new InvalidInvitationCursorException();
    }
  }
}
