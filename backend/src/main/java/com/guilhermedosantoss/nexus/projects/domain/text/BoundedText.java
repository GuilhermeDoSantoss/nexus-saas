package com.guilhermedosantoss.nexus.projects.domain.text;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * As duas regras de texto do módulo de projetos, comuns a projetos e tarefas, para um nome e um
 * título, ou duas descrições, nunca poderem se afastar: uma linha (nomes, títulos) e várias linhas
 * (descrições). Cada objeto de valor mantém o próprio limite e o próprio erro; esta classe só
 * normaliza e confere.
 *
 * <p><b>O que as regras recusam, e por quê.</b> Caracteres de controle e os de formatação
 * bidirecional, que podem fazer um texto ser lido diferente do que está gravado; numa linha só,
 * também toda quebra de linha. O texto é composto em NFC para o mesmo texto visível ser sempre
 * gravado do mesmo jeito, e as constraints do banco conferem o NFC de novo.
 */
public final class BoundedText {

  // Caracteres de controle e de formatação bidirecional.
  private static final Pattern FORBIDDEN_ON_ONE_LINE =
      Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // Os mesmos, menos o LF.
  private static final Pattern FORBIDDEN_ON_LINES =
      Pattern.compile("[\\x00-\\x09\\x0B-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // UNICODE_CHARACTER_CLASS faz de \s a propriedade White_Space do Unicode, e não só os espaços
  // ASCII.
  private static final Pattern WHITESPACE_RUN =
      Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

  private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n?");

  private BoundedText() {}

  /** NFC, toda sequência de espaços como um espaço, sem espaço nas pontas. */
  public static String normalizeOneLine(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return WHITESPACE_RUN.matcher(composed).replaceAll(" ").strip();
  }

  /** NFC, quebras de linha do Windows e do Mac antigo como LF, sem espaços nas pontas. */
  public static String normalizeLines(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return LINE_BREAK.matcher(composed).replaceAll("\n").strip();
  }

  /**
   * Se um valor normalizado de uma linha tem de 1 a {@code maximum} code points e nada recusado.
   */
  public static boolean isValidOneLine(String normalized, int maximum) {
    return withinBounds(normalized, maximum) && !FORBIDDEN_ON_ONE_LINE.matcher(normalized).find();
  }

  /**
   * Se um valor normalizado de várias linhas tem de 1 a {@code maximum} code points e nada
   * recusado.
   */
  public static boolean isValidLines(String normalized, int maximum) {
    return withinBounds(normalized, maximum) && !FORBIDDEN_ON_LINES.matcher(normalized).find();
  }

  private static boolean withinBounds(String normalized, int maximum) {
    int length = normalized.codePointCount(0, normalized.length());
    return length >= 1 && length <= maximum;
  }
}
