package com.guilhermedosantoss.nexus.organizations.domain.invitation;

/**
 * A situação gravada de um convite ({@code ACC-03}, regras de domínio, seção 5). Só {@link
 * #PENDING} muda, e só para um dos três estados finais; o trigger {@code
 * invitations_guard_transition} do banco impõe a mesma regra.
 */
public enum InvitationStatus {
  /**
   * Criado, ainda não usado, revogado ou marcado como vencido. Depois da validade, está vencido de
   * fato.
   */
  PENDING,
  /** Usado uma vez pelo destinatário ({@code ACC-04}). */
  ACCEPTED,
  /**
   * Cancelado por um OWNER ou ADMIN, ou pela perda da autoridade de quem o emitiu ({@code GOV-33}).
   */
  REVOKED,
  /** Registrado como vencido por uma operação que o encontrou depois da validade. */
  EXPIRED
}
