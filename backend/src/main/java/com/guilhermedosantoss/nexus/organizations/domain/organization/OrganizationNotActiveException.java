package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Foi pedida uma mudança a uma organização que não está ativa ({@code ORG-03}, {@code GOV-15}).
 *
 * <p>Normalmente é inalcançável por HTTP: o resolvedor de acesso já recusa uma organização suspensa
 * com {@code 403 tenant.suspended} antes de qualquer caso de uso rodar. Existe para o aggregate
 * manter a regra sozinho, seja quem for que o chame, e responder com um conflito se um dia uma
 * suspensão for confirmada entre a resolução e a mudança.
 */
public final class OrganizationNotActiveException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.not_active");

  /** Só {@link Organization} decide isto. */
  OrganizationNotActiveException() {
    super(CODE, ErrorCategory.CONFLICT, "The organization is suspended and cannot be changed.");
  }
}
