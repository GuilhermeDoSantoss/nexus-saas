/**
 * Payments module: checkout, charges, confirmation and deduplication. An OWNER can start a purchase
 * and read it, and the provider behind {@link
 * com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway} is the simulated one.
 * Nothing confirms a payment yet, so no purchase activates the plan ({@code PAY-04}).
 *
 * <p>No provider call may happen inside a database transaction. See ADR-007.
 */
package com.guilhermedosantoss.nexus.payments;
