package com.guilhermedosantoss.nexus.payments.domain.payment;

/**
 * Os planos que podem ser comprados. FREE não é um deles, então uma cobrança por ele nem pode ser
 * escrita.
 *
 * <p>É um enum deste módulo, e não o de {@code entitlements}: um módulo usa outro só pelos casos de
 * uso dele, e o que se pode comprar é menos do que o que existe. Os nomes são os códigos do
 * catálogo.
 */
public enum PaidPlan {
  PRO
}
