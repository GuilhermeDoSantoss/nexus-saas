package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.usecase.StaleOrganizationVersionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The organization's version as an HTTP entity tag ({@code ORG-03}, ADR-006).
 *
 * <p>Reads answer with a strong {@code ETag} that names the stored version; a change must send it
 * back in {@code If-Match}. Anything that is not exactly one strong tag of a version (a weak tag,
 * {@code *}, a list, a malformed value) cannot match the current version under the strong
 * comparison {@code If-Match} requires (RFC 9110), so it is answered like a stale version: {@code
 * 412}, nothing written. {@code *} is refused on purpose: it would turn the precondition into "any
 * version" and allow exactly the silent overwrite this contract exists to prevent.
 *
 * <p>The tag is a version number, not a secret and not an identifier: it says nothing a member
 * could not see by reading the organization.
 */
final class OrganizationVersionTag {

  private static final Pattern STRONG_VERSION_TAG = Pattern.compile("\"(\\d{1,18})\"");

  private OrganizationVersionTag() {}

  /** The {@code ETag} value for {@code version}, quoted as RFC 9110 requires. */
  static String of(long version) {
    return "\"" + version + "\"";
  }

  /**
   * The version named by an {@code If-Match} value.
   *
   * @throws StaleOrganizationVersionException if the value is not exactly one strong version tag
   */
  static long expectedVersion(String ifMatch) {
    Matcher matcher = STRONG_VERSION_TAG.matcher(ifMatch.strip());
    if (!matcher.matches()) {
      throw new StaleOrganizationVersionException();
    }
    return Long.parseLong(matcher.group(1));
  }
}
