package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Runs the acceptance of an invitation in a tenant transaction of the invitation's organization
 * ({@code ACC-04}), for a person who is not a member of it yet.
 *
 * <p>The problem it solves: every tenant transaction needs a {@link TenantContext}, and only the
 * {@code access} module creates one, normally after proving an active membership ({@link
 * TenantAccessResolver}). Someone accepting an invitation has no membership: it is written in that
 * very transaction. Like {@link TenantProvisioning}, this is a narrow, named exception.
 *
 * <p>Why it cannot be used to enter an arbitrary organization: it takes <b>no tenant
 * identifier</b>, only the SHA-256 of an invitation token. The organization is the one of the
 * single invitation that carries that hash, found by a restricted lookup; without the secret token
 * there is no way in. The context is handed to {@code work} for one transaction and is never
 * returned: it carries no role, and after the commit the organization is reached like any other,
 * through the tenant access resolver and the membership just created.
 */
public interface TenantJoining {

  /**
   * Finds the invitation carrying {@code tokenHash} and, if there is one, opens one tenant
   * transaction bound to its organization, with {@code acceptor} as the identity of the context,
   * and runs {@code work} with that context and the invitation identifier. Commits if {@code work}
   * returns, rolls back if it throws.
   *
   * @return the result of {@code work}, or empty when no invitation carries the hash
   */
  <T> Optional<T> inInvitedTenant(
      AuthenticatedIdentity acceptor, byte[] tokenHash, BiFunction<TenantContext, UUID, T> work);
}
