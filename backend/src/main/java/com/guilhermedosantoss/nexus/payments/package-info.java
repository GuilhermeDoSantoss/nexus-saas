/**
 * Payments module: checkout, charges, confirmation and deduplication. Only the domain is written
 * ({@link com.guilhermedosantoss.nexus.payments.domain.payment}): nothing stores a payment, asks a
 * provider for a charge or exposes a route yet, and the {@code PaymentGateway} outbound port does
 * not exist.
 *
 * <p>No provider call may happen inside a database transaction. See ADR-007.
 */
package com.guilhermedosantoss.nexus.payments;
