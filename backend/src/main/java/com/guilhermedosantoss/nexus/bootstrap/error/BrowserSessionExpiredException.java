package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;
import org.springframework.security.core.AuthenticationException;

/**
 * Uma sessão do navegador que existiu, mas chegou ao limite de inatividade ou ao absoluto ({@code
 * IAM-06}).
 *
 * <p>É comunicada à parte da ausência de sessão ({@code auth.session_expired}, e não {@code
 * auth.authentication_required}) para a interface poder dizer à pessoa por que precisa entrar de
 * novo. Não revela nada que sirva a um atacante: quem tem um cookie vencido só descobre que ele não
 * vale mais, o que qualquer requisição mostraria. A mensagem é fixa.
 */
public final class BrowserSessionExpiredException extends AuthenticationException {

  @Serial private static final long serialVersionUID = 1L;

  public BrowserSessionExpiredException() {
    super("Browser session expired");
  }
}
