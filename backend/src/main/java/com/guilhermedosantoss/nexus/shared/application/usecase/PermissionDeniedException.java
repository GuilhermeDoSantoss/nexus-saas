package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O papel do membro nesta organização não permite a ação ({@code ACC-01}).
 *
 * <p>Só membros a recebem: sem uma membership ativa, o resolvedor de acesso à organização já
 * respondeu {@code 404}. O texto é constante: não cita a ação, nem o papel do membro, nem o de mais
 * ninguém. A recusa é registrada pela borda com o código dela e o padrão da rota, o que identifica
 * a ação sem nenhum identificador de pessoa ou de organização.
 */
public final class PermissionDeniedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Publicado no catálogo de erros. */
  public static final ErrorCode CODE = ErrorCode.of("authorization.permission_denied");

  public PermissionDeniedException() {
    super(
        CODE,
        ErrorCategory.ACCESS_DENIED,
        "Your role in this organization does not allow this operation.");
  }
}
