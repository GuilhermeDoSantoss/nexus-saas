package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ClientInstant;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * O cursor opaco do histórico de pagamentos ({@code PAY-10}, {@code API-02}): a hora de criação
 * ({@link ClientInstant}), o identificador do último pagamento mostrado e a impressão digital da
 * organização para a qual foi emitido ({@link CursorScope}). Tipo {@code payment}.
 */
final class PaymentCursorCodec {

  private static final String KIND = "payment";

  private PaymentCursorCodec() {}

  static String encode(PaymentCursor cursor, TenantId tenantId) {
    return OpaqueCursor.encode(
        KIND,
        List.of(
            ClientInstant.toMicros(cursor.createdAt()),
            cursor.id().toString(),
            CursorScope.fingerprint(tenantId.toString())));
  }

  /**
   * @throws InvalidPaymentCursorException quando o cursor não é de {@code tenantId} ou não guarda
   *     uma posição
   */
  static PaymentCursor decode(String cursor, TenantId tenantId) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidPaymentCursorException::new);
    if (!fields.get(2).equals(CursorScope.fingerprint(tenantId.toString()))) {
      throw new InvalidPaymentCursorException();
    }
    return new PaymentCursor(
        ClientInstant.ofMicros(fields.get(0)).orElseThrow(InvalidPaymentCursorException::new),
        PaymentId.parse(fields.get(1)).orElseThrow(InvalidPaymentCursorException::new));
  }
}
