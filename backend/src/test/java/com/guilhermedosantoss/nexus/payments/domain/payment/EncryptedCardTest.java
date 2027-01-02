package com.guilhermedosantoss.nexus.payments.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** O cartão que só o provedor abre (PAY-08): a forma dele, e nada do que ele não pode ser. */
class EncryptedCardTest {

  private static final String VALUE = SyntheticPayer.ENCRYPTED_CARD;
  private static final String CARD_NUMBER = "4111111111111111";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Ana Sintética",
        "JOSE D'ÁVILA JR.",
        "Li",
        "Å",
        "Maria-Clara",
        "ANA & CIA",
        "  Ana Sintética "
      })
  void aNameAsPrintedOnACardIsAccepted(String holder) {
    assertThat(EncryptedCard.parse(VALUE, holder))
        .contains(new EncryptedCard(VALUE, holder.strip()));
  }

  /** O teclado do celular troca o apóstrofo pelo tipográfico, e o provedor recebe o do cartão. */
  @ParameterizedTest
  @ValueSource(strings = {"Joana D’Ávila", "Joana D‘Ávila"})
  void theApostropheOfAPhoneIsTheOneOnTheCard(String holder) {
    assertThat(EncryptedCard.parse(VALUE, holder))
        .contains(new EncryptedCard(VALUE, "Joana D'Ávila"));
  }

  /** O primeiro é o engano que mais importa: o número digitado no campo do nome. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        CARD_NUMBER,
        "Ana 4111 1111 1111 1111",
        "Ana 1",
        "Ana ١٢٣",
        "",
        "   ",
        "-",
        "& Cia",
        "Ana\nSintetica",
        "Ana\tSintetica",
        "<b>Ana</b>",
        "ana@example.com",
        "Um nome que tem trinta e uma le"
      })
  void whatIsNotANameIsRefused(String holder) {
    assertThat(EncryptedCard.parse(VALUE, holder)).isEmpty();
    assertThatThrownBy(() -> new EncryptedCard(VALUE, holder))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Not an encrypted card and the name on it");
  }

  @Test
  void theLongestNameHasThirtyLetters() {
    String longest = "a".repeat(EncryptedCard.LONGEST_HOLDER);

    assertThat(EncryptedCard.parse(VALUE, longest)).isPresent();
    assertThat(EncryptedCard.parse(VALUE, longest + "a")).isEmpty();
  }

  /** Um cartão em claro nunca tem a forma de um cifrado, seja como for que o escrevam. */
  @Test
  void whatIsNotEncryptedIsRefusedAndNotRepeated() {
    for (String value :
        List.of(
            CARD_NUMBER,
            "",
            "{\"number\":\"" + CARD_NUMBER + "\"}",
            CARD_NUMBER.repeat(16) + "\n",
            " " + VALUE,
            VALUE.substring(1),
            VALUE.replace(VALUE.charAt(10), '-'),
            "=".repeat(VALUE.length()),
            "a".repeat(168))) {
      assertThat(EncryptedCard.parse(value, "Ana")).as(value).isEmpty();
      assertThatThrownBy(() -> new EncryptedCard(value, "Ana"))
          .isInstanceOf(IllegalArgumentException.class)
          .message()
          .doesNotContain("4111");
    }
  }

  /** Do menor ao maior tamanho que uma chave em uso produz; o provedor pode trocar a dele. */
  @Test
  void theSizeIsWhatAnRsaKeyProduces() {
    assertThat(EncryptedCard.parse("a".repeat(172), "Ana")).isPresent();
    assertThat(EncryptedCard.parse("a".repeat(342) + "==", "Ana")).isPresent();
    assertThat(EncryptedCard.parse("a".repeat(EncryptedCard.LONGEST_VALUE), "Ana")).isPresent();
    assertThat(EncryptedCard.parse("a".repeat(EncryptedCard.LONGEST_VALUE + 4), "Ana")).isEmpty();
  }

  /** GOV-19: nem o cartão, nem o nome, nem o documento aparecem onde alguém imprimir quem paga. */
  @Test
  void theTextRevealsNothingOfWhoPays() {
    assertThat(SyntheticPayer.WITH_CARD.card().orElseThrow())
        .hasToString("EncryptedCard[redacted]");
    assertThat(SyntheticPayer.WITH_CARD.toString())
        .doesNotContain(VALUE)
        .doesNotContain(SyntheticPayer.CARD_HOLDER)
        .doesNotContain(SyntheticPayer.CPF);
  }

  /** O Pix não usa cartão; os outros dois, sim. */
  @Test
  void onlyACardMethodUsesACard() {
    assertThat(PaymentMethod.PIX.usesCard()).isFalse();
    assertThat(PaymentMethod.CREDIT_CARD.usesCard()).isTrue();
    assertThat(PaymentMethod.DEBIT_CARD.usesCard()).isTrue();
  }
}
