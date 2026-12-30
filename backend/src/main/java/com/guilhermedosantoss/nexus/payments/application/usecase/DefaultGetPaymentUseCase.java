package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link GetPaymentUseCase} padrão: a permissão primeiro, antes de tomar qualquer conexão, e depois
 * um único comando em uma transação de leitura da organização.
 *
 * <p><b>Ler um pagamento sem desfecho também diz que alguém está esperando por ele</b> ({@code
 * PAY-06}). Quem lê nunca espera pelo provedor nem decide de quanto em quanto tempo ele é
 * consultado: a próxima consulta da reconciliação vem mais cedo, e uma página que pergunta a cada
 * segundo não muda nada além do que muda uma que pergunta a cada {@link #PAUSE}. Avisar é uma
 * cortesia: quando falha, quem lê recebe do mesmo jeito o pagamento lido.
 */
public final class DefaultGetPaymentUseCase implements GetPaymentUseCase {

  /**
   * O menor intervalo entre duas perguntas da reconciliação sobre o mesmo pagamento, por mais
   * pessoas e páginas que esperem por ele. Quem acabou de pagar espera mais ou menos isso.
   */
  static final Duration PAUSE = Duration.ofSeconds(15);

  private static final Logger LOG = LoggerFactory.getLogger(DefaultGetPaymentUseCase.class);

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final PaymentStore store;
  private final PaymentCheckQueue checks;

  public DefaultGetPaymentUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      PaymentStore store,
      PaymentCheckQueue checks) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.store = Objects.requireNonNull(store, "store");
    this.checks = Objects.requireNonNull(checks, "checks");
  }

  @Override
  public PaymentDetails execute(GetPaymentQuery query) {
    Objects.requireNonNull(query, "query");
    guard.require(query.access(), Permission.PAYMENT_READ, ResourceFacts.none());
    TenantContext context = query.access().context();
    StoredPayment found =
        transactions
            .read(context, () -> store.find(context.tenantId(), query.paymentId()))
            .orElseThrow(PaymentNotFoundException::new);
    if (!found.payment().status().isTerminal()) {
      askSooner(context, query.paymentId());
    }
    return StoredPaymentDetails.of(found);
  }

  /**
   * Nada se perde quando isto falha, então a falha é relatada e para aqui: o pagamento mantém a
   * consulta que já tinha marcada.
   */
  private void askSooner(TenantContext context, PaymentId payment) {
    try {
      transactions.run(context, () -> checks.bringForward(context.tenantId(), payment, PAUSE));
    } catch (RuntimeException failure) {
      LOG.warn("The next check of payment {} could not be brought forward", payment, failure);
    }
  }
}
