package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a message of PagBank ({@code PAY-05}): two identifiers, and nothing else of what comes.
 *
 * <p>The message is the whole order, with the name, the document, the e-mail and the address of who
 * paid. None of it has a use here, so none of it is taken out of the body, which is dropped when
 * the request ends ({@code GOV-19}). The status and the amount are not taken either: they are not
 * evidence (ADR-007, section 6), and a value that nobody reads cannot be believed by mistake.
 *
 * <p><b>The charge of a payment is the order.</b> The message names the order at the top and each
 * attempt to pay it inside. The order exists from the creation, before anybody pays, and it is what
 * the provider is asked about, so it is also what the adapter of PagBank has to store as the
 * reference of the payment ({@code PAY-07}). A message about anything else is not recognized: there
 * would be no way to ask about it, and it would wait for an answer that never comes.
 */
final class PagBankMessage {

  /**
   * How a message about something after the sale begins (funds released, a cancellation, a
   * chargeback): a form in the format of the provider's previous API, with one opaque code.
   */
  private static final List<String> POST_TRANSACTIONAL =
      List.of("notificationCode=", "notificationType=");

  /** How the provider's identifier of an order begins, in every example that it publishes. */
  private static final String ORDER = "ORDE_";

  /**
   * Strict where choosing for the sender would be possible: a repeated field has no meaning, and
   * what comes after the message is not part of it. The second is also the default of the library,
   * and is said here because the proof by digest depends on it: a digest of that kind can be
   * extended by whoever has one, but only with something more at the end.
   */
  private static final JsonMapper JSON =
      JsonMapper.builder()
          .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .build();

  private PagBankMessage() {}

  /**
   * Whether this is one of the messages about something after the sale. The provider announces that
   * they come to the same address, in another format, and documents no proof of who sent them.
   */
  static boolean isPostTransactional(byte[] body) {
    return POST_TRANSACTIONAL.stream()
        .map(start -> start.getBytes(StandardCharsets.US_ASCII))
        .anyMatch(start -> startsWith(body, start));
  }

  private static boolean startsWith(byte[] body, byte[] start) {
    return body.length >= start.length
        && Arrays.equals(body, 0, start.length, start, 0, start.length);
  }

  /**
   * The charge that the message is about; empty when there is none that could be asked about.
   *
   * <p>Our identifier is optional: a message that brings another one, or none, may still name a
   * charge that some payment has.
   */
  static Optional<PaymentNotification> read(byte[] body) {
    JsonNode message;
    try {
      message = JSON.readTree(body);
    } catch (JacksonException notJson) {
      return Optional.empty();
    }
    return text(message, "id")
        .flatMap(PagBankMessage::charge)
        .map(charge ->
            new PaymentNotification(
                charge, text(message, "reference_id").flatMap(PaymentId::parse)));
  }

  private static Optional<String> text(JsonNode message, String field) {
    return Optional.ofNullable(message.get(field))
        .filter(JsonNode::isString)
        .map(JsonNode::stringValue);
  }

  private static Optional<ProviderReference> charge(String identifier) {
    if (!identifier.startsWith(ORDER)) {
      return Optional.empty();
    }
    try {
      return Optional.of(new ProviderReference(identifier));
    } catch (IllegalArgumentException notAnIdentifier) {
      return Optional.empty();
    }
  }
}
