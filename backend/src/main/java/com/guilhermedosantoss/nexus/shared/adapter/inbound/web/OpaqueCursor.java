package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The transport form of a pagination cursor ({@code API-02}): a list kind and its position fields,
 * encoded as unpadded URL-safe Base64 of {@code kind:field:field}.
 *
 * <p><b>What it is and is not.</b> Opaque means the client must not build or edit it, not that it
 * is secret or signed: Base64 is an encoding, and anyone can read a cursor. That is acceptable
 * because a cursor only says where a list continues. Every page is a new request that passes the
 * tenant resolver, the permission matrix and Row-Level Security again; the tenant comes from the
 * route, never from the cursor. An edited cursor can at most start the caller's own list at another
 * position, inside data the caller may already read. Signing it would protect nothing more and
 * would bring a key to manage.
 *
 * <p><b>Binding.</b> The kind names the list and, where a list has a filter, the filter value (for
 * example {@code member-active}). A cursor of one list, or of the same list under another filter,
 * fails to decode, so a client never mixes positions of two different orders.
 *
 * <p><b>Validation.</b> The cursor is untrusted input: bounded length, strict Base64, printable
 * ASCII, the expected kind and exactly the expected number of non-empty fields. Interpreting each
 * field (an identifier, an instant) stays with the list's own codec, which knows its types.
 */
public final class OpaqueCursor {

  /**
   * The longest cursor accepted. The longest one encoded today is the project list's (kind, time,
   * identifier and organization fingerprint): 104 characters.
   */
  public static final int MAX_LENGTH = 128;

  private static final Pattern KIND = Pattern.compile("[a-z][a-z-]{0,31}");
  private static final Pattern FIELD = Pattern.compile("[A-Za-z0-9._-]{1,64}");

  private OpaqueCursor() {}

  /**
   * Encodes a position of the list {@code kind}.
   *
   * @throws IllegalArgumentException if the kind or a field has a character the format reserves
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
   * The fields of a cursor of the list {@code kind}, or empty when the value is not such a cursor:
   * too long, not Base64, another list or filter, or not exactly {@code fieldCount} fields.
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
