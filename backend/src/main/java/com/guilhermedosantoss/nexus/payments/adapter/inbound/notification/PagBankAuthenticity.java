package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Whether a message really comes from PagBank ({@code PAY-05}, {@code FR-PAY-12}, ADR-007, section
 * 6). It answers yes only with a proof in hand: without a credential to check with, without the
 * header, or with anything that cannot be read, the answer is no.
 *
 * <p><b>Two mechanisms, because the provider documents two</b>, and only the sandbox can say which
 * one comes with the notifications of an order:
 *
 * <ul>
 *   <li>{@value #SIGNATURE_HEADER}: ECDSA signatures of the body ({@code SHA256withECDSA}), checked
 *       with the public key that the provider publishes for this purpose. Several signatures may
 *       come while the provider replaces its key, and one valid is enough. More than one key can be
 *       configured for the same reason. This is the one to prefer: what is kept here cannot be used
 *       to forge a message.
 *   <li>{@value #DIGEST_HEADER}: SHA-256 of the account token, a hyphen and the body, in lower-case
 *       hexadecimal. Whoever has one message of this kind can extend it with bytes of their own and
 *       compute the digest of the result, without knowing the token. It does not matter here: the
 *       reader refuses whatever follows the message ({@link PagBankMessage}), and nothing that a
 *       message says is believed anyway.
 * </ul>
 *
 * <p>Each one is accepted only when its credential is configured. An installation configures the
 * one that its account delivers, because the weaker of the two is the one that decides.
 *
 * <p>Both are computed over the bytes as they arrived. A body parsed and written again is another
 * body, and no proof would match.
 */
public final class PagBankAuthenticity {

  static final String SIGNATURE_HEADER = "x-payload-signature";
  static final String DIGEST_HEADER = "x-authenticity-token";

  /**
   * How many signatures of one message are checked. Each costs a public key operation, spent on
   * whoever sends the request; the provider sends one, or two while it replaces its key.
   */
  private static final int MOST_SIGNATURES = 4;

  private final List<PublicKey> webhookKeys;
  private final Optional<String> accountToken;

  private PagBankAuthenticity(List<PublicKey> webhookKeys, Optional<String> accountToken) {
    this.webhookKeys = webhookKeys;
    this.accountToken = accountToken;
  }

  /**
   * @param webhookPublicKeys the keys that the provider publishes to check its notifications, as it
   *     publishes them: Base64 of the X.509 form. Empty when that mechanism is not used
   * @param accountToken the token of the account at the provider; blank when that mechanism is not
   *     used
   * @throws IllegalArgumentException if a key cannot be read. It stops the application at startup:
   *     the alternative is to refuse every notification and find out later
   */
  public static PagBankAuthenticity of(List<String> webhookPublicKeys, String accountToken) {
    Objects.requireNonNull(webhookPublicKeys, "webhookPublicKeys");
    Objects.requireNonNull(accountToken, "accountToken");
    return new PagBankAuthenticity(
        webhookPublicKeys.stream().map(PagBankAuthenticity::key).toList(),
        Optional.of(accountToken.strip()).filter(token -> !token.isEmpty()));
  }

  private static PublicKey key(String encoded) {
    try {
      return KeyFactory.getInstance("EC")
          .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(encoded.strip())));
    } catch (GeneralSecurityException | IllegalArgumentException unreadable) {
      throw new IllegalArgumentException(
          "A webhook public key is not the Base64 of an elliptic curve key in X.509 form",
          unreadable);
    }
  }

  /**
   * Whether one of the mechanisms in use proves that PagBank sent {@code body}.
   *
   * @param signatures the values of {@value #SIGNATURE_HEADER}, as they came
   * @param digests the values of {@value #DIGEST_HEADER}, as they came
   * @param body the bytes of the request, as they came
   */
  boolean proves(List<String> signatures, List<String> digests, byte[] body) {
    return isSigned(signatures, body) || isDigested(digests, body);
  }

  private boolean isSigned(List<String> headers, byte[] body) {
    if (webhookKeys.isEmpty()) {
      return false;
    }
    return headers.stream()
        .flatMap(PagBankAuthenticity::separated)
        .limit(MOST_SIGNATURES)
        .map(PagBankAuthenticity::decoded)
        .flatMap(Optional::stream)
        .anyMatch(
            signature -> webhookKeys.stream().anyMatch(key -> verifies(key, signature, body)));
  }

  /** The provider documents one signature for each value, or a list, also between brackets. */
  private static Stream<String> separated(String header) {
    return Arrays.stream(header.replaceAll("[\\[\\]\\s]", "").split(","))
        .filter(value -> !value.isEmpty());
  }

  private static Optional<byte[]> decoded(String signature) {
    try {
      return Optional.of(Base64.getDecoder().decode(signature));
    } catch (IllegalArgumentException notBase64) {
      return Optional.empty();
    }
  }

  private static boolean verifies(PublicKey key, byte[] signature, byte[] body) {
    try {
      Signature verifier = Signature.getInstance("SHA256withECDSA");
      verifier.initVerify(key);
      verifier.update(body);
      return verifier.verify(signature);
    } catch (SignatureException malformed) {
      // Bytes that are not even a signature. It is what the sender wrote, and not a failure here.
      return false;
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException("The signature cannot be checked", impossible);
    }
  }

  private boolean isDigested(List<String> headers, byte[] body) {
    return accountToken
        .map(token -> digest(token, body))
        .filter(expected ->
            headers.stream()
                .map(received -> received.getBytes(StandardCharsets.UTF_8))
                // In constant time: how long it takes must not say how much of it was right.
                .anyMatch(received -> MessageDigest.isEqual(expected, received)))
        .isPresent();
  }

  private static byte[] digest(String token, byte[] body) {
    try {
      MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
      sha256.update((token + "-").getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(sha256.digest(body)).getBytes(StandardCharsets.US_ASCII);
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException("Every Java platform has SHA-256", impossible);
    }
  }
}
