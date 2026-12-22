package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.function.Function;

/**
 * Runs the creation of a new organization in a tenant transaction of its own ({@code ORG-02}).
 *
 * <p>The problem it solves: every tenant transaction needs a {@link TenantContext}, and only the
 * {@code access} module creates one, after proving an active membership. When an organization is
 * created there is no membership yet: the OWNER is written in that very transaction.
 *
 * <p>Why it cannot be used to enter an existing organization: it takes <b>no tenant identifier</b>.
 * The implementation generates a new random identifier on the server and binds the transaction to
 * it, so the only rows the work can see or write are those of an organization that does not exist
 * yet; Row-Level Security refuses anything else. The context is handed to {@code work} for that one
 * transaction and is not returned: after the commit, the organization is reached like any other,
 * through the {@link TenantAccessResolver} and the OWNER membership just created.
 *
 * <p>The creator is the {@link AuthenticatedIdentity} of the session, which only {@code access} can
 * build: nobody can provision in the name of another person.
 */
public interface TenantProvisioning {

  /**
   * Opens one tenant transaction bound to a newly generated organization identifier, with {@code
   * creator} as the identity of the context, and runs {@code work} in it. Commits if {@code work}
   * returns, rolls back if it throws.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     called inside another tenant transaction: a new organization is never created as part of
   *     another organization's work
   */
  <T> T inNewTenant(AuthenticatedIdentity creator, Function<TenantContext, T> work);
}
