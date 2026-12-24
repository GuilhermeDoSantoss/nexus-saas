package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import java.sql.SQLException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;

/**
 * Classifies a lock wait cut short by a transaction-local {@code lock_timeout} as transient.
 *
 * <p>PostgreSQL reports it with SQLSTATE {@code 55P03}, which Spring's JDBC exception translator
 * does not classify. Left alone it would reach the HTTP edge as an unknown failure ({@code 500});
 * as {@link CannotAcquireLockException} it is answered {@code 503}: the transaction rolled back
 * with nothing changed and the same request can succeed later. Used by every adapter that bounds a
 * lock wait (member administration, project quota reservation), so the classification has one home.
 */
public final class LockWaitTimeouts {

  /** SQLSTATE of a lock wait cut by {@code lock_timeout}. */
  static final String LOCK_NOT_AVAILABLE = "55P03";

  private LockWaitTimeouts() {}

  /**
   * The failure as {@link CannotAcquireLockException} when a cause is a lock wait cut short, or the
   * failure unchanged otherwise.
   *
   * @param failure what the statement threw
   * @param held what the statement waited for, for the log; never data of a request
   */
  public static DataAccessException asTransient(DataAccessException failure, String held) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
        return new CannotAcquireLockException(held + " held by another transaction", failure);
      }
    }
    return failure;
  }
}
