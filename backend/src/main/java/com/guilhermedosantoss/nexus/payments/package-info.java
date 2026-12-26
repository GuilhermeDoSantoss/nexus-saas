/**
 * Payments module: checkout, charges, confirmation and deduplication. Planned, not implemented yet:
 * the module holds only its layer packages so far, and the {@code PaymentGateway} outbound port is
 * still to be written.
 *
 * <p>No provider call may happen inside a database transaction. See ADR-007.
 */
package com.guilhermedosantoss.nexus.payments;
