package com.guilhermedosantoss.nexus.organizations.application.port;

/**
 * Outbound port: the identity providers whose principals may become identities.
 *
 * <p>Why the use case asks, when Spring Security already validated the token: defence in depth at
 * the boundary of the data. Registration is the only way a principal enters the platform's records,
 * and a caller that passed an issuer from the wrong place (a header, a second client registration,
 * a test helper left in production) would otherwise create identities for a provider nobody
 * configured. The answer comes from the same configuration as the token validation, so the two
 * cannot drift apart.
 */
public interface TrustedIdentityIssuers {

  /** Whether principals of {@code issuer}, compared as an exact string, may be registered. */
  boolean trusts(String issuer);
}
