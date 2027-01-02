package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Locale;

/**
 * Os cursores opacos das listas de membros ({@code ACC-02}, {@code API-02}): a última identidade da
 * página anterior, na ordem total das listas.
 *
 * <p>Cada lista tem o próprio tipo de cursor, e a administrativa tem um por filtro de situação
 * ({@code member-active}, {@code member-revoked}, {@code collaborator}): um cursor da visão de
 * colaboração não é aceito pela lista administrativa, e um obtido com {@code status=ACTIVE} não é
 * aceito com {@code status=REVOKED}. Misturá-los não revelaria nada (toda página é lida de novo sob
 * a autorização de quem chama e o Row-Level Security), mas continuaria uma ordem a partir da
 * posição de outra. Cursores recusados respondem {@code 400 organization.invalid_member_cursor}, e
 * o texto recusado nunca é repetido.
 *
 * <p>Cursores emitidos antes de os tipos serem separados ({@code member:<id>}) são recusados do
 * mesmo jeito; o cliente recomeça a lista, que é o que um cursor opaco permite.
 */
final class MemberCursor {

  private static final String COLLABORATORS = "collaborator";

  private MemberCursor() {}

  /** O cursor que continua a lista administrativa filtrada por {@code status}. */
  static String encodeMember(MembershipStatus status, IdentityId lastOfPage) {
    return OpaqueCursor.encode(memberKind(status), List.of(lastOfPage.toString()));
  }

  /** O cursor que continua a visão de colaboração. */
  static String encodeCollaborator(IdentityId lastOfPage) {
    return OpaqueCursor.encode(COLLABORATORS, List.of(lastOfPage.toString()));
  }

  static IdentityId decodeMember(MembershipStatus status, String cursor) {
    return decode(memberKind(status), cursor);
  }

  static IdentityId decodeCollaborator(String cursor) {
    return decode(COLLABORATORS, cursor);
  }

  private static IdentityId decode(String kind, String cursor) {
    String identity =
        OpaqueCursor.decode(cursor, kind, 1)
            .orElseThrow(InvalidMemberCursorException::new)
            .getFirst();
    try {
      return IdentityId.parse(identity);
    } catch (NexusException notAnIdentity) {
      throw new InvalidMemberCursorException();
    }
  }

  private static String memberKind(MembershipStatus status) {
    return "member-" + status.name().toLowerCase(Locale.ROOT);
  }
}
