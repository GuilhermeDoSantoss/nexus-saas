package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangedMember;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Dá outro papel a um membro ({@code ACC-02}, {@code UC-ACC-06}).
 *
 * <p>OWNER muda qualquer membro para qualquer papel; ADMIN muda quem não é OWNER para qualquer
 * papel menos OWNER; ninguém mais muda papéis ({@code GOV-16}, {@code GOV-25} C). A organização
 * nunca fica sem um OWNER ativo, nem com requisições simultâneas. A mudança e o evento de auditoria
 * dela, com o papel anterior e o novo, são confirmados juntos ou não acontecem. Pedir o papel que o
 * membro já tem não muda nem registra nada.
 */
public interface ChangeMemberRoleUseCase extends UseCase<ChangeMemberRoleCommand, ChangedMember> {}
