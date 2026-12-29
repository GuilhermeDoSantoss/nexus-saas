package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Rate limits of the HTTP surfaces (SEC-02, ADR-019). Values and their justification live in {@code
 * application.yaml}; every limit is mandatory, so a deployment that forgets one fails at startup
 * instead of running unprotected.
 *
 * <p>Two stages, because they protect different things:
 *
 * <ul>
 *   <li>{@code clientAddress}, before authentication: bounds what one network address can make the
 *       application spend on authentication itself (token signature checks, session lookups) and is
 *       deliberately generous, since many people may share one address behind a NAT;
 *   <li>after authentication, one limit per kind of caller: {@code anonymous} (by address), {@code
 *       person} (browser session, by issuer and subject) and {@code servicePrincipal} (integration
 *       token, by issuer and subject), plus stricter limits on the sensitive flows: starting a
 *       sign-in (by address, each start creates a server session), creating an organization,
 *       creating an invitation, accepting one and buying a plan (by person).
 * </ul>
 *
 * <p>Keys are never the organization: a limit per organization taken from the path would let an
 * outsider spend another organization's budget with requests that are refused anyway. A person or a
 * service principal of organization A therefore cannot slow down organization B.
 *
 * @param enabled whether any limit applies; {@code false} only for experiments, never in a
 *     deployment
 * @param maxTrackedKeys most callers held in memory per limit (see {@link RateLimiter})
 * @param clientAddress every request, per client address, before authentication
 * @param anonymous requests without an authenticated caller, per client address
 * @param signIn starts of a browser sign-in, per client address
 * @param person requests of a signed-in person, per person
 * @param servicePrincipal requests of an integration client, per service principal
 * @param organizationCreation organizations created, per person
 * @param invitationCreation invitations created, per person
 * @param invitationAcceptance invitation acceptances attempted, per person
 * @param paymentCreation purchases started, per person
 */
@ConfigurationProperties("nexus.rate-limit")
record RateLimitSettings(
    boolean enabled,
    int maxTrackedKeys,
    RateLimit clientAddress,
    RateLimit anonymous,
    RateLimit signIn,
    RateLimit person,
    RateLimit servicePrincipal,
    RateLimit organizationCreation,
    RateLimit invitationCreation,
    RateLimit invitationAcceptance,
    RateLimit paymentCreation) {

  RateLimitSettings {
    if (maxTrackedKeys < 1) {
      throw new IllegalArgumentException("max-tracked-keys must be at least 1");
    }
    Objects.requireNonNull(clientAddress, "client-address");
    Objects.requireNonNull(anonymous, "anonymous");
    Objects.requireNonNull(signIn, "sign-in");
    Objects.requireNonNull(person, "person");
    Objects.requireNonNull(servicePrincipal, "service-principal");
    Objects.requireNonNull(organizationCreation, "organization-creation");
    Objects.requireNonNull(invitationCreation, "invitation-creation");
    Objects.requireNonNull(invitationAcceptance, "invitation-acceptance");
    Objects.requireNonNull(paymentCreation, "payment-creation");
  }
}
