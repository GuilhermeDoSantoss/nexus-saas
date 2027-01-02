package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListInvitationsQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Clock;
import java.util.Objects;

/**
 * Lista os convites de uma organização, do mais recente ao mais antigo ({@code ACC-03}, {@code
 * GOV-29}).
 *
 * <p>Só OWNER e ADMIN, e os dois veem todos os convites, inclusive os de OWNER. É só leitura: a
 * situação mostrada é a efetiva no instante da leitura, calculada com o relógio da aplicação, e
 * nada é gravado (um convite vencido só é registrado como tal por uma operação sobre ele). O hash
 * do token nunca é selecionado.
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
    return transactions.read(
        access.context(),
        () -> {
          KeysetSlice<Invitation> slice =
              KeysetSlice.of(
                  invitations.page(
                      access.context().tenantId(), query.page().after(), query.page().rowsToRead()),
                  query.page());
          return new InvitationPage(
              slice.items(),
              clock.instant(),
              slice.continueAfter(last -> new InvitationCursor(last.createdAt(), last.id())));
        });
  }
}
