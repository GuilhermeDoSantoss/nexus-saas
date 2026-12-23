package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindInvitationByTokenHashUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantJoining;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Default {@link TenantJoining} ({@code ACC-04}): the organization comes from the invitation that
 * carries the token hash, through the lookup published by {@code organizations}, and from nothing
 * else.
 *
 * <p>The context holds the acceptor's identity and the invitation's organization, for exactly one
 * transaction. It grants nothing by itself: Row-Level Security confines the work to that
 * organization, and the work decides, under locks, whether the person may join. Nested use is
 * refused by the transaction runner.
 */
public final class DefaultTenantJoining implements TenantJoining {

  private final FindInvitationByTokenHashUseCase findInvitation;
  private final TenantTransactionRunner transactions;

  public DefaultTenantJoining(
      FindInvitationByTokenHashUseCase findInvitation, TenantTransactionRunner transactions) {
    this.findInvitation = Objects.requireNonNull(findInvitation, "findInvitation");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
  }

  @Override
  public <T> Optional<T> inInvitedTenant(
      AuthenticatedIdentity acceptor, byte[] tokenHash, BiFunction<TenantContext, UUID, T> work) {
    Objects.requireNonNull(acceptor, "acceptor");
    Objects.requireNonNull(tokenHash, "tokenHash");
    Objects.requireNonNull(work, "work");
    Optional<InvitationLocator> invitation = findInvitation.find(tokenHash);
    if (invitation.isEmpty()) {
      return Optional.empty();
    }
    InvitationLocator found = invitation.get();
    TenantContext context = new TenantContext(found.tenantId(), acceptor.identityId());
    return Optional.of(
        transactions.execute(context, () -> work.apply(context, found.invitationId())));
  }
}
