package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The member list cursor ({@code ACC-02}): what it issues round-trips, and anything it did not
 * issue is refused with the same constant error, without echoing the value.
 */
class MemberCursorTest {

  @Test
  void anIssuedCursorReturnsTheIdentityItWasIssuedFor() {
    IdentityId last = new IdentityId(UUID.randomUUID());

    String cursor = MemberCursor.encode(last);

    assertThat(cursor).doesNotContain(last.toString()).matches("[A-Za-z0-9_-]+");
    assertThat(MemberCursor.decode(cursor)).isEqualTo(last);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "not base64!",
        "bWVtYmVyOg",
        "Zm9vYmFy",
        "bWVtYmVyOm5vdC1hbi1pZGVudGl0eQ",
        "bWVtYmVyOjAwMDAwMDAwLTAwMDAtMTAwMC04MDAwLTAwMDAwMDAwMDAwMA",
        "QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFB"
      })
  void anythingElseIsRefusedWithAConstantError(String cursor) {
    assertThatThrownBy(() -> MemberCursor.decode(cursor))
        .isInstanceOf(InvalidMemberCursorException.class)
        .hasFieldOrPropertyWithValue("code", InvalidMemberCursorException.CODE)
        .hasMessage("The cursor is not valid; use the nextCursor of the previous page.");
  }

  /** A raw identity, the form a client might try to build, is not a cursor. */
  @Test
  void aRawIdentityIsNotACursor() {
    String raw = UUID.randomUUID().toString();
    String unprefixed =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(raw.getBytes(StandardCharsets.US_ASCII));

    assertThatThrownBy(() -> MemberCursor.decode(raw))
        .isInstanceOf(InvalidMemberCursorException.class);
    assertThatThrownBy(() -> MemberCursor.decode(unprefixed))
        .isInstanceOf(InvalidMemberCursorException.class);
  }
}
