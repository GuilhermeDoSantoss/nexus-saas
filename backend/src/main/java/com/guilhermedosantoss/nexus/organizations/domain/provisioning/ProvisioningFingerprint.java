package com.guilhermedosantoss.nexus.organizations.domain.provisioning;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What a provisioning request asked for, as a SHA-256 of its canonical form.
 *
 * <p>Canonical form: a version tag, then the normalized slug and the normalized name, one per line.
 * Normalization happens in {@link OrganizationName} and {@link OrganizationSlug} first, so two
 * requests that create the same organization (extra spaces, upper-case slug) have the same
 * fingerprint, and two that would create different ones never do. Only the hash is stored: the
 * idempotency table holds no name. The version tag lets the canonical form evolve without a new
 * form ever matching an old hash.
 */
public record ProvisioningFingerprint(String value) {

  private static final String CANONICAL_VERSION = "organization.create:v1";
  private static final Pattern HEX_SHA_256 = Pattern.compile("[0-9a-f]{64}");

  public ProvisioningFingerprint {
    Objects.requireNonNull(value, "value");
    if (!HEX_SHA_256.matcher(value).matches()) {
      throw new IllegalArgumentException("A fingerprint is a lower-case hex SHA-256");
    }
  }

  /** The fingerprint of creating an organization with this name and slug. */
  public static ProvisioningFingerprint of(OrganizationName name, OrganizationSlug slug) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
    String canonical = CANONICAL_VERSION + "\n" + slug.value() + "\n" + name.value();
    return new ProvisioningFingerprint(
        HexFormat.of().formatHex(sha256(canonical.getBytes(StandardCharsets.UTF_8))));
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
