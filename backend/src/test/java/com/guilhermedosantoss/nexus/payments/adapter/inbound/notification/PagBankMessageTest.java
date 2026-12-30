package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What is taken from a message of PagBank (PAY-05), and what is not read as one. */
class PagBankMessageTest {

  private static final String ORDER = "ORDE_F87334AC-BB8B-42E2-AA85-8579F70AA328";
  private static final PaymentId PAYMENT = PaymentId.generate();

  /** The charge inside has an identifier, a reference, a status and an amount: none is used. */
  @Test
  void theOrderAndOurIdentifierAreTakenFromTheTopOfTheMessage() {
    assertThat(PagBankMessage.read(PagBankSender.orderPaid(ORDER, PAYMENT.toString())))
        .contains(new PaymentNotification(new ProviderReference(ORDER), Optional.of(PAYMENT)));
  }

  /** The charge may still be one that the platform knows. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{'id': 'ORDE_1'}",
        "{'id': 'ORDE_1', 'reference_id': null}",
        "{'id': 'ORDE_1', 'reference_id': 1}",
        "{'id': 'ORDE_1', 'reference_id': 'ex-00001'}",
        "{'id': 'ORDE_1', 'reference_id': {'id': 'x'}}"
      })
  void anIdentifierThatIsNotOursIsLeftOut(String message) {
    assertThat(PagBankMessage.read(json(message)))
        .contains(new PaymentNotification(new ProviderReference("ORDE_1"), Optional.empty()));
  }

  /** There is nothing that the provider could be asked about. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "null",
        "[]",
        "['id']",
        "'ORDE_1'",
        "{}",
        "{'reference_id': 'ORDE_1'}",
        "{'id': null}",
        "{'id': 12}",
        "{'id': ''}",
        "{'id': '../orders/ORDE_1'}",
        "{'id': 'ORDE_1\\n'}",
        "{'id': 'CHAR_1'}",
        "{'id': 'CHEC_1'}",
        "{'id': 'orde_1'}",
        "{'charges': [{'id': 'CHAR_1'}]}",
        "{'id': 'ORDE_1'",
        "id=ORDE_1",
        "<order><id>ORDE_1</id></order>"
      })
  void aMessageWithoutAChargeIsNotANotification(String message) {
    assertThat(PagBankMessage.read(json(message))).isEmpty();
  }

  /** Which of the two would count depends on who reads. */
  @Test
  void aRepeatedFieldMakesTheMessageUnreadable() {
    assertThat(PagBankMessage.read(json("{'id': 'ORDE_1', 'id': 'ORDE_2'}"))).isEmpty();
  }

  /**
   * Whoever has one message with the older proof can add bytes at the end and compute the proof of
   * the result: first the padding of SHA-256, and then whatever they want.
   */
  @Test
  void whatFollowsTheMessageMakesItUnreadable() {
    byte[] original = json("{'id': 'ORDE_1'}");
    byte[] extended = Arrays.copyOf(original, original.length + 64);
    extended[original.length] = (byte) 0x80;
    byte[] forged = json("{'id': 'ORDE_2'}");
    System.arraycopy(forged, 0, extended, extended.length - forged.length, forged.length);

    assertThat(PagBankMessage.read(extended)).isEmpty();
    assertThat(PagBankMessage.read(json("{'id': 'ORDE_1'} {'id': 'ORDE_2'}"))).isEmpty();
    assertThat(PagBankMessage.read(json("{'id': 'ORDE_1'} x"))).isEmpty();
    assertThat(PagBankMessage.read(json("{'id': 'ORDE_1'}\n"))).isPresent();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "notificationCode=ABC-123&notificationType=transaction",
        "notificationType=transaction&notificationCode=ABC-123"
      })
  void aMessageAboutSomethingAfterTheSaleIsRecognizedByItsFormat(String message) {
    byte[] body = message.getBytes(StandardCharsets.US_ASCII);

    assertThat(PagBankMessage.isPostTransactional(body)).isTrue();
    assertThat(PagBankMessage.read(body)).isEmpty();
  }

  /** Nothing that could be an order gets past the proof by looking like the other format. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "notificationCode",
        " notificationCode=ABC",
        "{'id': 'ORDE_1', 'x': 'notificationCode=ABC'}",
        "code=ABC&notificationType=transaction"
      })
  void anyOtherFormatIsNotOneOfThose(String message) {
    assertThat(PagBankMessage.isPostTransactional(json(message))).isFalse();
  }

  /** Single quotes, to be readable here. */
  private static byte[] json(String message) {
    return message.replace('\'', '"').getBytes(StandardCharsets.UTF_8);
  }
}
