package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.InsufficientAuthenticationException;

/**
 * What the endpoint does with each kind of message (PAY-05), and what it writes to the log. The
 * security chain, the size limit and the database are in {@code
 * PagBankNotificationHttpIntegrationTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
class PagBankNotificationControllerTest {

  private static final String ORDER = "ORDE_F87334AC-BB8B-42E2-AA85-8579F70AA328";
  private static final PaymentId PAYMENT = PaymentId.generate();
  private static final byte[] MESSAGE = PagBankSender.orderPaid(ORDER, PAYMENT.toString());

  private final PagBankSender provider = new PagBankSender();
  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private final List<PaymentNotification> received = new ArrayList<>();
  private NotificationOutcome outcome = NotificationOutcome.RECORDED;
  private Optional<RuntimeException> failure = Optional.empty();

  private final PagBankNotificationController controller =
      new PagBankNotificationController(
          PagBankAuthenticity.of(List.of(provider.publishedKey()), ""),
          notification -> {
            received.add(notification);
            failure.ifPresent(thrown -> {
              throw thrown;
            });
            return outcome;
          },
          meters);

  /** A series born with its first event has nothing before it to be compared with. */
  @Test
  void everyResultIsCountedFromZero() {
    assertThat(counted())
        .containsOnlyKeys(
            "recorded",
            "unknown_charge",
            "too_many_charges",
            "refused",
            "unrecognized",
            "post_transactional",
            "failed")
        .allSatisfy((result, count) -> assertThat(count).isZero());
  }

  /** The sender learns the same whatever became of it: that there is nothing to send again. */
  @ParameterizedTest
  @EnumSource(NotificationOutcome.class)
  void aProvenNotificationIsAnsweredTheSameWhateverBecameOfIt(
      NotificationOutcome became, CapturedOutput output) throws IOException {
    outcome = became;

    ResponseEntity<Void> answer = controller.receive(signed(MESSAGE));

    assertThat(answer.getStatusCode().value()).isEqualTo(204);
    assertThat(received)
        .containsExactly(
            new PaymentNotification(new ProviderReference(ORDER), Optional.of(PAYMENT)));
    assertOnlyCounted(became.name().toLowerCase(Locale.ROOT));
    assertThat(output).contains(ORDER);
    assertThat(output.getOut().contains("WARN"))
        .as("only what nobody expects calls for attention")
        .isEqualTo(became != NotificationOutcome.RECORDED);
    assertNothingOfTheMessageIsIn(output);
  }

  @Test
  void aMessageWithoutProofIsRefusedBeforeAnythingIsLookedFor(CapturedOutput output) {
    MockHttpServletRequest forged = request(MESSAGE);
    String proofOfAnother = new PagBankSender().sign(MESSAGE);
    forged.addHeader("x-payload-signature", proofOfAnother);

    assertThatThrownBy(() -> controller.receive(forged))
        .isInstanceOf(InsufficientAuthenticationException.class);

    assertThat(received).isEmpty();
    assertOnlyCounted("refused");
    assertThat(output)
        .contains("WARN", "signature sent: true, digest sent: false")
        .doesNotContain(proofOfAnother, ORDER, PAYMENT.toString());
    assertNothingOfTheMessageIsIn(output);
  }

  /** Which proof came is what tells whoever configures the account what is missing. */
  @Test
  void theRefusalSaysWhichProofsCame(CapturedOutput output) {
    MockHttpServletRequest withDigest = request(MESSAGE);
    withDigest.addHeader("x-authenticity-token", "a-digest-that-nobody-can-check");

    assertThatThrownBy(() -> controller.receive(request(MESSAGE)))
        .isInstanceOf(InsufficientAuthenticationException.class);
    assertThatThrownBy(() -> controller.receive(withDigest))
        .isInstanceOf(InsufficientAuthenticationException.class);

    assertThat(output)
        .contains(
            "signature sent: false, digest sent: false", "signature sent: false, digest sent: true")
        .doesNotContain("a-digest-that-nobody-can-check");
  }

  /** The header may be repeated, and one valid is enough. */
  @Test
  void everyValueOfTheHeaderIsConsidered() throws IOException {
    MockHttpServletRequest request = request(MESSAGE);
    request.addHeader("x-payload-signature", new PagBankSender().sign(MESSAGE));
    request.addHeader("x-payload-signature", provider.sign(MESSAGE));

    assertThat(controller.receive(request).getStatusCode().value()).isEqualTo(204);

    assertThat(received).hasSize(1);
  }

  @Test
  void aProvenMessageThatNamesNoChargeIsAcceptedAndReported(CapturedOutput output)
      throws IOException {
    byte[] message = "{\"event\":\"something new\"}".getBytes(StandardCharsets.UTF_8);

    assertThat(controller.receive(signed(message)).getStatusCode().value()).isEqualTo(204);

    assertThat(received).isEmpty();
    assertOnlyCounted("unrecognized");
    assertThat(output).contains("WARN", "names no charge").doesNotContain("something new");
  }

  /** It comes without any documented proof, names no charge, and changes nothing here. */
  @Test
  void aMessageAboutSomethingAfterTheSaleIsAcceptedWithoutEffect(CapturedOutput output)
      throws IOException {
    byte[] message =
        "notificationCode=ABCDEF-123456&notificationType=transaction"
            .getBytes(StandardCharsets.US_ASCII);

    assertThat(controller.receive(request(message)).getStatusCode().value()).isEqualTo(204);

    assertThat(received).isEmpty();
    assertOnlyCounted("post_transactional");
    assertThat(output)
        .contains("INFO", "announced something after a sale")
        .doesNotContain("ABCDEF-123456");
  }

  /** The provider is told that it failed, so that it can send the message again. */
  @Test
  void aNotificationThatCannotBeStoredIsAFailureOfTheRequest(CapturedOutput output) {
    failure = Optional.of(new IllegalStateException("synthetic failure"));

    assertThatThrownBy(() -> controller.receive(signed(MESSAGE))).isSameAs(failure.get());

    assertOnlyCounted("failed");
    assertNothingOfTheMessageIsIn(output);
  }

  private MockHttpServletRequest signed(byte[] body) {
    MockHttpServletRequest request = request(body);
    request.addHeader("x-payload-signature", provider.sign(body));
    return request;
  }

  private static MockHttpServletRequest request(byte[] body) {
    MockHttpServletRequest request =
        new MockHttpServletRequest("POST", PagBankNotificationController.PATH);
    request.setContent(body);
    return request;
  }

  private static void assertNothingOfTheMessageIsIn(CapturedOutput output) {
    assertThat(output)
        .doesNotContain(
            PagBankSender.PAYER_NAME, PagBankSender.PAYER_EMAIL, PagBankSender.PAYER_DOCUMENT);
  }

  private void assertOnlyCounted(String result) {
    assertThat(counted())
        .allSatisfy(
            (name, count) -> assertThat(count).as(name).isEqualTo(name.equals(result) ? 1.0 : 0.0))
        .containsKey(result);
  }

  private Map<String, Double> counted() {
    Map<String, Double> counts = new TreeMap<>();
    meters
        .find("nexus.payments.notifications")
        .counters()
        .forEach(counter -> counts.put(counter.getId().getTag("result"), counter.count()));
    return counts;
  }
}
