package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListInvitationsQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Lists the invitations of an organization, newest first ({@code ACC-03}, {@code GOV-29}).
 *
 * <p>OWNER and ADMIN only, and both see every invitation, OWNER ones included. Read-only: the
 * status shown is the effective one at the instant of the read, computed from the application
 * clock, and nothing is written (an expired invitation is recorded as such only by an operation on
 * it). The token hash is never selected.
 */
public final class DefaultListInvitationsUseCase implements ListInvitationsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final InvitationRepository invitations;
  private final Clock clock;

  public DefaultListInvitationsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      InvitationRepository invitations,
      Clock clock) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.invitations = Objects.requireNonNull(invitations, "invitations");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public InvitationPage execute(ListInvitationsQuery query) {
    Objects.requireNonNull(query, "query");
    TenantAccess access = query.access();
    guard.require(access, Permission.INVITATION_LIST, ResourceFacts.none());
    int size = query.page().size();
    return transactions.read(
        access.context(),
        () -> {
          List<Invitation> rows =
              invitations.page(access.context().tenantId(), query.page().after(), size + 1);
          List<Invitation> page = rows.size() <= size ? rows : rows.subList(0, size);
          Optional<InvitationCursor> next =
              rows.size() <= size
                  ? Optional.empty()
                  : Optional.of(
                      new InvitationCursor(
                          page.get(size - 1).createdAt(), page.get(size - 1).id()));
          return new InvitationPage(page, clock.instant(), next);
        });
  }
}
