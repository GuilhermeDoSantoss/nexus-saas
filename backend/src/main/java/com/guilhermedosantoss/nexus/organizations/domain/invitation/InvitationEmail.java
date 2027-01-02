package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import java.util.Locale;

/**
 * O destinatário de um convite ({@code ACC-03}), normalizado uma vez, para a criação, a conferência
 * de duplicata, a listagem e a aceitação ({@code ACC-04}, {@code GOV-30}) compararem todas o mesmo
 * valor.
 *
 * <p>Normalização: os espaços das pontas são aparados e o endereço inteiro vai para minúsculas (o
 * provedor de identidade guarda os endereços em minúsculas, então a comparação na aceitação
 * continua exata). Nenhuma reescrita própria de um provedor (pontos e sufixos com "+" são
 * mantidos): dois endereços assim podem ser de duas pessoas. A validação é só estrutural, de
 * propósito (um {@code @}, um domínio com ponto, sem espaços nem caracteres de controle, no máximo
 * 254 caracteres, com uma parte local de no máximo 64); nunca se confere se o endereço existe, e
 * nada revela se ele é de alguém da plataforma.
 *
 * <p>A constraint {@code invitations_email_valid} repete estas regras.
 */
public record InvitationEmail(String value) {

  /** O menor endereço aceito ({@code a@b.co}). É público: o contrato da API o publica. */
  public static final int MINIMUM_LENGTH = 6;

  /**
   * O maior endereço aceito (limite de caminho da RFC 5321). É público: o contrato da API o
   * publica.
   */
  public static final int MAXIMUM_LENGTH = 254;

  private static final int MAXIMUM_LOCAL_PART = 64;

  /**
   * Só aceita um endereço válido e já normalizado; para entrada, use {@link #of(String)}.
   *
   * @throws InvalidInvitationEmailException se o valor não está normalizado ou não é válido
   */
  public InvitationEmail {
    if (value == null
        || value.length() < MINIMUM_LENGTH
        || value.length() > MAXIMUM_LENGTH
        || !value.equals(value.strip().toLowerCase(Locale.ROOT))
        || !hasAddressShape(value)) {
      throw new InvalidInvitationEmailException();
    }
  }

  /**
   * Um {@code @} depois de uma parte local de 1 a 64 caracteres, nenhum espaço ou caractere de
   * controle em lugar nenhum e um domínio com um ponto que não é nem o primeiro nem o último
   * caractere dele. É a mesma regra da expressão anterior {@code
   * [^@\s\p{Cntrl}]{1,64}@[^@\s\p{Cntrl}]+\.[^@\s\p{Cntrl}]+} e da constraint {@code
   * invitations_email_valid}, conferida numa passada linear: aquela expressão podia dividir o
   * domínio em qualquer um dos pontos dele e retroceder em tempo polinomial com uma entrada como
   * {@code !@!.!.!.…}, e agora o endereço também vem do provedor de identidade ({@code ACC-04}).
   */
  private static boolean hasAddressShape(String value) {
    int at = value.indexOf('@');
    if (at < 1 || at > MAXIMUM_LOCAL_PART || at != value.lastIndexOf('@')) {
      return false;
    }
    for (int index = 0; index < value.length(); index++) {
      char character = value.charAt(index);
      // \s e \p{Cntrl} juntos são exatamente U+0000 a U+0020 e U+007F.
      if (character <= ' ' || character == '\u007f') {
        return false;
      }
    }
    String domain = value.substring(at + 1);
    int firstInnerDot = domain.indexOf('.', 1);
    return firstInnerDot > 0 && firstInnerDot < domain.length() - 1;
  }

  /** Normaliza e valida um endereço informado por quem convida. */
  public static InvitationEmail of(String text) {
    if (text == null) {
      throw new InvalidInvitationEmailException();
    }
    return new InvitationEmail(text.strip().toLowerCase(Locale.ROOT));
  }

  /** Um endereço é dado pessoal: por este tipo, ele nunca vai para logs ou mensagens de exceção. */
  @Override
  public String toString() {
    return "InvitationEmail[<redacted>]";
  }
}
