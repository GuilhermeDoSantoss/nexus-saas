package com.guilhermedosantoss.nexus.payments.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** A autenticação do portador de um cartão (PAY-09): só a forma documentada, e nada a revela. */
class CardAuthenticationTest {

  private static final String ID = SyntheticPayer.AUTHENTICATION;

  @Test
  void theIdentifierOfTheProviderIsKeptAsItCame() {
    assertThat(CardAuthentication.parse(ID)).contains(new CardAuthentication(ID));
    assertThat(new CardAuthentication(ID).id()).isEqualTo(ID);
    assertThat(CardAuthentication.parse(ID.toLowerCase().replace("3ds", "3DS"))).isPresent();
    assertThat(ID).hasSize(CardAuthentication.LONGEST_ID);
  }

  /** O segundo é o engano que mais importa: um cartão no campo errado. */
  @Test
  void whatIsNotAnIdentifierIsRefusedAndNotRepeated() {
    for (String text :
        List.of(
            "",
            "4111111111111111",
            ID.substring(4),
            ID.substring(0, 39),
            ID + "0",
            " " + ID,
            ID + "\n",
            ID.replace("3DS_", "3ds_"),
            ID.replace("3DS_", "4DS_"),
            ID.replace('-', '_'),
            ID.replace('F', 'G'),
            ID.substring(0, 39) + "G",
            ID.replace('1', '\u0661'))) {
      assertThat(CardAuthentication.parse(text)).as(text).isEmpty();
      assertThatThrownBy(() -> new CardAuthentication(text))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("Not the identifier of a card authentication");
    }
  }

  /** A expressão não pode demorar por causa de um texto escolhido para isso. */
  @Test
  void aLongHostileTextIsRefusedAtOnce() {
    for (String piece : List.of("3DS_", "A", "-AAAA", "3DS_0000000F-0000-4000-8000-")) {
      String hostile = "3DS_0000000F" + piece.repeat(400_000 / piece.length());
      assertTimeoutPreemptively(
          Duration.ofSeconds(2),
          () -> assertThat(CardAuthentication.parse(hostile)).as(piece).isEmpty());
    }
  }

  @Test
  void theTextDoesNotRevealIt() {
    assertThat(new CardAuthentication(ID)).hasToString("CardAuthentication[redacted]");
    assertThat(SyntheticPayer.AUTHENTICATED.toString()).doesNotContain(ID);
    assertThat(SyntheticPayer.AUTHENTICATED.card().orElseThrow().toString()).doesNotContain(ID);
  }

  /** O cartão continua o mesmo, e nasce sem ninguém autenticado. */
  @Test
  void itIsAddedToTheCardItBelongsTo() {
    EncryptedCard card = SyntheticPayer.WITH_CARD.card().orElseThrow();
    CardAuthentication authentication = new CardAuthentication(ID);

    EncryptedCard authenticated = card.authenticatedBy(authentication);

    assertThat(card.authentication()).isEmpty();
    assertThat(authenticated.authentication()).contains(authentication);
    assertThat(authenticated.value()).isEqualTo(card.value());
    assertThat(authenticated.holder()).isEqualTo(card.holder());
  }

  /** Só o débito. Um meio novo que use cartão precisa decidir isso, e cai aqui. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void onlyDebitNeedsOne(PaymentMethod method) {
    assertThat(method.needsCardAuthentication())
        .isEqualTo(EnumSet.of(PaymentMethod.DEBIT_CARD).contains(method));
  }
}
