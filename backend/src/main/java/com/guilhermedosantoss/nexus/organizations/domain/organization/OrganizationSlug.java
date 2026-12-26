package com.guilhermedosantoss.nexus.organizations.domain.organization;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The short, globally unique, human-readable handle of an organization, such as {@code
 * agencia-lume}.
 *
 * <p>Contract: lowercase ASCII letters and digits in groups separated by single hyphens, 3 to 63
 * characters, no leading or trailing hyphen. The Blueprint requires a unique slug and no format;
 * this one is chosen because it is safe in a URL path, a file name and a DNS label without escaping
 * (63 is the DNS label limit), and it has exactly one spelling for each value.
 *
 * <p>Input is normalized before validation in exactly two ways: surrounding whitespace is removed
 * and letters are lowercased with {@link Locale#ROOT}, so the result does not depend on the
 * server's locale. Nothing is transliterated: "agência" is rejected, not silently turned into
 * "agencia", because a guessed spelling could collide with another organization's slug.
 *
 * <p><b>A slug never authorizes anything.</b> Tenants are resolved from the identifier in the route
 * and the caller's membership; the slug is only a label (Blueprint: never trust a slug alone).
 *
 * <p>Uniqueness is enforced by the database ({@code tenants_slug_key}); validity is enforced twice,
 * here and by the {@code tenants_slug_valid} constraint, which must stay identical.
 *
 * @param value the canonical slug
 */
public record OrganizationSlug(String value) {

  public static final int MINIMUM_LENGTH = 3;
  public static final int MAXIMUM_LENGTH = 63;

  /** Lower-case letters and digits in groups joined by single hyphens; published by the API. */
  public static final String FORMAT_PATTERN = "^[a-z0-9]+(-[a-z0-9]+)*$";

  private static final Pattern FORMAT = Pattern.compile(FORMAT_PATTERN);

  /**
   * Accepts only the canonical form; use {@link #of(String)} for input.
   *
   * @throws InvalidOrganizationSlugException if the value is not a canonical slug
   */
  public OrganizationSlug {
    if (value == null
        || value.length() < MINIMUM_LENGTH
        || value.length() > MAXIMUM_LENGTH
        || !FORMAT.matcher(value).matches()) {
      throw new InvalidOrganizationSlugException();
    }
  }

  /**
   * Normalizes (trim, lowercase) and validates a slug supplied from outside.
   *
   * @throws InvalidOrganizationSlugException if the normalized text is not a valid slug
   */
  public static OrganizationSlug of(String text) {
    if (text == null) {
      throw new InvalidOrganizationSlugException();
    }
    return new OrganizationSlug(text.strip().toLowerCase(Locale.ROOT));
  }

  @Override
  public String toString() {
    return value;
  }
}
