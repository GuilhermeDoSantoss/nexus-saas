package com.guilhermedosantoss.nexus.payments.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O documento de quem paga ({@code PAY-07}): o que é aceito, como é lido e o que nunca se revela.
 * Todos os números daqui são sintéticos: os usados como exemplo na documentação do provedor e na da
 * Receita Federal, ou calculados.
 */
class PayerDocumentTest {

  @ParameterizedTest
  @CsvSource({
    "12345678909, 12345678909",
    "123.456.789-09, 12345678909",
    "' 123 456 789 09 ', 12345678909",
    "52998224725, 52998224725",
    // Os dois dígitos verificadores são zero, o caso em que o resto da conta é menor do que dois.
    "10000003700, 10000003700",
    "11222333000181, 11222333000181",
    "11.222.333/0001-81, 11222333000181",
    // O CNPJ com letras, do exemplo publicado pela Receita Federal.
    "12ABC34501DE35, 12ABC34501DE35",
    "12.abc.345/01de-35, 12ABC34501DE35",
  })
  void aDocumentIsReadAsPeopleWriteIt(String written, String value) {
    assertThat(PayerDocument.parse(written)).contains(new PayerDocument(value));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "   ",
        // Só o segundo dígito verificador está errado, e depois só o primeiro.
        "12345678908",
        "12345678917",
        "11222333000180",
        "11222333000190",
        "12ABC34501DE34",
        // Um caractere só, do começo ao fim: a conta fecha, e nenhum foi emitido.
        "00000000000",
        "11111111111",
        "00000000000000",
        // Letra no lugar de um dígito verificador, ou em um CPF.
        "12ABC34501DEA5",
        "1234567890A",
        // Um dígito a menos ou a mais.
        "1234567890",
        "123456789090",
        "1122233300018",
        "112223330001810",
        // Outro alfabeto: dígitos que não são os do documento.
        "١٢٣٤٥٦٧٨٩٠٩",
        "123456789_09",
        "12345678909;",
      })
  void whatIsNotADocumentIsNotRead(String written) {
    assertThat(PayerDocument.parse(written)).isEmpty();
  }

  /** Um texto enorme é recusado pelo tamanho, sem ser percorrido. */
  @Test
  void aVeryLongTextIsNotRead() {
    assertThat(PayerDocument.parse("123.456.789-09" + " ".repeat(19))).isEmpty();
    assertThat(PayerDocument.parse("123.456.789-09" + " ".repeat(18))).isPresent();
  }

  /** Quem constrói um diretamente segue as mesmas regras, e a recusa não repete o que recebeu. */
  @ParameterizedTest
  @ValueSource(strings = {"123.456.789-09", "12345678900", "11111111111", ""})
  void itCannotBeBuiltFromSomethingElse(String value) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new PayerDocument(value))
        .withMessage("Not the document of a payer");
  }

  @Test
  void itsTextRevealsNothing() {
    assertThat(new PayerDocument("12345678909")).hasToString("PayerDocument[redacted]");
  }
}
