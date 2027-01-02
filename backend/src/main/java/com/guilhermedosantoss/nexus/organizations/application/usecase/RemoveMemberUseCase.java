package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Remove um membro da organização ({@code ACC-02}, {@code UC-ACC-07}).
 *
 * <p>A membership é revogada, e não apagada: a linha fica como histórico, e a pessoa perde o acesso
 * a partir da próxima requisição. A identidade global e as memberships da pessoa em outras
 * organizações não são tocadas. OWNER remove qualquer um; ADMIN remove quem não é OWNER; ninguém
 * mais remove. O último OWNER ativo nunca é removido, nem com requisições simultâneas. A remoção e
 * o evento de auditoria dela são confirmados juntos ou não acontecem.
 */
public interface RemoveMemberUseCase extends UnitUseCase<RemoveMemberCommand> {}
