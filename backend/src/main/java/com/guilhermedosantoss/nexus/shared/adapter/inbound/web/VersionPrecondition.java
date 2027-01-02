package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A forma HTTP da versão de um recurso, para a concorrência otimista ({@code API-04}, ADR-006): a
 * {@code ETag} forte de uma leitura e a {@link VersionCondition} que um valor de {@code If-Match}
 * significa.
 *
 * <p><b>O que decide, e o que não decide.</b> Esta classe só traduz cabeçalhos e nunca recusa uma
 * requisição por conta própria: um cabeçalho ausente, curinga ou inválido vira uma condição que o
 * caso de uso avalia depois das conferências normais (RFC 9110, seção 13.2.1), então uma permissão
 * recusada ou uma membership revogada vence qualquer precondição. A etiqueta não é segredo e não
 * concede nada.
 *
 * <p><b>A etiqueta.</b> É uma etiqueta de entidade forte, feita da versão e, quando a representação
 * do recurso muda conforme quem chama, de uma variante que nomeia essa diferença: {@code "7"} para
 * um projeto, {@code "7.owner"} para uma organização, cujo corpo mostra o papel de quem chama. A
 * RFC 9110, seção 8.8.1, exige que um validador forte mude sempre que algo observável muda no corpo
 * de um {@code 200} a um {@code GET}; por isso, um corpo que mostra o papel de quem chama tem de
 * levar o papel na etiqueta, ou uma mudança de papel a deixaria igual.
 *
 * <p><b>Formas de {@code If-Match}</b> (RFC 9110, seções 13.1.1, 5.3, 5.6.1.2 e 8.8.3; RFC 6585,
 * seção 3) e a resposta depois de avaliadas:
 *
 * <ul>
 *   <li>Ausente: {@code 428 request.precondition_required}. Uma mudança sem precondição é
 *       exatamente a atualização perdida que este contrato evita.
 *   <li>{@code *}: também {@code 428}. É HTTP válido e verdadeiro para todo recurso que existe,
 *       então não consegue mostrar que o cliente trabalhou sobre a cópia atual, o objetivo que a
 *       RFC 6585 dá à exigência de requisições condicionais. Recusá-lo é uma regra do Nexus, não um
 *       erro de sintaxe.
 *   <li>Uma lista de etiquetas, que é também o que são várias linhas de {@code If-Match} (seção
 *       5.3): verdadeira quando alguma etiqueta listada é igual à atual na comparação forte.
 *       Etiquetas fracas nunca são iguais, nem as fortes que esta API não emitiu, nem as de outra
 *       variante. Elementos vazios são ignorados (seção 5.6.1.2). Sem etiqueta que possa ser igual:
 *       o {@code 412} do recurso.
 *   <li>O que não é {@code *} nem uma lista assim, {@code *} dentro de uma lista (que a seção
 *       13.1.1 chama de inválido) ou mais de {@link #MAX_LIST_ELEMENTS} elementos: {@code 400
 *       request.invalid_precondition}.
 * </ul>
 *
 * <p>Uma mudança já aplicada ainda recebe {@code 412} quando a precondição falha: a RFC 9110
 * permite um {@code 2xx} nesse caso e recomenda rigor nos recursos que várias pessoas editam.
 */
public final class VersionPrecondition {

  /**
   * Máximo de elementos de uma lista, contados os vazios. A RFC 9110, seção 5.6.1.2, pede que se
   * aceite "uma quantidade razoável"; um cliente que leu um recurso precisa de uma etiqueta, e mais
   * algumas cobrem repetições, então isto limita o trabalho que uma requisição pode causar sem
   * restringir o uso real.
   */
  public static final int MAX_LIST_ELEMENTS = 16;

  private static final String VARIANT_SEPARATOR = ".";
  private static final Pattern VARIANT = Pattern.compile("[a-z0-9_]{1,32}");
  private static final Pattern VERSION = Pattern.compile("\\d{1,18}");

  private VersionPrecondition() {}

  /**
   * A {@code ETag} forte de {@code version}, para uma representação igual para todos os que podem
   * lê-la (um projeto, PRJ-01).
   */
  public static String entityTag(long version) {
    return "\"" + opaque(version, null) + "\"";
  }

  /**
   * A {@code ETag} forte de {@code version} na representação que {@code variant} nomeia.
   *
   * @param variant o que torna diferente a representação de quem chama, em {@code [a-z0-9_]{1,32}}
   */
  public static String entityTag(long version, String variant) {
    return "\"" + opaque(version, checkedVariant(variant)) + "\"";
  }

