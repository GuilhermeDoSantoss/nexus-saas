package com.guilhermedosantoss.nexus.shared.domain.idempotency;

import java.util.regex.Pattern;

/**
 * A {@code Idempotency-Key} que um cliente envia com uma criação: um token opaco, tipicamente um
 * UUID.
 *
 * <p>Ela só identifica uma tentativa, dentro do escopo que cada módulo lhe dá (a identidade
 * autenticada, para uma organização, ADR-014; a organização, para um pagamento, ADR-007); nunca
 * autoriza nada. O formato é estreito de propósito (de 16 a 128 letras, dígitos, {@code -} ou
 * {@code _}): longo o bastante para não ser adivinhado e incapaz de levar texto livre, como um
 * e-mail, para o banco ou os logs. O banco confere o mesmo formato em toda tabela que guarda uma
 * chave. O {@link #toString()} dela nunca revela o valor.
 */
public record IdempotencyKey(String value) {

  /** Forma aceita da chave (um UUID cabe); é publicada pela API no cabeçalho. */
  public static final String FORMAT_PATTERN = "[A-Za-z0-9_-]{16,128}";

  private static final Pattern FORMAT = Pattern.compile(FORMAT_PATTERN);

  public IdempotencyKey {
    if (value == null || !FORMAT.matcher(value).matches()) {
      throw new InvalidIdempotencyKeyException();
    }
  }

  public static IdempotencyKey of(String value) {
    return new IdempotencyKey(value);
  }

  @Override
  public String toString() {
    return "IdempotencyKey[redacted]";
  }
}
