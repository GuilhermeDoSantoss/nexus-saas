package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Locale;

/**
 * The opaque cursors of the member lists ({@code ACC-02}, {@code API-02}): the last identity of the
 * previous page, the lists' total order.
 *
 * <p>Each list has its own cursor kind, and the administrative list one per status filter ({@code
 * member-active}, {@code member-revoked}, {@code collaborator}): a cursor of the collaboration view
 * is not accepted by the administrative list, and one taken under {@code status=ACTIVE} is not
 * accepted under {@code status=REVOKED}. Mixing them would not reveal anything (every page is read
 * again under the caller's authorization and Row-Level Security), but it would continue one order
 * from a position of another. Refused cursors answer {@code 400
 * organization.invalid_member_cursor}, and the rejected text is never echoed.
 *
 * <p>Cursors issued before the kinds were separated ({@code member:<id>}) are refused the same way;
 * the client starts the list again, which is what an opaque cursor allows.
 */
final class MemberCursor {

  private static final String COLLABORATORS = "collaborator";

  private MemberCursor() {}

  /** The cursor that continues the administrative list filtered by {@code status}. */
  static String encodeMember(MembershipStatus status, IdentityId lastOfPage) {
    return OpaqueCursor.encode(memberKind(status), List.of(lastOfPage.toString()));
  }

  /** The cursor that continues the collaboration view. */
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
