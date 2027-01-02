package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Para que um cursor foi emitido, numa forma curta o bastante para viajar dentro dele ({@code
 * API-02}): a organização e, onde a lista os tem, o projeto e os filtros.
 *
 * <p>O FR-API-04 pede que um cursor de outra organização seja recusado com {@code 400}. O Row-Level
 * Security já mantém fora as linhas da outra organização, então isto não isola nada: faz um cursor
 * reaproveitado em outra lista falhar às claras, em vez de posicionar em silêncio uma lista
 * diferente.
 *
 * <p>A impressão são os primeiros 64 bits de um SHA-256. Ela não é segredo, não concede nada e não
 * é uma assinatura: qualquer um pode calculá-la, e uma forjada só posiciona a lista de quem a
 * enviou.
 */
public final class CursorScope {

  private static final int FINGERPRINT_BYTES = 8;

  private CursorScope() {}

  /**
   * A impressão de {@code parts}, nessa ordem. As partes têm de ter formatos fechados, sem {@code
   * /}, que as separa; do contrário, dois escopos diferentes poderiam dar o mesmo texto.
   */
  public static String fingerprint(String... parts) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(String.join("/", parts).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest, 0, FINGERPRINT_BYTES);
    } catch (NoSuchAlgorithmException unavailable) {
      // Toda plataforma Java tem de oferecer SHA-256; a falta dele é um ambiente de execução
      // quebrado.
      throw new IllegalStateException("SHA-256 is unavailable", unavailable);
    }
  }
}
