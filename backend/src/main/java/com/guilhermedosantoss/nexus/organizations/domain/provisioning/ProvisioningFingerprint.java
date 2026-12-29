package com.guilhermedosantoss.nexus.organizations.domain.provisioning;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import java.util.Objects;

/**
 * The canonical form of a provisioning request: the normalized slug and the normalized name.
 *
 * <p>Normalization happens in {@link OrganizationName} and {@link OrganizationSlug} first, so two
 * requests that create the same organization (extra spaces, upper-case slug) have the same
 * fingerprint, and two that would create different ones never do. Changing the form, the order or
 * the version changes the hash of every request already stored: a client that repeats one of them
 * would be told that it reused its key.
 */
public final class ProvisioningFingerprint {

  private static final String FORM = "organization.create:v1";

  private ProvisioningFingerprint() {}

  /** The fingerprint of creating an organization with this name and slug. */
  public static RequestFingerprint of(OrganizationName name, OrganizationSlug slug) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
    return RequestFingerprint.of(FORM, slug.value(), name.value());
  }
}
