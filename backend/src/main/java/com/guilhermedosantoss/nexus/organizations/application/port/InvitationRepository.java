package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Storage of an organization's invitations ({@code ACC-03}).
 *
 * <p>Every method runs inside the tenant transaction of {@code tenantId} and is bound by the {@code
 * invitations} row-level security policy: an invitation of another organization is never seen,
 * locked or changed. The token hash is written once and never read back by this port; only the
 * acceptance lookup ({@code ACC-04}, {@link InvitationTokenLookup}) reaches it.
 */
public interface InvitationRepository {

  /**
   * Marks EXPIRED the pending invitation to {@code email} whose validity ended at or before {@code
   * now}, so a new invitation to the same address can be stored in the same transaction. Must run
   * before {@link #add}.
   *
   * @return how many invitations were marked (0 or 1)
   */
  int expirePending(TenantId tenantId, InvitationEmail email, Instant now);

  /**
   * Stores a new pending invitation with the SHA-256 of its token.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyPendingException
   *     if the organization already has a pending invitation to the same address; decided by the
   *     unique index, so two concurrent invitations end in exactly one
   */
  void add(Invitation invitation, byte[] tokenHash);

  /**
   * Reads and locks ({@code FOR UPDATE}) one invitation of the organization, so a concurrent
   * revocation or acceptance ({@code ACC-04}) waits and then sees the outcome.
   */
  Optional<Invitation> lock(TenantId tenantId, UUID invitationId);

  /**
   * Reads one invitation of the organization without locking it, to learn who sent it before the
   * locks are taken in the approved order ({@code ACC-04}). Everything decided afterwards is
   * decided on the row read again by {@link #lock}.
   */
  Optional<Invitation> find(TenantId tenantId, UUID invitationId);

  /**
   * Records that a locked pending invitation was accepted by {@code acceptor} ({@code ACC-04}). The
   * database allows it only as the PENDING to ACCEPTED transition, with the acceptor set.
   */
  void markAccepted(TenantId tenantId, UUID invitationId, IdentityId acceptor);

  /** Records the new status of a locked pending invitation. */
  void changeStatus(TenantId tenantId, UUID invitationId, InvitationStatus status);

  /**
   * One page of the organization's invitations, newest first, after {@code after}.
   *
   * @param limit how many to read; the caller asks for one more than it shows
   */
  List<Invitation> page(TenantId tenantId, Optional<InvitationCursor> after, int limit);

  /**
   * Revokes, in one statement, the pending invitations issued by {@code issuer} whose role is not
   * in {@code stillGrantable} ({@code GOV-33}). Only invitations still valid at {@code now} are
   * touched: an invitation whose validity has ended keeps its derived EXPIRED meaning and is never
   * turned into an administrative revocation; accepted, revoked and expired rows are never touched.
   *
   * <p>Must run in the transaction that removed the authority, after the issuer's membership row is
   * locked, so no acceptance, revocation or creation of this organization interleaves.
   *
   * @param stillGrantable the roles the issuer may still grant; empty revokes every pending one
   * @return the identifiers actually revoked, in ascending order; empty when none was
   */
  List<UUID> revokePendingIssuedBy(
      TenantId tenantId, IdentityId issuer, Set<MembershipRole> stillGrantable, Instant now);
}
