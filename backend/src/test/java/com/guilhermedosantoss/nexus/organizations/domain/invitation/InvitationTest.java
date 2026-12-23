package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Validity and states of an invitation ({@code ACC-03}, {@code GOV-28}). */
class InvitationTest {

  private static final Instant NOW = Instant.parse("2026-12-23T10:15:30.123456789Z");

  @Test
  void isValidForSevenDaysFromCreationTruncatedToMicroseconds() {
    Invitation invitation = issue();

    assertThat(invitation.createdAt()).isEqualTo(Instant.parse("2026-12-23T10:15:30.123456Z"));
    assertThat(invitation.expiresAt()).isEqualTo(Instant.parse("2026-12-30T10:15:30.123456Z"));
    assertThat(invitation.status()).isEqualTo(InvitationStatus.PENDING);
    assertThat(Invitation.VALIDITY).isEqualTo(Duration.ofHours(168));
  }

  /** The exact boundary: valid one microsecond before {@code expiresAt}, expired at it. */
  @Test
  void expiresAtTheExactInstantOfItsExpiry() {
    Invitation invitation = issue();
    Instant expiry = invitation.expiresAt();

    assertThat(invitation.isExpiredAt(expiry.minusNanos(1_000))).isFalse();
    assertThat(invitation.effectiveStatus(expiry.minusNanos(1_000)))
        .isEqualTo(InvitationStatus.PENDING);
    assertThat(invitation.isExpiredAt(expiry)).isTrue();
    assertThat(invitation.effectiveStatus(expiry)).isEqualTo(InvitationStatus.EXPIRED);
  }

  @Test
  void canBeRevokedOnlyWhilePendingAndUnexpired() {
    Invitation invitation = issue();

    invitation.requireRevocableAt(invitation.expiresAt().minusNanos(1_000));
    assertThatThrownBy(() -> invitation.requireRevocableAt(invitation.expiresAt()))
        .isInstanceOf(InvitationNotPendingException.class);
  }

  @ParameterizedTest
  @EnumSource(
      value = InvitationStatus.class,
      names = {"ACCEPTED", "REVOKED", "EXPIRED"})
  void aTerminalInvitationKeepsItsStatusAndCannotBeRevoked(InvitationStatus terminal) {
    Invitation invitation =
        Invitation.restore(
            TenantId.parse("7a1f6d2e-4b3c-4d5e-8f60-718293a4b5c6"),
            UUID.randomUUID(),
            InvitationEmail.of("pessoa@example.com"),
            MembershipRole.MEMBER,
            IdentityId.parse("1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b"),
            NOW,
            NOW.plus(Invitation.VALIDITY),
            terminal);

    assertThat(invitation.effectiveStatus(NOW)).isEqualTo(terminal);
    assertThat(invitation.effectiveStatus(NOW.plus(Duration.ofDays(30)))).isEqualTo(terminal);
    assertThatThrownBy(() -> invitation.requireRevocableAt(NOW))
        .isInstanceOf(InvitationNotPendingException.class);
  }

  private static Invitation issue() {
    return Invitation.issue(
        TenantId.parse("7a1f6d2e-4b3c-4d5e-8f60-718293a4b5c6"),
        InvitationEmail.of("pessoa@example.com"),
        MembershipRole.ADMIN,
        IdentityId.parse("1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b"),
        NOW);
  }
}
