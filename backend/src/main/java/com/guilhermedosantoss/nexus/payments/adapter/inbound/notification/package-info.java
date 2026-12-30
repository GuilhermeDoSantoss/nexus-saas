/**
 * What the payment provider sends to the platform without having been asked ({@code PAY-05}). The
 * only place that knows the format of its messages and how they prove who sent them; past it there
 * are only the identifiers of a charge and of a payment.
 *
 * <p>Apart from the browser API of the module on purpose: these requests have no person, no session
 * and no organization, and a rule of the architecture lets only this package write a notification
 * down.
 */
package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;
