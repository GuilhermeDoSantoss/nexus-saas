package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um nome de organização vindo de fora fica vazio depois da normalização, é longo demais ou tem
 * caracteres que nunca fazem parte de um nome.
 *
 * <p>O detalhe é constante: diz a regra e nunca repete o valor recusado, que é entrada do cliente e
 * pode trazer qualquer coisa.
 */
public final class InvalidOrganizationNameException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_name");

  /** Só {@link OrganizationName} decide isto. */
  InvalidOrganizationNameException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The organization name must have 1 to 150 characters, without control or text direction characters.");
  }
}
