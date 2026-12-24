package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The HTTP form of a resource version for optimistic concurrency ({@code API-04}, ADR-006): a
 * strong {@code ETag} on reads, and the version a change names in {@code If-Match}.
 *
 * <p><b>What it decides, and what it does not.</b> This class only translates headers. Whether the
 * named version is still the current one is decided by the resource's own update statement, which
 * compares the version in its {@code WHERE} clause and writes in the same statement; a stale
 * version reaches the client as the resource's {@code 412} code. The tag is not a secret and grants
 * nothing: authorization happens before and independently.
 *
 * <p><b>Forms of {@code If-Match}, and why each answer</b> (RFC 9110 section 13.1.1, RFC 6585):
 *
 * <ul>
 *   <li>Absent: {@code 428 request.precondition_required}. A change without a precondition is
 *       exactly the lost update this contract prevents.
 *   <li>{@code *}: also {@code 428}. RFC 9110 makes it true for any existing representation, so it
 *       names no version and protects nothing; accepting it would allow silent overwrites.
 *   <li>Not entity-tag syntax (unquoted, unbalanced quotes, empty), or a list of tags (including
 *       repeated header lines, which arrive joined by commas): {@code 400
 *       request.invalid_precondition}. Each change names one version.
 *   <li>A weak tag ({@code W/"7"}): the resource's {@code 412}. {@code If-Match} uses strong
 *       comparison, under which a weak tag never matches.
 *   <li>A strong tag that is not a version this API issues (non-digits, a sign, more digits than a
 *       version can have): the resource's {@code 412}. It is valid syntax that cannot match.
 *   <li>A strong tag of a version: that version, to be compared by the update itself.
 * </ul>
 *
 * <p>The representation behind a tag is the same for every member who may read it, so one version
 * per resource is a correct validator; a resource whose representation varies by caller would need
 * another scheme.
 */
public final class VersionPrecondition {

  // RFC 9110: entity-tag = [ weak ] opaque-tag; opaque-tag = DQUOTE *etagc DQUOTE;
  // etagc = %x21 / %x23-7E / obs-text. Non-ASCII obs-text is outside what this API issues.
  private static final Pattern ENTITY_TAG = Pattern.compile("(W/)?\"([\\x21\\x23-\\x7E]*)\"");
  private static final Pattern VERSION = Pattern.compile("\\d{1,18}");

  private VersionPrecondition() {}

  /** The strong {@code ETag} that names {@code version}. */
  public static String entityTag(long version) {
    if (version < 0) {
      throw new IllegalArgumentException("A version is never negative");
    }
    return "\"" + version + "\"";
  }

  /**
   * The version an {@code If-Match} value names.
   *
   * @param ifMatch the header value, or {@code null} when absent
   * @param stale the resource's failed-precondition error, for valid tags that cannot match
   * @throws PreconditionRequiredException if the header is absent or {@code *}
   * @throws InvalidPreconditionException if the value is not exactly one entity tag
   */
  public static long expectedVersion(String ifMatch, Supplier<? extends NexusException> stale) {
    Objects.requireNonNull(stale, "stale");
    if (ifMatch == null || ifMatch.strip().equals("*")) {
      throw new PreconditionRequiredException();
    }
    Matcher tag = ENTITY_TAG.matcher(ifMatch.strip());
    if (!tag.matches()) {
      throw new InvalidPreconditionException();
    }
    if (tag.group(1) != null || !VERSION.matcher(tag.group(2)).matches()) {
      throw stale.get();
    }
    return Long.parseLong(tag.group(2));
  }
}
