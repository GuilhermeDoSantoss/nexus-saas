package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.application.usecase.ReceivePaymentNotificationUseCase;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where PagBank announces that a charge changed ({@code UC-PAY-04}, {@code PAY-05}, ADR-007,
 * section 6). It has a security chain of its own, without session, cookie or CSRF token: what
 * proves who sends a request is in the request itself ({@link PagBankAuthenticity}).
 *
 * <p>What it answers, always without a body when it is not an error:
 *
 * <ul>
 *   <li>{@code 204} when the announcement is stored, and also when there is nothing here that it
 *       could be stored for: the provider should not send it again. The answer does not tell the
 *       two apart;
 *   <li>{@code 401 auth.authentication_required} when nothing proves who sent it. No payment is
 *       looked for;
 *   <li>{@code 5xx} when it could not be stored. Whether the provider sends it again is its choice.
 *       A payment that is open and knows its charge is asked about in any case; for the others (the
 *       answer to the creation was lost, a second charge, a change after the payment) this was the
 *       only automatic way to know, and what is left is a person.
 * </ul>
 *
 * <p><b>The messages about something after the sale</b>, such as a chargeback, come in another
 * format that names no charge and has no documented proof. They are accepted, counted and dropped:
 * they change nothing here, whoever sends them, and what they are about is seen in the provider's
 * panel by a person ({@code GOV-39}).
 *
 * <p><b>What is never written to the log</b>: the body, the values of the headers and our reading
 * of a message that was not proven. A refusal says only which proofs came, which is what somebody
 * configuring the account needs to know.
 *
 * <p>Hidden from the contract of the API ({@code openapi/nexus-api.yaml}): it is not for our
 * clients, its format is not ours, and the provider does not read our contract.
 */
@Hidden
@RestController
class PagBankNotificationController {

  static final String PATH = "/webhooks/payments/pagbank";

  static final String NOTIFICATIONS_METER = "nexus.payments.notifications";

  private static final Logger LOG = LoggerFactory.getLogger(PagBankNotificationController.class);

  /** What can become of a request besides what the use case answers. */
  private enum Dropped {
    /** Nothing proves who sent it. */
    REFUSED,
    /** Proven, and without a charge that could be asked about. */
    UNRECOGNIZED,
    /** About something after the sale. */
    POST_TRANSACTIONAL,
    /** Proven, and could not be stored. */
    FAILED
  }

  private final PagBankAuthenticity authenticity;
  private final ReceivePaymentNotificationUseCase receiveNotification;
  private final MeterRegistry meters;

  /** Every series exists from the start, at zero, so that the first event is not missed. */
  PagBankNotificationController(
      PagBankAuthenticity authenticity,
      ReceivePaymentNotificationUseCase receiveNotification,
      MeterRegistry meters) {
    this.authenticity = Objects.requireNonNull(authenticity, "authenticity");
    this.receiveNotification = Objects.requireNonNull(receiveNotification, "receiveNotification");
    this.meters = Objects.requireNonNull(meters, "meters");
    Stream.of(NotificationOutcome.values(), Dropped.values())
        .flatMap(Stream::of)
        .forEach(this::notifications);
  }

  /**
   * Reads the body itself instead of asking the framework for it: the proof is over the bytes as
   * they came, and a form would reach a converter already taken apart. The size is bounded before
   * this for every kind of body ({@code RequestBodyLimitFilter}).
   */
  @PostMapping(PATH)
  ResponseEntity<Void> receive(HttpServletRequest request) throws IOException {
    byte[] body = request.getInputStream().readAllBytes();
    if (PagBankMessage.isPostTransactional(body)) {
      notifications(Dropped.POST_TRANSACTIONAL).increment();
      LOG.info("The payment provider announced something after a sale. See it in its panel");
      return received();
    }
    requireProof(request, body);
    Optional<PaymentNotification> notification = PagBankMessage.read(body);
    if (notification.isEmpty()) {
      notifications(Dropped.UNRECOGNIZED).increment();
      LOG.warn("A notification of the payment provider names no charge that can be asked about");
      return received();
    }
    report(notification.get(), store(notification.get()));
    return received();
  }

  private static ResponseEntity<Void> received() {
    return ResponseEntity.noContent().build();
  }

  private void requireProof(HttpServletRequest request, byte[] body) {
    List<String> signatures = headers(request, PagBankAuthenticity.SIGNATURE_HEADER);
    List<String> digests = headers(request, PagBankAuthenticity.DIGEST_HEADER);
    if (authenticity.proves(signatures, digests, body)) {
      return;
    }
    notifications(Dropped.REFUSED).increment();
    LOG.warn(
        "A payment notification was refused: nothing proves who sent it"
            + " (signature sent: {}, digest sent: {})",
        !signatures.isEmpty(),
        !digests.isEmpty());
    throw new InsufficientAuthenticationException("The sender of the notification is not proven");
  }

  private static List<String> headers(HttpServletRequest request, String name) {
    return Collections.list(request.getHeaders(name));
  }

  private NotificationOutcome store(PaymentNotification notification) {
    try {
      return receiveNotification.execute(notification);
    } catch (RuntimeException failure) {
      notifications(Dropped.FAILED).increment();
      throw failure;
    }
  }

  /** The charge is an identifier of the provider with a closed alphabet, and says nothing else. */
  private void report(PaymentNotification notification, NotificationOutcome outcome) {
    notifications(outcome).increment();
    String charge = notification.charge().value();
    switch (outcome) {
      case RECORDED -> LOG.info("The payment provider announced something about charge {}", charge);
      case UNKNOWN_CHARGE ->
          LOG.warn("The payment provider announced charge {}, which no payment here has", charge);
      case TOO_MANY_CHARGES ->
          LOG.warn(
              "Charge {} was announced for a payment with too many charges waiting already",
              charge);
    }
  }

  private Counter notifications(Enum<?> result) {
    return Counter.builder(NOTIFICATIONS_METER)
        .description("Notifications received from the payment provider, by what became of them")
        .tag("result", result.name().toLowerCase(Locale.ROOT))
        .register(meters);
  }
}
