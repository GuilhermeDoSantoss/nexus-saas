package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The opaque cursor of the payment history ({@code PAY-10}, {@code API-02}): the creation time in
 * epoch microseconds (the database's precision), the identifier of the last payment shown, and the
 * fingerprint of the organization it was issued for ({@link CursorScope}). Kind {@code payment}.
 */
final class PaymentCursorCodec {

  private static final String KIND = "payment";

  private PaymentCursorCodec() {}

  static String encode(PaymentCursor cursor, TenantId tenantId) {
    long micros = ChronoUnit.MICROS.between(Instant.EPOCH, cursor.createdAt());
    return OpaqueCursor.encode(
        KIND,
        List.of(
            Long.toString(micros),
            cursor.id().toString(),
            CursorScope.fingerprint(tenantId.toString())));
  }

  /**
   * @throws InvalidPaymentCursorException for anything this API did not issue for {@code tenantId}
   */
  static PaymentCursor decode(String cursor, TenantId tenantId) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidPaymentCursorException::new);
    if (!fields.get(2).equals(CursorScope.fingerprint(tenantId.toString()))) {
      throw new InvalidPaymentCursorException();
    }
    try {
      return new PaymentCursor(
          Instant.EPOCH.plus(Long.parseLong(fields.get(0)), ChronoUnit.MICROS),
          PaymentId.parse(fields.get(1)).orElseThrow(InvalidPaymentCursorException::new));
    } catch (IllegalArgumentException | ArithmeticException | DateTimeException notAPosition) {
      throw new InvalidPaymentCursorException();
    }
  }
}
