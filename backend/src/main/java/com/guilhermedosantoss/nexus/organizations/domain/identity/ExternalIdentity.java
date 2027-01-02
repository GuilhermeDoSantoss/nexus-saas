package com.guilhermedosantoss.nexus.organizations.domain.identity;

import java.util.Objects;

/**
 * O nome que um provedor de identidade dá a um principal: o par emissor ({@code iss}) e subject
 * ({@code sub}) do OpenID Connect.
 *
 * <p>Por que o par e mais nada: o subject só é único dentro do emissor e é a única claim que o
 * provedor promete nunca reatribuir. Um endereço de e-mail muda, é reaproveitado e pode ser
 * reivindicado em outro provedor, então aqui ele nunca identifica ninguém; duas contas com o mesmo
 * e-mail em dois emissores são duas identidades, nunca juntadas automaticamente.
 *
 * <p>Invariante: os valores são mantidos exatamente como o token validado os traz. Sem aparar,
 * mudar maiúsculas ou normalizar a URL: o OpenID Connect compara emissores e subjects como strings
 * exatas, e qualquer normalização poderia levar dois principais diferentes a uma identidade só.
 * Valores que nenhum provedor que cumpre o padrão pode produzir (vazio, em branco, com caracteres
 * de controle, um subject maior que os 255 caracteres que a especificação permite, um emissor que
 * não é uma URL http(s)) são recusados, em vez de consertados.
 *
 * <p>De onde os valores vêm não é assunto deste tipo, mas é a precondição dele: eles têm de ser
 * lidos de um token cuja assinatura, emissor, audiência e vencimento já foram validados, nunca de
 * um cabeçalho, parâmetro ou corpo. Por isso um valor inválido é um erro de programação e é
 * comunicado como {@link IllegalArgumentException}, como em {@code IdentityId}.
 *
 * @param issuer a claim {@code iss}, uma URL http(s) absoluta
 * @param subject a claim {@code sub}, única dentro do emissor
 */
public record ExternalIdentity(String issuer, String subject) {

  /** OpenID Connect Core 1.0, seção 2: um subject nunca passa de 255 caracteres ASCII. */
  public static final int MAX_SUBJECT_LENGTH = 255;

  /** Limite do emissor, repetido pela constraint do banco; emissores reais são bem mais curtos. */
  public static final int MAX_ISSUER_LENGTH = 2048;

  /**
   * Valida os dois valores sem mudá-los.
   *
   * @throws NullPointerException se um valor é nulo
   * @throws IllegalArgumentException se um valor não pode vir de um provedor que cumpre o padrão
   */
  public ExternalIdentity {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    if (issuer.length() > MAX_ISSUER_LENGTH
        || !(issuer.startsWith("https://") || issuer.startsWith("http://"))
        || issuer.length() <= issuer.indexOf("://") + 3
        || containsWhitespaceOrControl(issuer)) {
      throw new IllegalArgumentException("The issuer must be an absolute http(s) URL");
    }
    if (subject.isEmpty()
        || subject.length() > MAX_SUBJECT_LENGTH
        || containsWhitespaceOrControl(subject)) {
      throw new IllegalArgumentException(
          "The subject must have 1 to " + MAX_SUBJECT_LENGTH + " visible characters");
    }
  }

  private static boolean containsWhitespaceOrControl(String value) {
    return value
        .codePoints()
        .anyMatch(
            codePoint -> Character.isWhitespace(codePoint) || Character.isISOControl(codePoint));
  }

  /**
   * Não imprime o subject, de propósito: ele identifica uma pessoa, e este valor vai parar em
   * mensagens de exceção e logs por acidente muito mais vezes do que de propósito.
   */
  @Override
  public String toString() {
    return "ExternalIdentity[issuer=" + issuer + ", subject=<redacted>]";
  }
}
