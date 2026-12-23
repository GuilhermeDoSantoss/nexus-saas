package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * The opaque cursor of the member lists ({@code ACC-02}).
 *
 * <p>It carries the last identity of the previous page, Base64url-encoded so that clients treat it
 * as a token to send back, not a value to build: its content may change without notice. It grants
 * nothing. The next page is read in the caller's organization, under Row-Level Security, starting
 * after that identity; a cursor copied from another organization, or invented, can only skip some
 * of this organization's members, never reveal another's.
 *
 * <p>Decoding is strict and bounded: anything that is not exactly what {@link #encode} produces is
 * {@code 400 organization.invalid_member_cursor}, and the rejected text is never echoed.
 *
 * <p>Scope: the generic cursor of the platform, with ordering by creation time, is {@code API-02};
 * this one serves only the member lists, ordered by identity.
 */
final class MemberCursor {

  private static final String PREFIX = "member:";
  private static final int MAX_LENGTH = 64;

  private MemberCursor() {}

  static String encode(IdentityId lastOfPage) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString((PREFIX + lastOfPage).getBytes(StandardCharsets.US_ASCII));
  }

  static IdentityId decode(String cursor) {
    if (cursor.isEmpty() || cursor.length() > MAX_LENGTH) {
      throw new InvalidMemberCursorException();
    }
    String text;
    try {
      text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
    } catch (IllegalArgumentException notBase64) {
      throw new InvalidMemberCursorException();
    }
    if (!text.startsWith(PREFIX)) {
      throw new InvalidMemberCursorException();
    }
    try {
      return IdentityId.parse(text.substring(PREFIX.length()));
    } catch (NexusException notAnIdentity) {
      throw new InvalidMemberCursorException();
    }
  }
}
