package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import java.time.Instant;

/**
 * One member in the administrative list: identifier, role, status, when the membership started and,
 * if removed, when it ended. No issuer, subject or contact data.
 */
public record MemberResponse(
    String identityId, String role, String status, Instant joinedAt, Instant revokedAt) {

  static MemberResponse of(MemberSummary member) {
    return new MemberResponse(
        member.identityId().toString(),
        member.role().name(),
        member.status().name(),
        member.joinedAt(),
        member.revokedAt());
  }
}
