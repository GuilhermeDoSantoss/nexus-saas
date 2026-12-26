package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import java.util.UUID;

/**
 * Body of {@code GET /app/api/v1/session}: who is signed in, as the browser needs to know it.
 *
 * <p>A transport type of its own, never a framework object: the principal of the session holds the
 * ID token and its claims, and none of them is part of this contract. No e-mail and no name either,
 * because the platform does not store them (see the identity documentation). The organizations of
 * the identity are deliberately not listed here: the browser reads them from {@code GET
 * /app/api/v1/organizations} ({@code OrganizationAPI}, {@code ORG-03}).
 *
 * @param identityId the platform identity of the signed-in person
 * @param firstAccess true when the login of this session registered the identity
 * @param identityProviderLogoutUrl where the browser goes to also end the provider's session, after
 *     {@code POST /app/logout} ended the local one
 */
public record SessionResponse(
    UUID identityId, boolean firstAccess, String identityProviderLogoutUrl) {}
