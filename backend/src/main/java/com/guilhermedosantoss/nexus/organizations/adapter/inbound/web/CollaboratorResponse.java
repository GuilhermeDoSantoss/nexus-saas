package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

/**
 * One person of the collaboration view: the public identifier, and nothing else. Deliberately not
 * {@link MemberResponse}: a MEMBER reads this view, and it must never receive role, status or
 * dates.
 */
public record CollaboratorResponse(String identityId) {}
