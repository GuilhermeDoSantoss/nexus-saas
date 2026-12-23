package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of an organization's invitations ({@code ACC-03}).
 *
 * <p>Every method runs inside the tenant transaction of {@code tenantId} and is bound by the {@code
 * invitations} row-level security policy: an invitation of another organization is never seen,
 * locked or changed. The token hash is written once and never read back by this port; only the
 * acceptance lookup ({@code ACC-04}) will reach it.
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
   * revocation (or a future acceptance) waits and then sees the outcome.
   */
  Optional<Invitation> lock(TenantId tenantId, UUID invitationId);

  /** Records the new status of a locked pending invitation. */
  void changeStatus(TenantId tenantId, UUID invitationId, InvitationStatus status);

  /**
   * One page of the organization's invitations, newest first, after {@code after}.
   *
   * @param limit how many to read; the caller asks for one more than it shows
   */
  List<Invitation> page(TenantId tenantId, Optional<InvitationCursor> after, int limit);
}
