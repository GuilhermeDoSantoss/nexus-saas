package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import java.util.UUID;

/**
 * Body of {@code GET /app/api/v1/session}: who is signed in, as the browser needs to know it.
 *
 * <p>A transport type of its own, never a framework object: the principal of the session holds the
 * ID token and its claims, and no raw claim is part of this contract. The one value that originates
 * in a claim is the display name, and it is published as the platform recorded it at this sign-in
 * ({@code GOV-27}): cleaned, for display only, the same text colleagues already see in the member
 * lists. No e-mail, no subject and no issuer. The organizations of the identity are deliberately
 * not listed here: the browser reads them from {@code GET /app/api/v1/organizations} ({@code
 * OrganizationAPI}, {@code ORG-03}).
 *
 * @param identityId the platform identity of the signed-in person
 * @param displayName the person's name as recorded at this sign-in; {@code null} when the identity
 *     provider sent none, in which case the interface shows a neutral label
 * @param firstAccess true when the login of this session registered the identity
 * @param identityProviderLogoutUrl where the browser goes to also end the provider's session, after
 *     {@code POST /app/logout} ended the local one
 */
public record SessionResponse(
    UUID identityId, String displayName, boolean firstAccess, String identityProviderLogoutUrl) {}
