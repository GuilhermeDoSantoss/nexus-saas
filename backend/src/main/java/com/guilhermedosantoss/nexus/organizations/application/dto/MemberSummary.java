package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.Objects;

/**
 * Um membro como a visão administrativa o mostra ({@code ACC-02}, {@code GOV-25} A): quem é, com
 * qual papel e situação, desde quando e, se foi removido, até quando.
 *
 * <p>Nada mais sobre a pessoa: nem o emissor, nem o subject no provedor de identidade, nem e-mail;
 * o nome de exibição vem à parte, na página ({@code GOV-27}). Só membros cujo papel permite listar
 * com papel e situação o recebem.
 *
 * @param identityId o identificador da pessoa na plataforma
 * @param role o papel nesta organização
 * @param status ativa ou revogada
 * @param joinedAt quando a membership foi criada, pelo relógio do banco
 * @param revokedAt quando ela terminou, ou {@code null} enquanto ativa
 */
public record MemberSummary(
    IdentityId identityId,
    MembershipRole role,
    MembershipStatus status,
    Instant joinedAt,
    Instant revokedAt) {

  /**
   * Recusa uma linha incompleta; {@code revokedAt} é nulo exatamente enquanto a membership está
   * ativa.
   */
  public MemberSummary {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(joinedAt, "joinedAt");
    if ((status == MembershipStatus.REVOKED) != (revokedAt != null)) {
      throw new IllegalArgumentException("revokedAt must be present exactly when revoked");
    }
  }
}
