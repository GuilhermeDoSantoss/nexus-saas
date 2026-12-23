package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import java.time.Instant;

/**
 * One member in the administrative list: identifier, display name, role, status, when the
 * membership started and, if removed, when it ended. No issuer, subject or contact data.
 *
 * <p>{@code displayName} ({@code GOV-27}) is the name the identity provider gave at the person's
 * last sign-in, for display only; {@code null} when there is none, and for removed members, whose
 * name is no longer read.
 */
public record MemberResponse(
    String identityId,
    String displayName,
    String role,
    String status,
    Instant joinedAt,
    Instant revokedAt) {

  static MemberResponse of(MemberSummary member, String displayName) {
    return new MemberResponse(
        member.identityId().toString(),
        displayName,
        member.role().name(),
        member.status().name(),
        member.joinedAt(),
        member.revokedAt());
  }
}
