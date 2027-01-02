package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.OptionalLong;

/**
 * Quantos membros ativos a organização tem, para quem pode ver quem são ({@code WEB-05}).
 *
 * <p>O número segue a lista que resume: é permitido por {@code MEMBER_LIST_COLLABORATORS}, como
 * {@link ListCollaboratorsUseCase}. Um papel que a matriz não deixa ver os colaboradores recebe uma
 * resposta vazia, em vez de uma recusa, porque o número é uma parte de uma leitura maior (o resumo
 * da organização) que esse papel ainda pode fazer; a resposta vazia diz "não cabe a você saber",
 * nunca "zero".
 *
 * <p>Participa da transação de tenant de quem chama, quando há uma, para outro módulo poder compor
 * com a própria leitura sem uma segunda conexão.
 */
public interface CountCollaboratorsUseCase extends UseCase<TenantAccess, OptionalLong> {}
