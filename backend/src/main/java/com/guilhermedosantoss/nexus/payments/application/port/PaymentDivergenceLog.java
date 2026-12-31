package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Registro do dinheiro que o provedor recebeu e que não serve ao pagamento dele ({@code
 * payment_divergences}, {@code GOV-39}). Só de acréscimo: uma divergência nunca é alterada nem
 * removida.
 *
 * <p>Roda dentro de uma transação da organização do pagamento, a mesma que olhou para ele, e falha
 * fora de uma.
 */
public interface PaymentDivergenceLog {

  /**
   * Registra a divergência, a não ser que este dinheiro já esteja registrado para este pagamento. O
   * provedor mostra o mesmo dinheiro toda vez que é perguntado; o primeiro registro e o motivo dele
   * ficam.
   *
   * @return se ela é nova. Só uma nova é auditada e gera alerta
   */
  boolean register(TenantId tenantId, Settlement.Divergent divergence);
}
