package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The code that pays a Pix: the text the payer copies, and the one the QR code is drawn from.
 *
 * <p>Opaque: it is produced by the provider and handed to the payer unchanged. The shape is checked
 * only to refuse what could not be a code: empty, unreasonably long, or with a control character,
 * which would not survive being copied. The provider does not document a maximum length; the limit
 * here is a generous bound on what is stored, not a rule of the Pix.
 *
 * <p>Whoever has the code can pay the charge, and it names who receives the money, so it is shown
 * only to who may see the payment, is erased when the payment is finished, and never appears in a
 * log: {@link #toString()} does not reveal it.
 *
 * @param value 1 to 1024 characters, none of them a control character
 */
public record PixCode(String value) {

  private static final Pattern SHAPE = Pattern.compile("\\P{Cntrl}{1,1024}");

  public PixCode {
    Objects.requireNonNull(value, "value");
    if (!SHAPE.matcher(value).matches()) {
      // The value is not repeated: it is outside data that failed the check.
      throw new IllegalArgumentException("Not the code of a Pix");
    }
  }

  @Override
  public String toString() {
    return "PixCode[redacted]";
  }
}
