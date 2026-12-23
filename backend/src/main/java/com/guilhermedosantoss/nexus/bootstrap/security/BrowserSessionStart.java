package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.Objects;

/**
 * When a browser session was signed in and last used, kept as session attributes ({@code IAM-06}).
 *
 * <p>Written once at sign-in, after the session id was changed, so the instants belong to the
 * signed-in session and never to the anonymous one that carried the login request. Only the server
 * reads them; they never reach the browser.
 *
 * @param signedInAt the instant the sign-in completed; the absolute limit counts from it
 * @param lastUsedAt the instant of the last accepted request; the idle limit counts from it
 */
record BrowserSessionStart(Instant signedInAt, Instant lastUsedAt) {

  static final String SIGNED_IN_AT = BrowserSessionStart.class.getName() + ".SIGNED_IN_AT";
  static final String LAST_USED_AT = BrowserSessionStart.class.getName() + ".LAST_USED_AT";

  BrowserSessionStart {
    Objects.requireNonNull(signedInAt, "signedInAt");
    Objects.requireNonNull(lastUsedAt, "lastUsedAt");
  }

  /** Marks {@code session} as signed in at {@code now}. */
  static void mark(HttpSession session, Instant now) {
    session.setAttribute(SIGNED_IN_AT, now);
    session.setAttribute(LAST_USED_AT, now);
  }

  /** The marks of {@code session}, or {@code null} for a session that has not signed in. */
  static BrowserSessionStart of(HttpSession session) {
    if (session.getAttribute(SIGNED_IN_AT) instanceof Instant signedIn
        && session.getAttribute(LAST_USED_AT) instanceof Instant lastUsed) {
      return new BrowserSessionStart(signedIn, lastUsed);
    }
    return null;
  }

  /** Renews the idle limit of {@code session}; the absolute limit is never renewed. */
  static void recordUse(HttpSession session, Instant now) {
    session.setAttribute(LAST_USED_AT, now);
  }
}
