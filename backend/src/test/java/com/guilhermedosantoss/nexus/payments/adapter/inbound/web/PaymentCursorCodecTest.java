package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The cursor of the payment history (PAY-10, FR-API-04): it round-trips at the database's
 * precision, fits the shared length bound, and is refused for any other organization, list or edit.
 */
class PaymentCursorCodecTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final PaymentCursor POSITION =
      new PaymentCursor(Instant.parse("2026-12-30T10:00:00.123456Z"), PaymentId.generate());

  @Test
  void aCursorRoundTripsForItsOrganization() {
    String cursor = PaymentCursorCodec.encode(POSITION, TENANT);

    assertThat(PaymentCursorCodec.decode(cursor, TENANT)).isEqualTo(POSITION);
    assertThat(cursor.length()).isLessThanOrEqualTo(OpaqueCursor.MAX_LENGTH);
  }

  @Test
  void aCursorIssuedForAnotherOrganizationIsRefused() {
    String cursor = PaymentCursorCodec.encode(POSITION, new TenantId(UUID.randomUUID()));

    assertThatThrownBy(() -> PaymentCursorCodec.decode(cursor, TENANT))
        .isInstanceOfSatisfying(
            InvalidPaymentCursorException.class,
            refused -> assertThat(refused.code().value()).isEqualTo("payment.invalid_cursor"));
  }

  @Test
  void cursorsOfOtherListsEditsAndNoiseAreRefused() {
    String issued = PaymentCursorCodec.encode(POSITION, TENANT);
    String fingerprint = decoded(issued).get(3);
    String id = POSITION.id().toString();
    List<String> refused =
        List.of(
            OpaqueCursor.encode("project", List.of("1", id, fingerprint)),
            // Not an identifier that the platform generates.
            OpaqueCursor.encode(
                "payment", List.of("1", "6ba7b810-9dad-11d1-80b4-00c04fd430c8", fingerprint)),
            OpaqueCursor.encode("payment", List.of("x", id, fingerprint)),
            OpaqueCursor.encode("payment", List.of("1", id)),
            issued.substring(0, issued.length() - 3),
            "not a cursor");
    for (String cursor : refused) {
      assertThatThrownBy(() -> PaymentCursorCodec.decode(cursor, TENANT))
          .as(cursor)
          .isInstanceOf(InvalidPaymentCursorException.class);
    }
  }

  private static List<String> decoded(String cursor) {
    return List.of(
        new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII).split(":"));
  }
}
