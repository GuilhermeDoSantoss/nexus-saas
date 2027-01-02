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
 * O {@link TenantJoining} padrão ({@code ACC-04}): a organização vem do convite que tem o hash do
 * token, pela consulta que {@code organizations} publica, e de mais nada.
 *
 * <p>O contexto tem a identidade de quem aceita e a organização do convite, para exatamente uma
 * transação. Sozinho, não concede nada: o Row-Level Security confina o trabalho àquela organização,
 * e é o trabalho que decide, sob locks, se a pessoa pode entrar. O uso aninhado é recusado por quem
 * roda a transação.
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
