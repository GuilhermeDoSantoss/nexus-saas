package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The HTTP form of a resource version for optimistic concurrency ({@code API-04}, ADR-006): the
 * strong {@code ETag} of a read, and the {@link VersionCondition} an {@code If-Match} value means.
 *
 * <p><b>What it decides, and what it does not.</b> This class only translates headers, and never
 * refuses a request itself: a missing, wildcard or invalid header becomes a condition that the use
 * case evaluates after its normal checks (RFC 9110 section 13.2.1), so a refused permission or a
 * revoked membership wins over any precondition. The tag is not a secret and grants nothing.
 *
 * <p><b>The tag.</b> A strong entity tag built from the version and, when the representation of a
 * resource differs by caller, a variant naming that difference: {@code "7"} for a project, {@code
 * "7.owner"} for an organization, whose body shows the caller's role. RFC 9110 section 8.8.1
 * requires a strong validator to change whenever anything observable in the body of a {@code 200}
 * to {@code GET} changes; a body that shows the caller's role must therefore carry the role in its
 * tag, or a change of role would leave the tag unchanged.
 *
 * <p><b>Forms of {@code If-Match}</b> (RFC 9110 sections 13.1.1, 5.3, 5.6.1.2, 8.8.3; RFC 6585
 * section 3), and the answer once evaluated:
 *
 * <ul>
 *   <li>Absent: {@code 428 request.precondition_required}. A change without a precondition is
 *       exactly the lost update this contract prevents.
 *   <li>{@code *}: also {@code 428}. It is valid HTTP and true for any existing resource, so it
 *       cannot show that the client worked on the current copy, the purpose RFC 6585 gives to
 *       requiring conditional requests. Refusing it is a Nexus rule, not a syntax error.
 *   <li>A list of entity tags, which is also what repeated {@code If-Match} lines are (section
 *       5.3): true when any listed tag matches the current one under strong comparison. Weak tags
 *       never match, nor do strong tags this API did not issue, nor tags of another variant. Empty
 *       elements are ignored (section 5.6.1.2). No tag that can match: the resource's {@code 412}.
 *   <li>Anything that is not {@code *} or such a list, {@code *} inside a list (section 13.1.1
 *       calls it invalid), or more than {@link #MAX_LIST_ELEMENTS} elements: {@code 400
 *       request.invalid_precondition}.
 * </ul>
 *
 * <p>A change already applied is still answered {@code 412} when the precondition fails: RFC 9110
 * allows a {@code 2xx} there, and recommends being stringent for resources several people edit.
 */
public final class VersionPrecondition {

  /**
   * Most elements, empty ones included, a list may hold. RFC 9110 section 5.6.1.2 asks recipients
   * to accept "a reasonable number"; a client that read a resource needs one tag, and a few more
   * cover retries, so this bounds the work a request can cause without limiting real use.
   */
  public static final int MAX_LIST_ELEMENTS = 16;

  private static final String VARIANT_SEPARATOR = ".";
  private static final Pattern VARIANT = Pattern.compile("[a-z0-9_]{1,32}");
  private static final Pattern VERSION = Pattern.compile("\\d{1,18}");

  private VersionPrecondition() {}

  /**
   * The strong {@code ETag} of {@code version}, for a representation that is the same for every
   * caller who may read it (a project, PRJ-01).
   */
  public static String entityTag(long version) {
    return "\"" + opaque(version, null) + "\"";
  }

  /**
   * The strong {@code ETag} of {@code version} in the representation named by {@code variant}.
   *
   * @param variant what makes this caller's representation differ, in {@code [a-z0-9_]{1,32}}
   */
  public static String entityTag(long version, String variant) {
    return "\"" + opaque(version, checkedVariant(variant)) + "\"";
  }

