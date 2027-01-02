package com.guilhermedosantoss.nexus.organizations.domain.identity;

import java.text.Normalizer;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * O nome que os colegas veem de uma pessoa ({@code GOV-27}): vem da claim {@code name} do provedor
 * de identidade na entrada, é limpo e só é guardado se sobrar algo utilizável.
 *
 * <p>Nunca é um identificador: não é único (duas pessoas podem ter o mesmo nome), nunca é comparado
 * para decidir quem alguém é, nunca é usado para autenticar ou autorizar. A identidade é sempre o
 * emissor e o subject; a referência interna é sempre o {@code IdentityId}.
 *
 * <p>A limpeza, nesta ordem: Unicode NFC; toda sequência de espaços (tabulações e quebras de linha
 * incluídas) vira um espaço; caracteres de controle e de direção de texto são retirados (eles
 * poderiam reordenar ou esconder texto onde o nome é mostrado); os espaços são reduzidos de novo, e
 * as pontas, aparadas. Se não sobra nada, ou sobram mais de {@value #MAXIMUM_LENGTH} code points,
 * não há nome. Um nome longo demais é descartado, e não cortado, porque um nome cortado poderia
 * virar outro, enganoso. A constraint {@code identities_display_name_valid} repete estas regras,
 * então o banco recusa o que esta classe não produziria.
 *
 * <p>Mostrá-lo continua sendo trabalho do cliente: é texto, e tem de ser escapado como texto onde
 * quer que apareça.
 */
public record DisplayName(String value) {

  /** Limite superior em code points, repetido pela constraint do banco. */
  public static final int MAXIMUM_LENGTH = 150;

  // Retirados, e não recusados: os controles C0 e C1 e os caracteres bidirecionais de incorporação,
  // sobreposição e isolamento. A constraint do banco os repete.
  private static final Pattern REMOVED =
      Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // UNICODE_CHARACTER_CLASS faz de \s a propriedade White_Space do Unicode, e não só os espaços
  // ASCII.
  private static final Pattern WHITESPACE_RUN =
      Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

  /**
   * Só aceita um valor já limpo; para entrada, use {@link #fromClaim(String)}.
   *
   * @throws IllegalArgumentException se o valor não é exatamente o que a limpeza produziria
   */
  public DisplayName {
    if (value == null || value.isEmpty() || !value.equals(clean(value)) || tooLong(value)) {
      throw new IllegalArgumentException("Not a clean display name");
    }
  }

  /**
   * O nome de exibição de uma claim, se algum sobrevive à limpeza.
   *
   * @param claim a claim {@code name} bruta do ID token validado; pode ser nula
   * @return o nome limpo, ou vazio quando a claim está ausente, em branco ou é longa demais
   */
  public static Optional<DisplayName> fromClaim(String claim) {
    if (claim == null) {
      return Optional.empty();
    }
    String cleaned = clean(claim);
    if (cleaned.isEmpty() || tooLong(cleaned)) {
      return Optional.empty();
    }
    return Optional.of(new DisplayName(cleaned));
  }

  // Os espaços primeiro, para uma tabulação ou quebra de linha entre duas palavras virar um espaço,
  // em vez de ser retirada como caractere de controle e colar as palavras; depois saem os
  // caracteres invisíveis; depois os espaços de novo, porque um caractere retirado pode deixar dois
  // espaços lado a lado.
  private static String clean(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    String spaced = WHITESPACE_RUN.matcher(composed).replaceAll(" ");
    String visible = REMOVED.matcher(spaced).replaceAll("");
    return WHITESPACE_RUN.matcher(visible).replaceAll(" ").strip();
  }

  private static boolean tooLong(String text) {
    return text.codePointCount(0, text.length()) > MAXIMUM_LENGTH;
  }

  @Override
  public String toString() {
    return value;
  }
}
