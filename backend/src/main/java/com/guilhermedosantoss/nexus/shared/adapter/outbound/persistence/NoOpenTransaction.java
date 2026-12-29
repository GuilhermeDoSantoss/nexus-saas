package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import java.util.Objects;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Refuses to go on while a transaction is open: what every call to an external service asks first
 * ({@code PAY-04}, ADR-007).
 *
 * <p>An external service answers when it can. Called inside a transaction, it would keep a
 * connection and every lock of that transaction for as long as it takes, and a few slow answers
 * would stop all organizations. The use cases are written so that this does not happen, but a
 * tenant transaction is joined in silence by whatever runs inside it: a new caller that opened one
 * around such a use case would bring the problem back with nothing to show for it. This makes it
 * fail the first time that it runs.
 *
 * <p>Lives here because only this package touches the transaction API, like {@link AfterCommit}.
 */
public final class NoOpenTransaction {

  private NoOpenTransaction() {}

  /**
   * @param call what is about to be done, for the message of the failure
   * @throws IllegalStateException if a transaction is open in this thread. It is a defect of the
   *     caller, and never a passing failure
   */
  public static void requireFor(String call) {
    Objects.requireNonNull(call, "call");
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("A transaction is open and " + call + " can take seconds");
    }
  }
}
