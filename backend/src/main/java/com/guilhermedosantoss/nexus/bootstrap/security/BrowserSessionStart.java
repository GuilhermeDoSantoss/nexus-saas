package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.Objects;

/**
 * Quando uma sessão do navegador foi autenticada e usada pela última vez, guardado em atributos da
 * sessão ({@code IAM-06}).
 *
 * <p>É escrito uma vez, na entrada, depois da troca do identificador da sessão, então os instantes
 * pertencem à sessão autenticada e nunca à anônima que levou o pedido de entrada. Só o servidor os
 * lê; eles nunca chegam ao navegador.
 *
 * @param signedInAt o instante em que a entrada terminou; o limite absoluto conta dele
 * @param lastUsedAt o instante da última requisição aceita; o limite de inatividade conta dele
 */
record BrowserSessionStart(Instant signedInAt, Instant lastUsedAt) {

  static final String SIGNED_IN_AT = BrowserSessionStart.class.getName() + ".SIGNED_IN_AT";
  static final String LAST_USED_AT = BrowserSessionStart.class.getName() + ".LAST_USED_AT";

  BrowserSessionStart {
    Objects.requireNonNull(signedInAt, "signedInAt");
    Objects.requireNonNull(lastUsedAt, "lastUsedAt");
  }

  /** Marca {@code session} como autenticada em {@code now}. */
  static void mark(HttpSession session, Instant now) {
    session.setAttribute(SIGNED_IN_AT, now);
    session.setAttribute(LAST_USED_AT, now);
  }

  /** As marcas de {@code session}, ou {@code null} numa sessão que não entrou. */
  static BrowserSessionStart of(HttpSession session) {
    if (session.getAttribute(SIGNED_IN_AT) instanceof Instant signedIn
        && session.getAttribute(LAST_USED_AT) instanceof Instant lastUsed) {
      return new BrowserSessionStart(signedIn, lastUsed);
    }
    return null;
  }

  /** Renova o limite de inatividade de {@code session}; o absoluto nunca é renovado. */
  static void recordUse(HttpSession session, Instant now) {
    session.setAttribute(LAST_USED_AT, now);
  }
}
