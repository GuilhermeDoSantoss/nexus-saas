package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

/**
 * One person of the collaboration view: the public identifier and the display name, and nothing
 * else. Deliberately not {@link MemberResponse}: a MEMBER reads this view, and it must never
 * receive role, status or dates.
 *
 * @param identityId the person's platform identifier; the only reference to act on
 * @param displayName the name the identity provider gave at the person's last sign-in, or {@code
 *     null} when there is none; for display only, to be escaped as text by the client, which shows
 *     a neutral label with a short suffix of the identifier when it is absent ({@code GOV-27})
 */
public record CollaboratorResponse(String identityId, String displayName) {}
