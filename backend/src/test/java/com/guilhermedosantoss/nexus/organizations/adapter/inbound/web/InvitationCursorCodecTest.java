package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The opaque cursor of the invitation listing round-trips and refuses anything else. */
class InvitationCursorCodecTest {

  @Test
  void roundTripsToTheMicrosecond() {
    InvitationCursor cursor =
        new InvitationCursor(Instant.parse("2026-12-23T10:15:30.123456Z"), UUID.randomUUID());

    assertThat(InvitationCursorCodec.decode(InvitationCursorCodec.encode(cursor)))
        .isEqualTo(cursor);
  }

  /**
   * {@code API-02} kept the invitation cursor format: a cursor issued before the shared support
   * existed, built here exactly as the former codec built it (unpadded URL-safe Base64 of {@code
   * invitation:<microseconds>:<uuid>}), still continues the list, and the codec issues the same
   * text today. Member cursors, by contrast, changed format on purpose (see {@code
   * MemberCursorTest}).
   */
  @Test
  void aCursorIssuedBeforeTheSharedSupportStillContinuesTheList() {
    UUID id = UUID.fromString("1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b");
    Instant createdAt = Instant.parse("2026-12-23T10:15:30.123456Z");
    String former =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                ("invitation:1798020930123456:" + id).getBytes(StandardCharsets.US_ASCII));

    assertThat(InvitationCursorCodec.decode(former)).isEqualTo(new InvitationCursor(createdAt, id));
    assertThat(InvitationCursorCodec.encode(new InvitationCursor(createdAt, id))).isEqualTo(former);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "!!!",
        "member:1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b",
        "invitation:abc:1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b",
        "invitation:1:not-a-uuid",
        "invitation:1:1B2C3D4E-5F60-4718-9A2B-3C4D5E6F7A8B",
        "invitation:1",
        "invitation:1:1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b:extra",
        "invitation:99999999999999999999:1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b",
      })
  void refusesWhatTheApiNeverIssued(String text) {
    String cursor =
        text.startsWith("!")
            ? text
            : Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(text.getBytes(StandardCharsets.US_ASCII));
    assertThatThrownBy(() -> InvitationCursorCodec.decode(cursor))
        .isInstanceOf(InvalidInvitationCursorException.class);
  }

  @Test
  void refusesAnOversizedCursorBeforeDecodingIt() {
    assertThatThrownBy(() -> InvitationCursorCodec.decode("A".repeat(97)))
        .isInstanceOf(InvalidInvitationCursorException.class);
  }
}
