/**
 * Payments module: checkout, charges, confirmation and deduplication. Only the domain ({@link
 * com.guilhermedosantoss.nexus.payments.domain.payment}) and the storage ({@link
 * com.guilhermedosantoss.nexus.payments.application.port.PaymentStore}) are written: no use case
 * creates a payment, asks a provider for a charge or exposes a route yet, and the {@code
 * PaymentGateway} outbound port does not exist.
 *
 * <p>No provider call may happen inside a database transaction. See ADR-007.
 */
package com.guilhermedosantoss.nexus.payments;
