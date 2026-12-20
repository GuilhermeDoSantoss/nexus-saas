package com.guilhermedosantoss.nexus.shared.application.port;

/**
 * The tenant transaction boundary was used in a way that could mix tenants or run tenant-scoped
 * code without a tenant.
 *
 * <p>It always indicates a defect in the code, never a client mistake, which is why it does not
 * extend the published failure hierarchy: the HTTP edge reports it as an unexpected error and keeps
 * the message, which may name tenant identifiers, in the log only.
 *
 * <p>Do not catch it to continue. When it is raised inside an active transaction, that transaction
 * has already been marked to roll back.
 */
public final class TenantTransactionViolationException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the failure.
   *
   * @param message diagnostic text for the log; never shown to API callers
   */
  public TenantTransactionViolationException(String message) {
    super(message);
  }
}
