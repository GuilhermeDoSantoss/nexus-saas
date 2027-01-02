package com.guilhermedosantoss.nexus.payments.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * O que deixa a página conduzir a autenticação 3DS de um cartão com o provedor, por pouco tempo
 * ({@code PAY-09}).
 *
 * <p>Vale como uma credencial: quem a tem fala com o provedor em nome da nossa conta, só para
 * autenticar. Vai para a página de quem está comprando, não é gravada, e {@link #toString()} não a
 * revela.
 *
 * @param value o texto que a biblioteca do provedor espera, sem significado aqui
 * @param expiresAt quando ela deixa de valer, pelo relógio do provedor
 */
public record CardAuthenticationSession(String value, Instant expiresAt) {

  /** Folga de dez vezes sobre o exemplo que o provedor publica. */
  private static final int LONGEST_VALUE = 4096;

  private static final Pattern VISIBLE = Pattern.compile("[\\x21-\\x7E]+");

  /**
   * @throws IllegalArgumentException se o texto é vazio, longo demais ou tem o que não se vê
   */
  public CardAuthenticationSession {
    Objects.requireNonNull(value, "value");
    Objects.requireNonNull(expiresAt, "expiresAt");
    if (value.length() > LONGEST_VALUE || !VISIBLE.matcher(value).matches()) {
      throw new IllegalArgumentException("Not a session to authenticate a card");
    }
  }

  @Override
  public String toString() {
    return "CardAuthenticationSession[redacted, expiresAt=%s]".formatted(expiresAt);
  }
}
