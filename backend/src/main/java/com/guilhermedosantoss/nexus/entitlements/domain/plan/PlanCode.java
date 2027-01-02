package com.guilhermedosantoss.nexus.entitlements.domain.plan;

/**
 * Os planos que o produto oferece, pelo código.
 *
 * <p>As constantes são os códigos do catálogo {@code plans}, que o banco restringe ao mesmo
 * conjunto; um teste de paridade falha se os dois divergirem. A ordem das constantes não significa
 * nada.
 */
public enum PlanCode {
  /** O plano em que toda organização começa: sem cartão e sem pagamento. */
  FREE,

  /** O plano pago, ativado só por um pagamento confirmado. */
  PRO;

  /**
   * O plano em que uma organização nova começa. A criação pergunta a este método, em vez de nomear
   * o FREE, para a regra ter um lugar só.
   */
  public static PlanCode startingPlan() {
    return FREE;
  }
}
