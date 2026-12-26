package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.postgresql.core.BaseConnection;
import org.postgresql.core.TransactionState;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.ResourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opens PostgreSQL transactions bound to one tenant and keeps tenant-scoped code inside them.
 *
 * <p><strong>How the tenant reaches the database.</strong> Row-Level Security policies compare each
 * row with the setting {@code app.tenant_id} of the database session. This class sets it with
 * {@code set_config(name, value, true)}; the third argument makes the value local to the
 * transaction, so PostgreSQL discards it on commit and on rollback. Nothing has to be cleaned up
 * when the connection returns to the pool, and no failure path can leave a tenant behind on a
 * pooled connection.
 *
 * <p><strong>Order that must not change.</strong> The transaction is started first, the tenant is
 * bound as its first statement, and only then does the work run. A statement issued before the
 * binding would run with no tenant. Because the binding and the work use the same {@link
 * DataSource} inside one Spring-managed transaction, they share one physical connection.
 *
 * <p><strong>The in-memory binding is a guard, not the authority.</strong> The tenant of the active
 * transaction is also registered with {@link TransactionSynchronizationManager}, the same
 * thread-bound registry in which Spring keeps the connection of the transaction. It lets nested
 * calls and repositories fail fast without a database round trip. It is never used to decide what a
 * query may see: that is decided by the database setting. If the two ever disagreed, queries would
 * be filtered by the database value, and since repositories also pass the tenant explicitly in
 * their statements, a mismatch yields no rows instead of rows of another tenant.
 *
 * <p><strong>Nested calls.</strong> A call that finds an active transaction never opens another
 * one. It joins when the tenant matches, and fails otherwise. Any failure of a nested call marks
 * the whole transaction as rollback-only: if the outer work swallows the exception, the commit is
 * refused with Spring's {@code UnexpectedRollbackException} instead of silently persisting half a
 * unit of work. Independent inner transactions are deliberately not offered. They would need a
 * second connection while the first one waits, which exhausts a small pool under load, and they
 * would let audit entries or quota counters commit apart from the change they describe.
 *
 * <p><strong>Returning normally means committed.</strong> PostgreSQL aborts a transaction as soon
 * as one statement fails, and answers the later {@code COMMIT} with a rollback that the JDBC driver
 * does not report. Work that swallowed a statement failure would therefore return normally while
 * nothing was persisted. Before committing, this class asks the driver for the state of the
 * transaction (a local lookup, no round trip) and fails with {@code UnexpectedRollbackException}
 * when the database has already aborted it.
 *
 * <p><strong>Thread confinement.</strong> The transaction and its binding belong to the calling
 * thread. Work started on another thread sees neither and must open its own transaction with a
 * tenant taken from its own payload.
 *
 * <p><strong>Integrations.</strong> The same class implements {@link IntegrationTransactionRunner}:
 * an integration request has an organization and no person, and gets only read-only transactions.
 * Keeping it here leaves one place in the application that binds an organization to a connection.
 *
 * <p>This class never authorizes. It trusts that the {@link TenantContext} was produced by the
 * tenant access resolver, and the {@link IntegrationAccess} by the integration access resolver; an
 * architecture rule restricts who may construct a context.
 */
