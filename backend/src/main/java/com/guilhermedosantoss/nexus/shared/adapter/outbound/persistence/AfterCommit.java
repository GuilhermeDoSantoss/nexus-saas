package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import java.util.Objects;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Runs an action once the current transaction has committed, and never if it rolls back (OBS-02).
 *
 * <p>For side effects that must describe what really happened, such as a business metric counted
 * when an audited operation succeeds: counted inside the transaction, a rollback would leave the
 * metric claiming an operation that does not exist. Lives here because transactions are demarcated
 * only in this package (the architecture rules enforce it), so no other module touches the
 * transaction API to get the same effect.
 *
 * <p>Outside a transaction managed by the application (nothing to wait for) the action is
 * <em>not</em> run: a caller that expected a transaction and has none would otherwise count work
 * that may still be undone by an enclosing scope. The adapters that use this already require an
 * active tenant transaction before they write. The action runs on the committing thread, after the
 * connection's commit; it must be quick and must not throw (a failure there is logged by the
 * framework and cannot affect the committed data).
 */
public final class AfterCommit {

  private AfterCommit() {}

  /**
   * Schedules {@code action} for after the commit of the current transaction.
   *
   * @return whether the action was scheduled ({@code false} when no transaction is active)
   */
  public static boolean run(Runnable action) {
    Objects.requireNonNull(action, "action");
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      return false;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            action.run();
          }
        });
    return true;
  }
}
