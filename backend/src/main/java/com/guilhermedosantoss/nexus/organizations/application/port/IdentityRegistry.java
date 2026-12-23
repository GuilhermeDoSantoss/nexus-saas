package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.identity.DisplayName;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import java.util.Optional;

/**
 * Outbound port: the store of global identities.
 *
 * <p>Contract the adapter must honour, because the use case relies on it and adds nothing:
 *
 * <ul>
 *   <li><b>One identity per external identity.</b> Any number of calls, sequential or concurrent,
 *       with the same issuer and subject return the same identifier. Uniqueness is enforced by the
 *       store (a unique constraint), never by checking first and inserting after: two first
 *       accesses can always pass the check together.
 *   <li><b>Exactly one first access.</b> {@code firstAccess} is true only for the call whose row
 *       was created; a concurrent call that lost the race gets false and the winner's identifier.
 *   <li><b>Atomic with the caller.</b> Inside a transaction the registration commits or rolls back
 *       with it; a rolled-back registration leaves no identity.
 *   <li><b>Nothing else is revealed.</b> The store answers for one external identity at a time; it
 *       offers no listing and no search.
 * </ul>
 */
public interface IdentityRegistry {

  /**
   * Returns the identity of {@code externalIdentity}, creating it on the first call.
   *
   * @throws IllegalStateException if the store neither created nor found the identity, which means
   *     its integrity is broken; never a normal outcome
   */
  RegisteredIdentity register(ExternalIdentity externalIdentity);

  /**
   * Records the display name of an already registered identity, as of this sign-in ({@code
   * GOV-27}). Empty clears it: the latest sign-in is the source, and a person who removed their
   * name at the provider must not keep showing the old one.
   *
   * <p>Changes the display name and nothing else, and reveals nothing: the caller learns neither
   * whether the identity exists nor whether the name changed. Concurrent sign-ins of the same
   * person write the same value; the last one wins.
   */
  void recordDisplayName(ExternalIdentity externalIdentity, Optional<DisplayName> displayName);
}
