package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.CollaboratorPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Lista as pessoas com quem um membro trabalha: a visão de colaboração ({@code ACC-02}, {@code
 * GOV-25} A).
 *
 * <p>É permitida por {@code MEMBER_LIST_COLLABORATORS} (todo papel menos VIEWER). Só membros
 * ativos, e deles só o identificador público e o nome de exibição ({@code GOV-27}): nem papel,
 * situação, datas, emissor, subject ou fato administrativo, então quem tem menos privilégio só fica
 * sabendo quem está na equipe.
 */
public interface ListCollaboratorsUseCase
    extends UseCase<ListCollaboratorsQuery, CollaboratorPage> {}
