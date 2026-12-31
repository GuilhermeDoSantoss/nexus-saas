package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentHistoryQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Implementação padrão de {@link ListPaymentsUseCase}: a permissão primeiro, antes de pegar
 * qualquer conexão, e depois a página, numa transação só de leitura da organização.
 *
 * <p><b>Listar não pergunta nada ao provedor.</b> Ler um pagamento em aberto adianta a próxima
 * consulta dele, porque alguém está esperando por aquele ({@link DefaultGetPaymentUseCase}). Abrir
 * o histórico não diz isso, e uma lista que adiantasse escreveria a cada página lida.
 */
public final class DefaultListPaymentsUseCase implements ListPaymentsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final PaymentHistoryQueries history;

  public DefaultListPaymentsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, PaymentHistoryQueries history) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.history = Objects.requireNonNull(history, "history");
  }

  @Override
  public KeysetSlice<PaymentHistoryEntry> execute(ListPaymentsQuery query) {
    Objects.requireNonNull(query, "query");
    guard.require(query.access(), Permission.PAYMENT_READ, ResourceFacts.none());
    TenantContext context = query.access().context();
    return KeysetSlice.of(
        transactions.read(context, () -> history.page(context.tenantId(), query.page())),
        query.page());
  }
}
