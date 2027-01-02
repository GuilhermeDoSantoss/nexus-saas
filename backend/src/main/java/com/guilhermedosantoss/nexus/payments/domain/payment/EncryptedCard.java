package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Um cartão que a página já cifrou com a chave do provedor, e o nome de quem o porta ({@code
 * PAY-08}).
 *
 * <p><b>Nem esta plataforma consegue abri-lo.</b> A cifra é feita no navegador, com uma chave cuja
 * metade privada só o provedor tem: o número, a validade e o código de segurança nunca chegam aqui
 * em claro ({@code GOV-19}). Mesmo assim ele cobra uma vez, então é tratado como segredo: segue
 * para o provedor durante a requisição, não é gravado e {@link #toString()} não o revela.
 *
 * <p><b>A forma é conferida para que um cartão em claro não passe por um cifrado.</b> O que se
 * aceita é longo como a saída de uma chave RSA, e o nome não tem dígitos: um número de cartão
 * digitado no campo do nome é recusado aqui. O preço dessa regra é o cartão de uma empresa com
 * número no nome, que precisa ser digitado sem ele.
 *
 * @param value o cartão cifrado, em base64, como o provedor o entregou à página
 * @param holder o nome impresso no cartão, que o provedor pede em claro
 * @param authentication a autenticação 3DS de quem o porta, nos meios que a exigem ({@link
 *     PaymentMethod#needsCardAuthentication})
 */
public record EncryptedCard(
    String value, String holder, Optional<CardAuthentication> authentication) {

  /** O maior nome que o provedor aceita para o portador. */
  public static final int LONGEST_HOLDER = 30;

  /**
   * O dobro do que produz a maior chave RSA em uso, para uma troca de chave não parar as vendas.
   */
  public static final int LONGEST_VALUE = 1368;

  /** O que produz uma chave de 1024 bits, menor do que qualquer uma que ainda se use. */
  public static final int SHORTEST_VALUE = 172;

  private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/]+={0,2}");

  /** Letras de qualquer idioma, com acento, e o que separa as partes de um nome, até de empresa. */
  private static final Pattern NAME = Pattern.compile("\\p{L}[\\p{L}\\p{M}'& .-]*");

  /** O apóstrofo que o teclado do celular escreve no lugar do que está impresso no cartão. */
  private static final Pattern PHONE_APOSTROPHE = Pattern.compile("[‘’]");

  public EncryptedCard {
    Objects.requireNonNull(value, "value");
    Objects.requireNonNull(holder, "holder");
    Objects.requireNonNull(authentication, "authentication");
    if (!isEncrypted(value) || !isName(holder)) {
      // Nada é repetido: pode ser justamente o cartão que alguém mandou em claro.
      throw new IllegalArgumentException("Not an encrypted card and the name on it");
    }
  }

  /** Um cartão cujo portador não foi autenticado. */
  public EncryptedCard(String value, String holder) {
    this(value, holder, Optional.empty());
  }

  /** O mesmo cartão, com a autenticação de quem o porta. */
  public EncryptedCard authenticatedBy(CardAuthentication holderAuthentication) {
    return new EncryptedCard(value, holder, Optional.of(holderAuthentication));
  }

  /**
   * O cartão que a página enviou; vazio quando ele não tem a forma de um cifrado, ou o nome não.
   */
  public static Optional<EncryptedCard> parse(String value, String holder) {
    Objects.requireNonNull(value, "value");
    String name =
        PHONE_APOSTROPHE.matcher(Objects.requireNonNull(holder, "holder").strip()).replaceAll("'");
    return isEncrypted(value) && isName(name)
        ? Optional.of(new EncryptedCard(value, name))
        : Optional.empty();
  }

  private static boolean isEncrypted(String value) {
    return value.length() >= SHORTEST_VALUE
        && value.length() <= LONGEST_VALUE
        && value.length() % 4 == 0
        && BASE64.matcher(value).matches();
  }

  private static boolean isName(String holder) {
    return holder.length() <= LONGEST_HOLDER && NAME.matcher(holder).matches();
  }

  @Override
  public String toString() {
    return "EncryptedCard[redacted]";
  }
}
