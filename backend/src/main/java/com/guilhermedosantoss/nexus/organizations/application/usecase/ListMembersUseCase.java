package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Lista os membros da organização com papel e situação: a visão administrativa ({@code ACC-02},
 * {@code UC-ACC-02}, {@code GOV-25} A).
 *
 * <p>É permitida por {@code MEMBER_LIST} (OWNER, ADMIN e MANAGER); qualquer outro papel é recusado
 * com {@code 403} antes de o banco ser lido. Listar não concede mais nada: um MANAGER vê a lista e
 * continua sem poder mudar ninguém. Por padrão, as memberships ativas; as revogadas são o histórico
 * de remoções, quando pedido.
 */
public interface ListMembersUseCase extends UseCase<ListMembersQuery, MemberPage> {}
