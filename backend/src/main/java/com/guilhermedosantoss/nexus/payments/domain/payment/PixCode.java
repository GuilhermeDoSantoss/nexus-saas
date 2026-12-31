package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * O código que paga um Pix: o texto que a pessoa copia, e aquele de que o QR code é desenhado.
 *
 * <p>É opaco: o provedor o produz, e ele é entregue a quem paga sem mudança. A forma só é conferida
 * para recusar o que não poderia ser um código: vazio, longo demais, ou com um caractere de
 * controle, que não sobreviveria à cópia. O provedor não documenta um tamanho máximo; o limite
 * daqui é uma folga sobre o que se guarda, e não uma regra do Pix.
 *
 * <p>Quem tem o código pode pagar a cobrança, e ele diz quem recebe o dinheiro. Por isso só é
 * mostrado a quem pode ver o pagamento, é apagado quando o pagamento termina, e nunca aparece num
 * log: {@link #toString()} não o revela.
 *
 * @param value de 1 a 1024 caracteres, nenhum deles de controle
 */
public record PixCode(String value) {

  private static final Pattern SHAPE = Pattern.compile("\\P{Cntrl}{1,1024}");

  public PixCode {
    Objects.requireNonNull(value, "value");
    if (!SHAPE.matcher(value).matches()) {
      // O valor não é repetido: é um dado de fora que não passou na conferência.
      throw new IllegalArgumentException("Not the code of a Pix");
    }
  }

  @Override
  public String toString() {
    return "PixCode[redacted]";
  }
}
