package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Lê o histórico de pagamentos ({@code PAY-10}), separado de {@link PaymentStore}: aquela porta
 * carrega um pagamento para decidir sobre ele, com a versão e o que identifica a cobrança, e nada
 * disso cabe numa lista. Roda dentro da transação da organização {@code tenantId}; o Row-Level
 * Security mantém fora de alcance todo pagamento, divergência e tratamento de outra.
 */
public interface PaymentHistoryQueries {

  /**
   * No máximo {@code page.rowsToRead()} pagamentos da organização, os mais novos primeiro, com
   * empate decidido pelo identificador em ordem decrescente, estritamente depois de {@code
   * page.after()} quando presente, cada um com as divergências e as devoluções dele. O número de
   * instruções não depende do tamanho da página.
   */
  List<PaymentHistoryEntry> page(TenantId tenantId, PageRequest<PaymentCursor> page);
}
