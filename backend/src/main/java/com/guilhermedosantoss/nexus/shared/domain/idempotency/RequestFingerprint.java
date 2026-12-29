package com.guilhermedosantoss.nexus.shared.domain.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What a request asked for, as the SHA-256 of its canonical form: tells a repetition of a request
 * from another request sent with the same {@link IdempotencyKey}.
 *
 * <p>Only the hash is stored, so the idempotency record holds none of the content. That is not a
 * way to store something secret: a hash of a value with few possibilities, such as a personal
 * document, is found by trying them all. Whoever builds a canonical form leaves such data out of
 * it.
 *
 * <p>Each kind of request has one place that writes its canonical form ({@code
 * ProvisioningFingerprint}, {@code PurchaseFingerprint}). A line feed separates the fields, so no
 * field may contain one: moving text from a field to its neighbour would otherwise go unnoticed.
 */
public record RequestFingerprint(String value) {

  private static final String SEPARATOR = "\n";
  private static final Pattern HEX_SHA_256 = Pattern.compile("[0-9a-f]{64}");

  public RequestFingerprint {
    Objects.requireNonNull(value, "value");
    if (!HEX_SHA_256.matcher(value).matches()) {
      throw new IllegalArgumentException("A fingerprint is a lower-case hex SHA-256");
    }
  }

  /**
   * The fingerprint of a request.
   *
   * @param form the kind of request and the version of its canonical form, such as {@code
   *     organization.create:v1}. The version lets the form evolve without a new form ever matching
   *     an old hash
   * @param fields the normalized fields, always in the same order
   * @throws IllegalArgumentException if a part contains the separator
   */
  public static RequestFingerprint of(String form, String... fields) {
    StringBuilder canonical = new StringBuilder(single(form));
    for (String field : fields) {
      canonical.append(SEPARATOR).append(single(field));
    }
    byte[] bytes = canonical.toString().getBytes(StandardCharsets.UTF_8);
    return new RequestFingerprint(HexFormat.of().formatHex(sha256(bytes)));
  }

  private static String single(String part) {
    if (part.contains(SEPARATOR)) {
      throw new IllegalArgumentException("A field of a canonical form is a single line");
    }
    return part;
  }

  private static byte[] sha256(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (NoSuchAlgorithmException impossible) {
      // Every Java platform must provide SHA-256 (java.security.MessageDigest specification).
      throw new IllegalStateException(impossible);
    }
  }
}
