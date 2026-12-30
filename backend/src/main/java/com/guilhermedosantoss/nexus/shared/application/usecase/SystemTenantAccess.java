package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Gives the platform a tenant context for work that nobody asked for ({@code PAY-06}).
 *
 * <p>The problem it solves: every tenant transaction needs a {@link TenantContext}, and only the
 * {@code access} module creates one, after proving who the person is and that they belong to the
 * organization ({@link TenantAccessResolver}). A periodic routine has no person, and neither has a
 * message of the payment provider. Like {@link TenantProvisioning} and {@link TenantJoining}, this
 * is a narrow, named exception.
 *
 * <p>What limits it:
 *
 * <ul>
 *   <li>The context has <b>no identity</b>. Whatever records or decides on behalf of a person fails
 *       with it ({@link TenantContext#identityId}), so the work cannot be attributed to somebody.
 *   <li>It carries no role and grants no permission, and Row-Level Security confines it to that
 *       organization like any other.
 *   <li>The organization must come from the platform's own data, never from a request: nothing here
 *       checks who is asking. Architecture rules name the use cases that may use this contract, and
 *       from where each of them may be started: a routine only by its own schedule, and the
 *       notification of the payment provider ({@code PAY-05}) only by the adapter that proves who
 *       sent it. The organization of a notification is the one of the payment that the platform
 *       finds, and never one that the message names. No operation of a person is among them.
 * </ul>
 *
 * <p>A suspended organization is not refused. The suspension stops its people from working, and
 * what the platform owes to it goes on: a payment made before is still confirmed ({@code GOV-39}).
 */
@FunctionalInterface
public interface SystemTenantAccess {

  /** The context of {@code tenantId} without a person in it. */
  TenantContext contextOf(TenantId tenantId);
}
