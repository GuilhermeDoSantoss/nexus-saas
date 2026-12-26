package com.guilhermedosantoss.nexus.shared.application.port;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import java.util.function.Supplier;

/**
 * Runs the work of an integration request inside a <strong>read-only</strong> transaction bound to
 * the organization the service principal is linked to ({@code API-07}).
 *
 * <p><b>Why a port of its own.</b> An integration has no person: there is no {@code TenantContext}
 * for it, by design, so nothing written for people (permission matrix, audit of an actor) can be
 * handed a machine. And the integration API reads only: this port offers no read-write method, and
 * the transaction it opens is read-only in PostgreSQL itself, so even a defect in a future handler
 * cannot write through it. Writing for integrations would need a new port and a decision, not a
 * flag.
 *
 * <p>Same guarantees as {@link TenantTransactionRunner}: the organization is bound in the database
 * before the work runs and is local to the transaction; Row-Level Security shows only its rows; a
 * missing access fails before a connection is taken; a nested call joins only a transaction of the
 * same organization. The {@link IntegrationAccess} must come from the integration access resolver,
 * which confirmed the active link of the principal to the organization at this request.
 */
public interface IntegrationTransactionRunner {

  /**
   * Runs work that only reads, in a read-only transaction of {@code access}'s organization.
   *
   * @param access the organization resolved for the service principal; never client input
   * @param work the unit of work; runs exactly once
   * @param <T> type of the result
   * @return whatever the work returns, possibly {@code null}
   * @throws TenantTransactionViolationException if the access is missing or the call would mix
   *     organizations
   */
  <T> T read(IntegrationAccess access, Supplier<T> work);
}