  /**
   * O que um valor de {@code If-Match} significa numa representação igual para todos (um projeto,
   * PRJ-03): as versões das etiquetas fortes da lista que {@link #entityTag(long)} poderia ter
   * emitido. Uma etiqueta emitida com variante nunca é igual aqui.
   *
   * @param ifMatch o valor do cabeçalho, com as linhas repetidas unidas por vírgulas, ou {@code
   *     null} quando ausente
   */
  public static VersionCondition condition(String ifMatch) {
    return parse(ifMatch, null);
  }

  /**
   * O que um valor de {@code If-Match} significa na representação que {@code variant} nomeia: as
   * versões das etiquetas fortes da lista que esta API poderia ter emitido para essa variante.
   *
   * @param ifMatch o valor do cabeçalho, com as linhas repetidas unidas por vírgulas, ou {@code
   *     null} quando ausente
   * @param variant a variante da representação atual de quem chama
   */
  public static VersionCondition condition(String ifMatch, String variant) {
    return parse(ifMatch, checkedVariant(variant));
  }

  private static VersionCondition parse(String ifMatch, String variant) {
    if (ifMatch == null) {
      return VersionCondition.absent();
    }
    String value = ifMatch.strip();
    if (value.equals("*")) {
      return VersionCondition.wildcard();
    }
    Set<Long> versions = new LinkedHashSet<>();
    // [ entity-tag ] *( OWS "," OWS [ entity-tag ] ), percorrido à mão: a vírgula é um caractere
    // válido dentro de uma etiqueta opaca, então separar por vírgulas cortaria etiquetas válidas.
    int position = 0;
    int elements = 0;
    while (true) {
      if (++elements > MAX_LIST_ELEMENTS) {
        return VersionCondition.invalid();
      }
      position = skipWhitespace(value, position);
      if (position < value.length() && value.charAt(position) != ',') {
        boolean weak = value.startsWith("W/", position);
        int open = weak ? position + 2 : position;
        if (open >= value.length() || value.charAt(open) != '"') {
          return VersionCondition.invalid();
        }
        int close = open + 1;
        while (close < value.length() && isTagCharacter(value.charAt(close))) {
          close++;
        }
        if (close >= value.length() || value.charAt(close) != '"') {
          return VersionCondition.invalid();
        }
        // Comparação forte: uma etiqueta fraca nunca é igual, então não contribui com versão.
        Long version = weak ? null : versionOf(value.substring(open + 1, close), variant);
        if (version != null) {
          versions.add(version);
        }
        position = skipWhitespace(value, close + 1);
      }
      if (position >= value.length()) {
        return VersionCondition.anyOf(versions);
      }
      if (value.charAt(position) != ',') {
        return VersionCondition.invalid();
      }
      position++;
    }
  }

  // etagc = %x21 / %x23-7E / obs-text: todo ASCII visível, menos as aspas duplas, e os bytes acima
  // de 0x7F, que o contêiner entrega como caracteres até U+00FF.
  private static boolean isTagCharacter(char c) {
    return c == 0x21 || (c >= 0x23 && c <= 0x7E) || (c >= 0x80 && c <= 0xFF);
  }

  private static int skipWhitespace(String value, int position) {
    int next = position;
    while (next < value.length() && (value.charAt(next) == ' ' || value.charAt(next) == '\t')) {
      next++;
    }
    return next;
  }

  // A versão que um valor opaco nomeia nesta variante (sem variante: a versão sozinha), ou null
  // quando não é uma etiqueta que esta API poderia ter emitido para ela: essas nunca são iguais na
  // comparação forte.
  private static Long versionOf(String opaque, String variant) {
    if (variant == null) {
      return VERSION.matcher(opaque).matches() ? Long.valueOf(opaque) : null;
    }
    String suffix = VARIANT_SEPARATOR + variant;
    if (!opaque.endsWith(suffix)) {
      return null;
    }
    String number = opaque.substring(0, opaque.length() - suffix.length());
    return VERSION.matcher(number).matches() ? Long.valueOf(number) : null;
  }

  private static String opaque(long version, String variant) {
    if (version < 0) {
      throw new IllegalArgumentException("A version is never negative");
    }
    return variant == null ? Long.toString(version) : version + VARIANT_SEPARATOR + variant;
  }

  private static String checkedVariant(String variant) {
    Objects.requireNonNull(variant, "variant");
    if (!VARIANT.matcher(variant).matches()) {
      throw new IllegalArgumentException("A variant is [a-z0-9_]{1,32}");
    }
    return variant;
  }
}
