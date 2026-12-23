package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * An invitation to join an organization with a role ({@code ACC-03}).
 *
 * <p>Invariants: it belongs to one organization and one intended recipient; its validity is {@link
 * #VALIDITY} from creation (GOV-28); it is expired from the exact instant {@code expiresAt} on,
 * whatever its stored status says ({@link #effectiveStatus(Instant)}); only a pending, unexpired
 * invitation can be revoked (and later accepted). An invitation grants nothing: acceptance ({@code
 * ACC-04}) is what creates a membership.
 *
 * <p>Time comes from the caller's clock, never from the machine's: the same rule is evaluated the
 * same way in production and in tests, and in no time zone.
 */
public final class Invitation {

  /** How long an invitation stays valid (GOV-28, decided on 2026-12-23). */
  public static final Duration VALIDITY = Duration.ofDays(7);

  private final TenantId tenantId;
  private final UUID id;
  private final InvitationEmail email;
  private final MembershipRole role;
  private final IdentityId invitedBy;
  private final Instant createdAt;
  private final Instant expiresAt;
  private final InvitationStatus status;

  private Invitation(
      TenantId tenantId,
      UUID id,
      InvitationEmail email,
      MembershipRole role,
      IdentityId invitedBy,
      Instant createdAt,
      Instant expiresAt,
      InvitationStatus status) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.id = Objects.requireNonNull(id, "id");
    this.email = Objects.requireNonNull(email, "email");
    this.role = Objects.requireNonNull(role, "role");
    this.invitedBy = Objects.requireNonNull(invitedBy, "invitedBy");
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    this.status = Objects.requireNonNull(status, "status");
  }

  /**
   * A new pending invitation created at {@code now}, valid for {@link #VALIDITY}. The instant is
   * truncated to microseconds, the precision the database stores, so the invitation returned equals
   * the one read back.
   */
  public static Invitation issue(
      TenantId tenantId,
      InvitationEmail email,
      MembershipRole role,
      IdentityId invitedBy,
      Instant now) {
    Instant createdAt = now.truncatedTo(ChronoUnit.MICROS);
    return new Invitation(
        tenantId,
        UUID.randomUUID(),
        email,
        role,
        invitedBy,
        createdAt,
        createdAt.plus(VALIDITY),
        InvitationStatus.PENDING);
  }

  /** An invitation as stored. */
  public static Invitation restore(
      TenantId tenantId,
      UUID id,
      InvitationEmail email,
      MembershipRole role,
      IdentityId invitedBy,
      Instant createdAt,
      Instant expiresAt,
      InvitationStatus status) {
    return new Invitation(tenantId, id, email, role, invitedBy, createdAt, expiresAt, status);
  }

  /** Whether it is past its expiry at {@code now}: from the exact instant {@code expiresAt} on. */
  public boolean isExpiredAt(Instant now) {
    return !now.isBefore(expiresAt);
  }

  /** The state a reader should see at {@code now}: a pending invitation past expiry is expired. */
  public InvitationStatus effectiveStatus(Instant now) {
    return status == InvitationStatus.PENDING && isExpiredAt(now)
        ? InvitationStatus.EXPIRED
        : status;
  }

  /**
   * Checks that it can be revoked at {@code now}: pending and not expired.
   *
   * @throws InvitationNotPendingException otherwise
   */
  public void requireRevocableAt(Instant now) {
    if (effectiveStatus(now) != InvitationStatus.PENDING) {
      throw new InvitationNotPendingException();
    }
  }

  /**
   * Checks that it can be accepted at {@code now}: pending and not expired ({@code ACC-04}); the
   * same condition as revocation, from the exact instant of expiry on.
   *
   * @throws InvitationNotPendingException otherwise
   */
  public void requireAcceptableAt(Instant now) {
    requireRevocableAt(now);
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public UUID id() {
    return id;
  }

  public InvitationEmail email() {
    return email;
  }

  public MembershipRole role() {
    return role;
  }

  public IdentityId invitedBy() {
    return invitedBy;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public Instant expiresAt() {
    return expiresAt;
  }

  public InvitationStatus status() {
    return status;
  }
}
