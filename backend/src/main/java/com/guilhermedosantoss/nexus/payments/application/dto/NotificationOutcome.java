package com.guilhermedosantoss.nexus.payments.application.dto;

/**
 * O que foi feito de uma notificação do provedor de pagamento ({@code PAY-05}). Em nenhum dos casos
 * um pagamento mudou: isso só acontece quando o provedor é perguntado.
 */
public enum NotificationOutcome {
  /** Anotada. O provedor é perguntado sobre a cobrança em segundos. */
  RECORDED,
  /**
   * Nenhum pagamento feito com este provedor tem aquela cobrança ou aquele identificador. É como
   * aparece uma venda feita fora desta plataforma, com a mesma conta. Enviar de novo não ajudaria.
   */
  UNKNOWN_CHARGE,
  /**
   * O pagamento já tem tantas cobranças esperando resposta quantas se chega a perguntar, e esta é
   * nova. Nenhum pagamento legítimo chega aqui: isto existe para quem conhece o identificador de um
   * pagamento não conseguir fazer a plataforma perguntar sobre cobranças sem fim.
   */
  TOO_MANY_CHARGES
}
