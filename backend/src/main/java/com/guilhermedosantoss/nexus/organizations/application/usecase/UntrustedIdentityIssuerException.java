package com.guilhermedosantoss.nexus.organizations.application.usecase;

/**
 * Uma identidade foi apresentada por um emissor em que a plataforma não confia.
 *
 * <p>Nunca é um resultado esperado: o Spring Security recusa tokens assim antes de qualquer caso de
 * uso rodar, então chegar a esta exceção significa que quem chamou leu o emissor de outro lugar.
 * Por isso ela não faz parte do catálogo público de erros e aparece como erro interno; nada é
 * registrado. A mensagem nomeia o emissor (uma URL pública), nunca o subject.
 */
public final class UntrustedIdentityIssuerException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public UntrustedIdentityIssuerException(String issuer) {
    super("Identity issuer is not trusted: " + issuer);
  }
}
