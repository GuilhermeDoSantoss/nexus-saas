package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O cursor da lista de membros ({@code ACC-02}): o que ele emite volta igual, e tudo o que não
 * emitiu é recusado com o mesmo erro constante, sem repetir o valor.
 */
class MemberCursorTest {

  private static final String REFUSAL =
      "The cursor is not valid; use the nextCursor of the previous page.";

  @Test
  void anIssuedCursorReturnsTheIdentityItWasIssuedFor() {
    IdentityId last = new IdentityId(UUID.randomUUID());

    String member = MemberCursor.encodeMember(MembershipStatus.ACTIVE, last);
    String collaborator = MemberCursor.encodeCollaborator(last);

    assertThat(member).doesNotContain(last.toString()).matches("[A-Za-z0-9_-]+");
    assertThat(MemberCursor.decodeMember(MembershipStatus.ACTIVE, member)).isEqualTo(last);
    assertThat(MemberCursor.decodeCollaborator(collaborator)).isEqualTo(last);
  }

  /**
   * Um cursor só continua a lista e o filtro de onde veio: outra situação, a outra lista ou o
   * formato emitido antes de os tipos serem separados são recusados como qualquer cursor inválido.
   */
  @Test
  void aCursorContinuesOnlyItsOwnListAndFilter() {
    IdentityId last = new IdentityId(UUID.randomUUID());
    String active = MemberCursor.encodeMember(MembershipStatus.ACTIVE, last);
    String collaborator = MemberCursor.encodeCollaborator(last);
    String previousFormat =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(("member:" + last).getBytes(StandardCharsets.US_ASCII));

    for (Runnable reuse :
        List.<Runnable>of(
            () -> MemberCursor.decodeMember(MembershipStatus.REVOKED, active),
            () -> MemberCursor.decodeCollaborator(active),
            () -> MemberCursor.decodeMember(MembershipStatus.ACTIVE, collaborator),
            () -> MemberCursor.decodeMember(MembershipStatus.ACTIVE, previousFormat))) {
      assertThatThrownBy(reuse::run)
          .isInstanceOf(InvalidMemberCursorException.class)
          .hasMessage(REFUSAL);
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "not base64!",
        "bWVtYmVyLWFjdGl2ZTo",
        "Zm9vYmFy",
        "bWVtYmVyLWFjdGl2ZTpub3QtYW4taWRlbnRpdHk",
        "QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFB"
      })
  void anythingElseIsRefusedWithAConstantError(String cursor) {
    assertThatThrownBy(() -> MemberCursor.decodeMember(MembershipStatus.ACTIVE, cursor))
        .isInstanceOf(InvalidMemberCursorException.class)
        .hasFieldOrPropertyWithValue("code", InvalidMemberCursorException.CODE)
        .hasMessage(REFUSAL);
  }

  /** Uma identidade crua, a forma que um cliente poderia tentar montar, não é um cursor. */
  @Test
  void aRawIdentityIsNotACursor() {
    String raw = UUID.randomUUID().toString();
    String unprefixed =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(raw.getBytes(StandardCharsets.US_ASCII));

    assertThatThrownBy(() -> MemberCursor.decodeMember(MembershipStatus.ACTIVE, raw))
        .isInstanceOf(InvalidMemberCursorException.class);
    assertThatThrownBy(() -> MemberCursor.decodeMember(MembershipStatus.ACTIVE, unprefixed))
        .isInstanceOf(InvalidMemberCursorException.class);
  }
}
