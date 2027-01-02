package com.guilhermedosantoss.nexus.shared.domain.authorization;

/**
 * Resultado de perguntar se um membro pode fazer uma ação ({@code ACC-01}).
 *
 * <p>Dois tipos de recusa são distinguidos porque a resposta é diferente (ADR-005): um papel que
 * nunca permite a ação dá {@code 403}; um papel que só a permite em recursos a que o membro está
 * ligado, quando o recurso não é um desses, deixa o módulo dono responder como documenta,
 * tipicamente com {@code 404} para um projeto que o membro não pode ver. As duas são recusas;
 * nenhuma pode ser tratada como permissão.
 */
public enum AuthorizationDecision {

  /** O papel permite a ação, sem condição ou com todas as condições atendidas. */
  ALLOWED,

  /** O papel não permite a ação nesta organização, seja qual for o recurso. */
  DENIED_FOR_ROLE,

  /**
   * O papel só permite a ação sob uma condição do recurso, e os fatos dados não a atendem (ou não a
   * informam).
   */
  DENIED_FOR_RESOURCE;

  /** Se a ação pode seguir. */
  public boolean allowed() {
    return this == ALLOWED;
  }
}
