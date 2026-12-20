package com.guilhermedosantoss.nexus.shared.application.port;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.function.Supplier;

/**
 * Runs a unit of work inside a database transaction bound to exactly one tenant.
 *
 * <p>This port is the only transaction boundary of tenant-scoped code. A use case authorizes the
 * operation, then calls this port; everything the work reads or writes through the persistence
 * adapters happens in one transaction, on one database connection, in which Row-Level Security
 * shows only the rows of {@link TenantContext#tenantId()}.
 *
 * <p><strong>Guarantees of every implementation</strong>
 *
 * <ul>
 *   <li>The tenant is bound in the database before the work runs and is local to the transaction:
 *       it disappears on commit and on rollback, so a pooled connection never carries it to the
 *       next caller.
 *   <li>The work commits when it returns and rolls back when it throws any exception.
 *   <li>A missing context fails before a connection is taken (fail closed).
 * </ul>
 *
 * <p><strong>Nested calls.</strong> A call made while a tenant transaction is already active on the
 * same thread joins it when it names the same tenant. It never opens an independent transaction. A
 * nested call that names another tenant, that asks to write inside a read-only transaction, or that
 * finds a transaction this port did not open fails with {@link
 * TenantTransactionViolationException}, and the surrounding transaction can then only roll back,
 * even if the caller catches the exception. The same applies when nested work throws: the whole
 * transaction is doomed, there is no partial success.
 *
 * <p><strong>What the work must not do.</strong> It must not call external systems (HTTP, message
 * brokers): a slow provider would keep a connection and row locks open. It must not hand the
 * transaction to another thread either. Asynchronous work receives the tenant in its own payload
 * and opens its own transaction through this port.
 *
 * <p>This port does not authorize anything. Binding a tenant makes the database enforce isolation
 * for work that was already authorized; it is not a permission check.
 */
public interface TenantTransactionRunner {

  /**
   * Runs read-write work and returns its result.
   *
   * @param context who acts on which tenant; never taken directly from client input
   * @param work the unit of work; runs exactly once
   * @param <T> type of the result
   * @return whatever the work returns, possibly {@code null}
   * @throws TenantTransactionViolationException if the context is missing or the call would mix
   *     tenants, as described in the class documentation
   */
  <T> T execute(TenantContext context, Supplier<T> work);

  /**
   * Runs work that only reads, in a transaction the database itself treats as read-only: a write
   * attempted by the work is rejected by the database instead of being silently accepted.
   *
   * <p>Joining an active read-write transaction of the same tenant is allowed and does not make
   * that transaction read-only.
   *
   * @param context who acts on which tenant; never taken directly from client input
   * @param work the unit of work; runs exactly once
   * @param <T> type of the result
   * @return whatever the work returns, possibly {@code null}
   * @throws TenantTransactionViolationException if the context is missing or the call would mix
   *     tenants, as described in the class documentation
   */
  <T> T read(TenantContext context, Supplier<T> work);

  /**
   * Runs read-write work that produces no result. Same rules as {@link #execute}.
   *
   * @param context who acts on which tenant; never taken directly from client input
   * @param work the unit of work; runs exactly once
   */
  default void run(TenantContext context, Runnable work) {
    execute(
        context,
        () -> {
          work.run();
          return null;
        });
  }
}
