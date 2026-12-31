package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ClientInstant;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import java.util.List;
import java.util.UUID;

/**
 * O cursor opaco da lista de convites ({@code ACC-03}, {@code API-02}): a hora de criação ({@link
 * ClientInstant}) e o identificador do último convite da página anterior, que são a ordem total da
 * lista. Tipo {@code invitation}, no formato que os cursores já tinham, para que os emitidos antes
 * continuem valendo. O que não for isso responde {@code 400 invitation.invalid_cursor}.
 */
final class InvitationCursorCodec {

  private static final String KIND = "invitation";

  private InvitationCursorCodec() {}

  static String encode(InvitationCursor cursor) {
    return OpaqueCursor.encode(
        KIND, List.of(ClientInstant.toMicros(cursor.createdAt()), cursor.id().toString()));
  }

  static InvitationCursor decode(String cursor) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 2).orElseThrow(InvalidInvitationCursorException::new);
    try {
      UUID id = UUID.fromString(fields.get(1));
      // UUID.fromString aceita grupos encurtados; só a forma canônica é de um cursor emitido aqui.
      if (!id.toString().equals(fields.get(1))) {
        throw new InvalidInvitationCursorException();
      }
      return new InvitationCursor(
          ClientInstant.ofMicros(fields.get(0)).orElseThrow(InvalidInvitationCursorException::new),
          id);
    } catch (IllegalArgumentException notAnIdentifier) {
      throw new InvalidInvitationCursorException();
    }
  }
}
