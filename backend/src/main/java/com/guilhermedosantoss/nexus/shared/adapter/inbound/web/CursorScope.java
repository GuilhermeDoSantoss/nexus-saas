package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * What a cursor was issued for, in a form short enough to travel inside it ({@code API-02}): the
 * organization, and the project and the filters where the list has them.
 *
 * <p>FR-API-04 asks that a cursor of another organization be refused with {@code 400}. Row-Level
 * Security already keeps the other organization's rows out, so this isolates nothing: it makes a
 * cursor reused in another list fail loudly instead of silently positioning a different one.
 *
 * <p>The fingerprint is the first 64 bits of a SHA-256. It is not a secret, grants nothing and is
 * not a signature: anybody can compute it, and a forged one only positions the caller's own list.
 */
public final class CursorScope {

  private static final int FINGERPRINT_BYTES = 8;

  private CursorScope() {}

  /**
   * The fingerprint of {@code parts}, in that order. The parts must be of closed shapes without
   * {@code /}, which separates them; otherwise two different scopes could read the same.
   */
  public static String fingerprint(String... parts) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(String.join("/", parts).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest, 0, FINGERPRINT_BYTES);
    } catch (NoSuchAlgorithmException unavailable) {
      // Every Java platform must provide SHA-256; its absence is a broken runtime.
      throw new IllegalStateException("SHA-256 is unavailable", unavailable);
    }
  }
}
