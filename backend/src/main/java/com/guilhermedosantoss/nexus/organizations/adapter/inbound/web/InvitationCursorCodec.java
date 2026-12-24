package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * The opaque cursor of the invitation list ({@code ACC-03}, {@code API-02}): the creation instant,
 * in epoch microseconds (the database's precision), and the identifier of the last invitation of
 * the previous page, the list's total order. Kind {@code invitation}, the format cursors already
 * had, so cursors issued before stay valid. Anything else answers {@code 400
 * invitation.invalid_cursor}.
 */
final class InvitationCursorCodec {

  private static final String KIND = "invitation";

  private InvitationCursorCodec() {}

  static String encode(InvitationCursor cursor) {
    long micros = ChronoUnit.MICROS.between(Instant.EPOCH, cursor.createdAt());
    return OpaqueCursor.encode(KIND, List.of(Long.toString(micros), cursor.id().toString()));
  }

  static InvitationCursor decode(String cursor) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 2).orElseThrow(InvalidInvitationCursorException::new);
    try {
      Instant createdAt = Instant.EPOCH.plus(Long.parseLong(fields.get(0)), ChronoUnit.MICROS);
      UUID id = UUID.fromString(fields.get(1));
      // UUID.fromString accepts shortened groups; only the canonical form is a cursor we issued.
      if (!id.toString().equals(fields.get(1))) {
        throw new InvalidInvitationCursorException();
      }
      return new InvitationCursor(createdAt, id);
    } catch (IllegalArgumentException | ArithmeticException | DateTimeException notAPosition) {
      throw new InvalidInvitationCursorException();
    }
  }
}
