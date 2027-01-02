package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import java.time.Instant;

/**
 * Um membro na lista administrativa: identificador, nome de exibição, papel, situação, quando a
 * membership começou e, se foi removido, quando terminou. Sem emissor, subject ou dados de contato.
 *
 * <p>{@code displayName} ({@code GOV-27}) é o nome que o provedor de identidade deu na última
 * entrada da pessoa, só para mostrar; {@code null} quando não há, e para membros removidos, cujo
 * nome não é mais lido.
 */
public record MemberResponse(
    String identityId,
    String displayName,
    String role,
    String status,
    Instant joinedAt,
    Instant revokedAt) {

  static MemberResponse of(MemberSummary member, String displayName) {
    return new MemberResponse(
        member.identityId().toString(),
        displayName,
        member.role().name(),
        member.status().name(),
        member.joinedAt(),
        member.revokedAt());
  }
}
