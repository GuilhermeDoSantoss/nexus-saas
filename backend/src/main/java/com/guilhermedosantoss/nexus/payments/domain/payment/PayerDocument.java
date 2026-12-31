package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * O CPF ou o CNPJ de quem paga, que o provedor exige para criar qualquer cobrança (ADR-007, seção
 * 10).
 *
 * <p><b>Só atravessa a plataforma</b> ({@code GOV-19}): existe em memória durante a requisição da
 * compra e segue para o provedor. Nunca é gravado, nem em forma de hash, porque o de um documento
 * se acha tentando todos. Por isso não faz parte de {@link Payment} nem da impressão da compra
 * ({@link PurchaseFingerprint}), e {@link #toString()} não o revela.
 *
 * <p>Os dígitos verificadores são conferidos aqui para um erro de digitação ser dito a quem compra
 * antes de existir um pagamento. Conferir não prova que o documento existe, nem de quem ele é: isso
 * é do provedor.
 *
 * <p><b>O CNPJ com letras</b> é emitido pela Receita Federal desde julho de 2026 e vale aqui. A
 * documentação do provedor só diz que o CNPJ tem 14 caracteres; se ele aceita o novo formato é uma
 * das provas a fazer no sandbox.
 *
 * @param value 11 dígitos de um CPF, ou 14 caracteres de um CNPJ, sem pontuação
 */
public record PayerDocument(String value) {

  /** Como as pessoas escrevem um documento: com pontos, barra, hífen e espaços. */
  private static final Pattern PUNCTUATION = Pattern.compile("[./\\s-]");

  private static final Pattern CPF = Pattern.compile("[0-9]{11}");

  /** Doze letras ou dígitos e dois dígitos verificadores, que nunca são letras. */
  private static final Pattern CNPJ = Pattern.compile("[0-9A-Z]{12}[0-9]{2}");

  /** Um documento escrito com pontuação tem 18 caracteres; o que passa muito disso não é um. */
  private static final int LONGEST_WRITTEN = 32;

  private static final int LARGEST_CPF_WEIGHT = 11;
  private static final int LARGEST_CNPJ_WEIGHT = 9;

  public PayerDocument {
    Objects.requireNonNull(value, "value");
    if (!isDocument(value)) {
      // O valor não é repetido: é o documento de alguém, ou quase.
      throw new IllegalArgumentException("Not the document of a payer");
    }
  }

  /**
   * O documento como alguém o escreveu, com ou sem pontuação; vazio quando não é um CPF nem um CNPJ
   * possível.
   */
  public static Optional<PayerDocument> parse(String written) {
    Objects.requireNonNull(written, "written");
    if (written.length() > LONGEST_WRITTEN) {
      return Optional.empty();
    }
    String bare = PUNCTUATION.matcher(written).replaceAll("").toUpperCase(Locale.ROOT);
    return isDocument(bare) ? Optional.of(new PayerDocument(bare)) : Optional.empty();
  }

  private static boolean isDocument(String value) {
    boolean shaped = CPF.matcher(value).matches() || CNPJ.matcher(value).matches();
    // Um caractere repetido do começo ao fim passa na conta dos dígitos e nunca foi emitido.
    return shaped && value.chars().distinct().count() > 1 && hasItsCheckDigits(value);
  }

  private static boolean hasItsCheckDigits(String value) {
    int first = value.length() - 2;
    return checkDigit(value, first) == valueOf(value.charAt(first))
        && checkDigit(value, first + 1) == valueOf(value.charAt(first + 1));
  }

  /**
   * O dígito que os primeiros {@code length} caracteres pedem. Os pesos crescem da direita para a
   * esquerda a partir de 2; no CNPJ voltam a 2 depois do 9, e no CPF nunca chegam a voltar.
   */
  private static int checkDigit(String value, int length) {
    int largestWeight = CPF.matcher(value).matches() ? LARGEST_CPF_WEIGHT : LARGEST_CNPJ_WEIGHT;
    int sum = 0;
    int weight = 2;
    for (int i = length - 1; i >= 0; i--) {
      sum += valueOf(value.charAt(i)) * weight;
      weight = weight == largestWeight ? 2 : weight + 1;
    }
    int rest = sum % 11;
    return rest < 2 ? 0 : 11 - rest;
  }

  /** O valor de uma letra no CNPJ é a distância dela até o caractere zero, como manda a regra. */
  private static int valueOf(char character) {
    return character - '0';
  }

  @Override
  public String toString() {
    return "PayerDocument[redacted]";
  }
}
