package com.guilhermedosantoss.nexus.organizations.application.usecase;

/**
 * An identity was presented by an issuer the platform does not trust.
 *
 * <p>Never an expected outcome: Spring Security rejects such tokens before any use case runs, so
 * reaching this exception means a caller read the issuer from somewhere else. It is therefore not
 * part of the public error catalogue and surfaces as an internal error; nothing is registered. The
 * message names the issuer (a public URL) and never the subject.
 */
public final class UntrustedIdentityIssuerException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public UntrustedIdentityIssuerException(String issuer) {
    super("Identity issuer is not trusted: " + issuer);
  }
}
