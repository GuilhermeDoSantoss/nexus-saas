package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.Objects;

/**
 * One member as the administrative view shows it ({@code ACC-02}, {@code GOV-25} A): who, with
 * which role and status, since when and, if removed, until when.
 *
 * <p>Nothing else about the person: not the issuer, not the subject at the identity provider, no
 * e-mail or name (none is stored, {@code IAM-04}). Only members whose role may list members with
 * role and status ever receive it.
 *
 * @param identityId the person's platform identifier
 * @param role the role in this organization
 * @param status active or revoked
 * @param joinedAt when the membership was created, by the database's clock
 * @param revokedAt when it ended, or {@code null} while active
 */
public record MemberSummary(
    IdentityId identityId,
    MembershipRole role,
    MembershipStatus status,
    Instant joinedAt,
    Instant revokedAt) {

  /**
   * Rejects an incomplete row; {@code revokedAt} is null exactly while the membership is active.
   */
  public MemberSummary {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(joinedAt, "joinedAt");
    if ((status == MembershipStatus.REVOKED) != (revokedAt != null)) {
      throw new IllegalArgumentException("revokedAt must be present exactly when revoked");
    }
  }
}
