package com.guilhermedosantoss.nexus.payments.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What identifies a purchase when it is repeated, and the code that pays a Pix ({@code PAY-02}).
 */
class PurchaseValuesTest {

  /** Each method is another request: repeating a key with another method is a reused key. */
  @Test
  void theFingerprintTellsEachMethodApart() {
    Set<RequestFingerprint> fingerprints =
        Arrays.stream(PaymentMethod.values())
            .map(method -> PurchaseFingerprint.of(PaidPlan.PRO, method))
            .collect(Collectors.toSet());

    assertThat(fingerprints).hasSameSizeAs(PaymentMethod.values());
  }

  /**
   * The hash of the requests already stored, computed outside this code ({@code sha256sum} of
   * {@code payment.create:v1}, the plan and the method, one per line). A change here means that a
   * client repeating an old request would be told that it reused its key.
   */
  @Test
  void theCanonicalFormOfTheStoredRequestsDoesNotChange() {
    assertThat(PurchaseFingerprint.of(PaidPlan.PRO, PaymentMethod.PIX).value())
        .isEqualTo("7f2566956b188fdb8c64eded690541c2efeaeb87fd31a35b2fb0bf2b43aecd65");
  }

  @Test
  void aPixCodeKeepsItsTextAndNeverShowsItThroughToString() {
    String text = "codigo de teste " + "7".repeat(200);

    assertThat(new PixCode(text).value()).isEqualTo(text);
    assertThat(new PixCode(text).toString()).doesNotContain("codigo", "7");
    assertThat(new PixCode("x".repeat(1024)).value()).hasSize(1024);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "duas\nlinhas", "nulo\u0000no meio", "tab\tno meio"})
  void whatCouldNotBeCopiedIsNotAPixCode(String text) {
    assertThatThrownBy(() -> new PixCode(text)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PixCode("x".repeat(1025)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** An identifier in a path is ours or nothing: one text for each payment, and of version 4. */
  @Test
  void onlyTheCanonicalFormOfAnIdentifierIsRead() {
    PaymentId id = PaymentId.generate();

    assertThat(PaymentId.parse(id.toString())).contains(id);
    assertThat(PaymentId.parse(id.toString().toUpperCase(Locale.ROOT))).isEmpty();
    assertThat(PaymentId.parse("1-1-4000-8000-1")).isEmpty();
    assertThat(PaymentId.parse("00000000-0000-1000-8000-000000000001")).isEmpty();
    assertThat(PaymentId.parse(id + " ")).isEmpty();
    assertThat(PaymentId.parse("")).isEmpty();
  }
}
