package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A forma de transporte de um cursor de paginação ({@code API-02}): o tipo da lista e os campos da
 * posição, em Base64 para URL, sem preenchimento, de {@code tipo:campo:campo}.
 *
 * <p><b>O que ele é e o que não é.</b> Opaco quer dizer que o cliente não o monta nem o edita, e
 * não que seja secreto ou assinado: Base64 é uma codificação, e qualquer pessoa lê um cursor. Isso
 * é aceitável porque o cursor só diz onde uma lista continua. Cada página é uma requisição nova,
 * que passa de novo pelo tenant resolver, pela matriz de permissões e pela Row-Level Security; o
 * tenant vem da rota, nunca do cursor. Um cursor editado consegue, no máximo, começar a lista de
 * quem chama em outra posição, dentro do que essa pessoa já pode ler. Assiná-lo não protegeria nada
 * a mais e traria uma chave para gerenciar.
 *
 * <p><b>Vínculo.</b> O tipo nomeia a lista e, quando ela tem filtro, o valor do filtro (por
 * exemplo, {@code member-active}). O cursor de uma lista, ou da mesma lista com outro filtro, não é
 * decodificado: um cliente nunca mistura posições de duas ordens diferentes.
 *
 * <p><b>Validação.</b> O cursor é entrada não confiável: tamanho limitado, Base64 estrito, ASCII
 * imprimível, o tipo esperado e exatamente a quantidade esperada de campos não vazios. Interpretar
 * cada campo (um identificador, uma hora) fica com o codec da própria lista, que conhece os seus
 * tipos; a hora passa por {@link ClientInstant}.
 */
public final class OpaqueCursor {

  /**
   * O maior cursor aceito. O maior emitido hoje é o do histórico de um projeto (tipo, hora,
   * identificador e impressão digital da organização e do projeto), com 115 caracteres.
   */
  public static final int MAX_LENGTH = 128;

  private static final Pattern KIND = Pattern.compile("[a-z][a-z-]{0,31}");
  private static final Pattern FIELD = Pattern.compile("[A-Za-z0-9._-]{1,64}");

  private OpaqueCursor() {}

  /**
   * Codifica uma posição da lista {@code kind}.
   *
   * @throws IllegalArgumentException se o tipo ou um campo tem um caractere reservado pelo formato
   */
  public static String encode(String kind, List<String> fields) {
    requireKind(kind);
    Objects.requireNonNull(fields, "fields");
    if (fields.isEmpty()) {
      throw new IllegalArgumentException("A cursor needs at least one field");
    }
    StringBuilder text = new StringBuilder(kind);
    for (String field : fields) {
      if (field == null || !FIELD.matcher(field).matches()) {
        throw new IllegalArgumentException("A cursor field must be 1 to 64 safe characters");
      }
      text.append(':').append(field);
    }
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(text.toString().getBytes(StandardCharsets.US_ASCII));
  }

  /**
   * Os campos de um cursor da lista {@code kind}, ou vazio quando o valor não é um cursor dela:
   * longo demais, fora do Base64, de outra lista ou filtro, ou sem exatamente {@code fieldCount}
   * campos.
   */
  public static Optional<List<String>> decode(String cursor, String kind, int fieldCount) {
    requireKind(kind);
    if (cursor == null || cursor.isEmpty() || cursor.length() > MAX_LENGTH) {
      return Optional.empty();
    }
    String text;
    try {
      text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
    } catch (IllegalArgumentException notBase64) {
      return Optional.empty();
    }
    String prefix = kind + ":";
    if (!text.startsWith(prefix)) {
      return Optional.empty();
    }
    List<String> fields = List.of(text.substring(prefix.length()).split(":", -1));
    if (fields.size() != fieldCount
        || !fields.stream().allMatch(field -> FIELD.matcher(field).matches())) {
      return Optional.empty();
    }
    return Optional.of(fields);
  }

  private static void requireKind(String kind) {
    if (kind == null || !KIND.matcher(kind).matches()) {
      throw new IllegalArgumentException("A cursor kind is a short lower-case word");
    }
  }
}