@Component
final class JdbcTenantTransactionRunner
    implements TenantTransactionRunner, TenantTransactionGuard, IntegrationTransactionRunner {

  /**
   * Binds the tenant to the current transaction. The value is always a bind parameter: this is the
   * most sensitive statement of the application and must never be built by concatenation. The
   * {@code true} argument is what confines the value to the transaction; with {@code false} it
   * would survive the commit and travel with the pooled connection to the next request.
   */
  private static final String BIND_TENANT_SQL = "select set_config('app.tenant_id', ?, true)";

  private final DataSource dataSource;
  private final JdbcClient jdbc;
  private final TransactionTemplate readWrite;
  private final TransactionTemplate readOnly;

  /**
   * Joins the transaction that is already active and fails when there is none. A failure inside it
   * marks the surrounding transaction as rollback-only, which is how nested failures doom the whole
   * unit of work.
   */
  private final TransactionTemplate participation;

  /** Key of the in-memory binding; one per runner so two runners never read each other's state. */
  private final Object bindingKey = new Object();

  /**
   * Creates the runner over the runtime connection pool.
   *
   * <p>The statement client is built here from the same {@link DataSource} the transaction manager
   * controls. Accepting an arbitrary client would allow a configuration in which the tenant is
   * bound on one connection while the work runs on another, so that mismatch is rejected at startup
   * instead of being discovered as missing rows in production.
   *
   * @param transactionManager transaction manager of the runtime {@code DataSource}
   * @param dataSource runtime connection pool, connected as the least-privileged database role
   * @throws IllegalStateException if the transaction manager does not manage {@code dataSource}
   */
  JdbcTenantTransactionRunner(
      PlatformTransactionManager transactionManager, DataSource dataSource) {
    Objects.requireNonNull(transactionManager, "transactionManager");
    Objects.requireNonNull(dataSource, "dataSource");
    if (!(transactionManager instanceof ResourceTransactionManager resourceManager)
        || resourceManager.getResourceFactory() != dataSource) {
      throw new IllegalStateException(
          "The tenant transaction runner needs the transaction manager of its own DataSource");
    }
    this.dataSource = dataSource;
    this.jdbc = JdbcClient.create(dataSource);
    this.readWrite = new TransactionTemplate(transactionManager);
    this.readOnly = new TransactionTemplate(transactionManager);
    this.readOnly.setReadOnly(true);
    this.participation = new TransactionTemplate(transactionManager);
    this.participation.setPropagationBehavior(TransactionDefinition.PROPAGATION_MANDATORY);
  }

  @Override
  public <T> T execute(TenantContext context, Supplier<T> work) {
    return inTransaction(context, false, work);
  }

  @Override
  public <T> T read(TenantContext context, Supplier<T> work) {
    return inTransaction(context, true, work);
  }

  /** Read-only by construction: there is no read-write counterpart for integrations. */
  @Override
  public <T> T read(IntegrationAccess access, Supplier<T> work) {
    Objects.requireNonNull(work, "work");
    if (access == null) {
      throw violation("An integration transaction was requested without an integration access");
    }
    return inTransaction(access.tenantId(), true, work);
  }

  @Override
  public void requireActive(TenantId tenantId) {
    Objects.requireNonNull(tenantId, "tenantId");
    Binding active = activeBinding();
    if (active == null) {
      throw violation("Tenant-scoped persistence was called outside a tenant transaction");
    }
    if (!active.tenantId().equals(tenantId)) {
      throw violation(
          "Persistence for tenant %s was called inside the transaction of tenant %s"
              .formatted(tenantId, active.tenantId()));
    }
  }

  private <T> T inTransaction(TenantContext context, boolean readOnlyWork, Supplier<T> work) {
    Objects.requireNonNull(work, "work");
    if (context == null) {
      // Fail closed before a connection is taken: there is no "default tenant" to fall back to.
      throw violation("A tenant transaction was requested without a tenant context");
    }
    return inTransaction(context.tenantId(), readOnlyWork, work);
  }

  private <T> T inTransaction(TenantId tenantId, boolean readOnlyWork, Supplier<T> work) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      return join(tenantId, readOnlyWork, work);
    }
    return open(tenantId, readOnlyWork, work);
  }

  private <T> T open(TenantId tenantId, boolean readOnlyWork, Supplier<T> work) {
    TransactionTemplate transaction = readOnlyWork ? readOnly : readWrite;
    return transaction.execute(status -> {
      bindInDatabase(tenantId);
      TransactionSynchronizationManager.bindResource(
          bindingKey, new Binding(tenantId, readOnlyWork));
      try {
        T result = work.get();
        requireCommittable();
        return result;
      } finally {
        // Removed before the transaction completes, whatever the outcome, so the thread can
        // never carry the binding of a finished transaction into its next unit of work.
        TransactionSynchronizationManager.unbindResource(bindingKey);
      }
    });
  }

  private <T> T join(TenantId tenantId, boolean readOnlyWork, Supplier<T> work) {
    Binding active = activeBinding();
    if (active == null) {
      // Someone demarcated a transaction without going through this class, so no tenant was bound
      // in it. Adopting it would run tenant-scoped code in a transaction with no tenant.
      throw violation("A transaction that the tenant transaction runner did not open is active");
    }
    if (!active.tenantId().equals(tenantId)) {
      throw violation(
          "A transaction of tenant %s cannot continue as tenant %s"
              .formatted(active.tenantId(), tenantId));
    }
    if (active.readOnly() && !readOnlyWork) {
      // The database would reject the write anyway; failing here names the real mistake.
      throw violation("Read-write work was requested inside a read-only tenant transaction");
    }
    return participation.execute(status -> work.get());
  }

  /**
   * Sets the tenant in the database session and confirms the value the database reports back.
   *
   * <p>The comparison costs nothing, because {@code set_config} returns the value it stored. It
   * turns any future change that stops the statement from taking effect into an immediate rollback
   * instead of a transaction that runs with no tenant.
   */
  private void bindInDatabase(TenantId tenantId) {
    String requested = tenantId.toString();
    String stored = jdbc.sql(BIND_TENANT_SQL).param(requested).query(String.class).single();
    if (!requested.equals(stored)) {
      throw new TenantTransactionViolationException(
          "The database session did not store the tenant of the transaction");
    }
  }

  /**
   * Refuses to commit a transaction that PostgreSQL has already aborted.
   *
   * <p>Called only when the work returned normally. If a statement failed and the work swallowed
   * the exception, the server would turn the commit into a rollback and the driver would stay
   * silent, so the caller would be told that its writes were persisted. The state is read from the
   * driver, which tracks it from the server's replies: no statement is sent.
   *
   * <p>The lookup needs the PostgreSQL driver API. This class is PostgreSQL-specific anyway (the
   * tenant binding is), and a connection that is not a PostgreSQL connection fails here rather than
   * running without this protection.
   */
  private void requireCommittable() {
    // Inside a transaction this returns the connection already bound to it, never a new one.
    Connection connection = DataSourceUtils.getConnection(dataSource);
    try {
      TransactionState state = connection.unwrap(BaseConnection.class).getTransactionState();
      if (state == TransactionState.FAILED) {
        throw new UnexpectedRollbackException(
            "A statement failed inside the tenant transaction and the failure was not propagated;"
                + " the database has aborted the transaction and nothing can be committed");
      }
    } catch (SQLException notAPostgresConnection) {
      throw new IllegalStateException(
          "The tenant transaction runner requires a PostgreSQL connection", notAPostgresConnection);
    } finally {
      DataSourceUtils.releaseConnection(connection, dataSource);
    }
  }

  private Binding activeBinding() {
    return (Binding) TransactionSynchronizationManager.getResource(bindingKey);
  }

  /**
   * Builds the failure and, when a transaction is active, dooms it first.
   *
   * <p>Marking the transaction through a participating scope sets the global rollback-only flag:
   * even if the caller catches the exception, the outermost commit is refused. A tenant mix-up must
   * not be something calling code can recover from by accident.
   */
  private TenantTransactionViolationException violation(String message) {
    TenantTransactionViolationException failure = new TenantTransactionViolationException(message);
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      try {
        participation.executeWithoutResult(TransactionStatus::setRollbackOnly);
      } catch (TransactionException undoomable) {
        // The active transaction belongs to another transaction manager and cannot be marked from
        // here. The violation is still reported; whoever opened that transaction sees it fail.
        failure.addSuppressed(undoomable);
      }
    }
    return failure;
  }

  /**
   * Tenant and mode of the transaction that is active on the current thread.
   *
   * @param tenantId tenant bound in the database for this transaction
   * @param readOnly whether the transaction was opened read-only
   */
  private record Binding(TenantId tenantId, boolean readOnly) {}
}
