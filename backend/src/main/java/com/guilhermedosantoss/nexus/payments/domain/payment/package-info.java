/**
 * The charge that buys the paid plan ({@code PAY-01}, ADR-007).
 *
 * <p>Two facts are kept apart here, because one must never erase the other ({@code GOV-39}): the
 * <b>status</b> says what Nexus concluded about a charge, and the <b>money received</b> says what
 * the provider showed when it was asked. {@link
 * com.guilhermedosantoss.nexus.payments.domain.payment.Payment#settle} compares the two and answers
 * with a {@link com.guilhermedosantoss.nexus.payments.domain.payment.Settlement}: money that does
 * not fit the charge never confirms it and never disappears.
 *
 * <p>Nothing here knows a provider. Names, statuses and formats of a provider are translated by the
 * adapter of the outbound port, and none of them reaches these types.
 */
package com.guilhermedosantoss.nexus.payments.domain.payment;
