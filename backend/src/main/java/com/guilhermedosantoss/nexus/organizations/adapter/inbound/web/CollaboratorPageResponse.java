package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.CollaboratorPage;
import java.util.List;

/**
 * Uma página da visão de colaboração.
 *
 * @param items os membros ativos, em ordem estável
 * @param nextCursor o que enviar como {@code cursor} para a próxima página; {@code null} na última
 */
public record CollaboratorPageResponse(List<CollaboratorResponse> items, String nextCursor) {

  static CollaboratorPageResponse of(CollaboratorPage page) {
    return new CollaboratorPageResponse(
        page.collaborators().stream()
            .map(identity ->
                new CollaboratorResponse(
                    identity.toString(), page.displayNameOf(identity).orElse(null)))
            .toList(),
        page.continueAfter().map(MemberCursor::encodeCollaborator).orElse(null));
  }
}
