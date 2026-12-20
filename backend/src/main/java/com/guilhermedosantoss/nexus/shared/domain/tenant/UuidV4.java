package com.guilhermedosantoss.nexus.shared.domain.tenant;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The single definition of "UUID version 4" used by the identifiers of this package.
 *
 * <p>The blueprint fixes tenant and identity identifiers as random (version 4) UUIDs. Keeping the
 * check in one place prevents {@link TenantId} and {@link IdentityId} from drifting apart.
 */
final class UuidV4 {

  /**
   * Canonical 8-4-4-4-12 text with the version nibble {@code 4} and the RFC 9562 variant.
   *
   * <p>The explicit pattern exists because {@link UUID#fromString(String)} is lenient: it accepts
   * shortened groups such as {@code 1-1-1-1-1}, so two different texts could name the same tenant.
   * The fixed length also bounds the input before any parsing happens.
   */
  private static final Pattern CANONICAL_TEXT =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}");

  private static final int VERSION_RANDOM = 4;
  private static final int VARIANT_RFC_9562 = 2;

  private UuidV4() {}

  static boolean isVersion4(UUID value) {
    return value.version() == VERSION_RANDOM && value.variant() == VARIANT_RFC_9562;
  }

  /** Returns the UUID written in {@code text}, or empty when it is not a canonical version 4. */
  static Optional<UUID> parse(String text) {
    if (text == null || !CANONICAL_TEXT.matcher(text).matches()) {
      return Optional.empty();
    }
    return Optional.of(UUID.fromString(text));
  }
}
