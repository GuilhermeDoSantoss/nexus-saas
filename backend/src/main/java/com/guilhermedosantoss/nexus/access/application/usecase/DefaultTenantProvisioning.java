package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * O {@link TenantProvisioning} padrão: o único jeito de um contexto de tenant passar a existir para
 * uma organização que ainda não existe.
 *
 * <p>O identificador é um UUID v4 aleatório novo, de {@link UUID#randomUUID()}, gerado aqui e nunca
 * recebido. O uso aninhado é recusado por quem roda a transação: participar de uma transação ligada
 * a outra organização falha, e um identificador novo é sempre outra organização.
 */
public final class DefaultTenantProvisioning implements TenantProvisioning {

  private final TenantTransactionRunner transactions;

  public DefaultTenantProvisioning(TenantTransactionRunner transactions) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
  }

  @Override
  public <T> T inNewTenant(AuthenticatedIdentity creator, Function<TenantContext, T> work) {
    Objects.requireNonNull(creator, "creator");
    Objects.requireNonNull(work, "work");
    TenantContext context =
        new TenantContext(new TenantId(UUID.randomUUID()), creator.identityId());
    return transactions.execute(context, () -> work.apply(context));
  }
}
