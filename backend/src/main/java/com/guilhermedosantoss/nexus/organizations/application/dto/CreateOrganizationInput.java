package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import java.util.Objects;

/**
 * Request to create an organization, as the HTTP edge received it.
 *
 * <p>The creator is the identity of the session, resolved by {@code access}; the key, name and slug
 * are raw text, validated and normalized by the use case through the domain value objects.
 */
public record CreateOrganizationInput(
    AuthenticatedIdentity creator, String idempotencyKey, String name, String slug) {

  public CreateOrganizationInput {
    Objects.requireNonNull(creator, "creator");
  }

  // Creator only: the name and the slug are customer data and stay out of logs, the same rule as
  // Organization#toString; the raw idempotency key is not printed either.
  @Override
  public String toString() {
    return "CreateOrganizationInput[creator=" + creator + "]";
  }
}
