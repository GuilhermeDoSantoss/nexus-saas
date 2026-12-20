/**
 * Payments module: checkout, charges, confirmation, deduplication and the {@code PaymentGateway}
 * outbound port.
 *
 * <p>No provider call may happen inside a database transaction. See ADR-007.
 */
package io.github.guilhermedosantoss.nexus.payments;
