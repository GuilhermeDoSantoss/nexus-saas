package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.Optional;

/**
 * A membership ativa de um principal autenticado numa organização, se houver ({@code ISO-06}, sobre
 * a consulta de {@code ISO-03}).
 *
 * <p>Publicado por {@code organizations}, dono das memberships, para o resolvedor de acesso à
 * organização de {@code access}; nenhum outro módulo lê as tabelas de membership. Roda antes de
 * existir um contexto de tenant e não precisa de um: a resposta vem das funções de consulta
 * restrita, que só podem descrever o principal nomeado na consulta.
 *
 * <p>Um resultado vazio cobre todo caso em que o principal não pode agir na organização (sem
 * membership, revogada, organização desconhecida, principal desconhecido). Uma falha do banco segue
 * adiante; nunca é comunicada como um resultado vazio.
 */
public interface FindActiveMembershipUseCase
    extends UseCase<ActiveMembershipQuery, Optional<ActiveMembership>> {}