  /**
   * What an {@code If-Match} value means for a representation that is the same for every caller (a
   * project, PRJ-03): the versions of the listed strong tags {@link #entityTag(long)} could have
   * issued. A tag issued with a variant never matches here.
   *
   * @param ifMatch the header value, repeated lines joined by commas, or {@code null} when absent
   */
  public static VersionCondition condition(String ifMatch) {
    return parse(ifMatch, null);
  }

  /**
   * What an {@code If-Match} value means in the representation named by {@code variant}: the
   * versions of the listed strong tags this API could have issued for that variant.
   *
   * @param ifMatch the header value, repeated lines joined by commas, or {@code null} when absent
   * @param variant the variant of the caller's current representation
   */
  public static VersionCondition condition(String ifMatch, String variant) {
    return parse(ifMatch, checkedVariant(variant));
  }

  private static VersionCondition parse(String ifMatch, String variant) {
    if (ifMatch == null) {
      return VersionCondition.absent();
    }
    String value = ifMatch.strip();
    if (value.equals("*")) {
      return VersionCondition.wildcard();
    }
    Set<Long> versions = new LinkedHashSet<>();
    // [ entity-tag ] *( OWS "," OWS [ entity-tag ] ), scanned by hand: a comma is a legal
    // character inside an opaque tag, so splitting on commas would cut valid tags.
    int position = 0;
    int elements = 0;
    while (true) {
      if (++elements > MAX_LIST_ELEMENTS) {
        return VersionCondition.invalid();
      }
      position = skipWhitespace(value, position);
      if (position < value.length() && value.charAt(position) != ',') {
        boolean weak = value.startsWith("W/", position);
        int open = weak ? position + 2 : position;
        if (open >= value.length() || value.charAt(open) != '"') {
          return VersionCondition.invalid();
        }
        int close = open + 1;
        while (close < value.length() && isTagCharacter(value.charAt(close))) {
          close++;
        }
        if (close >= value.length() || value.charAt(close) != '"') {
          return VersionCondition.invalid();
        }
        // Strong comparison: a weak tag never matches, so it contributes no version.
        Long version = weak ? null : versionOf(value.substring(open + 1, close), variant);
        if (version != null) {
          versions.add(version);
        }
        position = skipWhitespace(value, close + 1);
      }
      if (position >= value.length()) {
        return VersionCondition.anyOf(versions);
      }
      if (value.charAt(position) != ',') {
        return VersionCondition.invalid();
      }
      position++;
    }
  }

  // etagc = %x21 / %x23-7E / obs-text: any visible ASCII but the double quote, and the bytes
  // above 0x7F, which the container delivers as characters up to U+00FF.
  private static boolean isTagCharacter(char c) {
    return c == 0x21 || (c >= 0x23 && c <= 0x7E) || (c >= 0x80 && c <= 0xFF);
  }

  private static int skipWhitespace(String value, int position) {
    int next = position;
    while (next < value.length() && (value.charAt(next) == ' ' || value.charAt(next) == '\t')) {
      next++;
    }
    return next;
  }

  // The version an opaque value names in this variant (none: the bare version), or null when it is
  // not a tag this API could have issued for it: those tags never match under strong comparison.
  private static Long versionOf(String opaque, String variant) {
    if (variant == null) {
      return VERSION.matcher(opaque).matches() ? Long.valueOf(opaque) : null;
    }
    String suffix = VARIANT_SEPARATOR + variant;
    if (!opaque.endsWith(suffix)) {
      return null;
    }
    String number = opaque.substring(0, opaque.length() - suffix.length());
    return VERSION.matcher(number).matches() ? Long.valueOf(number) : null;
  }

  private static String opaque(long version, String variant) {
    if (version < 0) {
      throw new IllegalArgumentException("A version is never negative");
    }
    return variant == null ? Long.toString(version) : version + VARIANT_SEPARATOR + variant;
  }

  private static String checkedVariant(String variant) {
    Objects.requireNonNull(variant, "variant");
    if (!VARIANT.matcher(variant).matches()) {
      throw new IllegalArgumentException("A variant is [a-z0-9_]{1,32}");
    }
    return variant;
  }
}
