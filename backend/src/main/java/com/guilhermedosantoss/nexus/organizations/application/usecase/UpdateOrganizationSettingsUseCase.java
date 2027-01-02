package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Muda as configurações da organização: o nome de exibição ({@code ORG-03}, UC-ORG-03, FR-ORG-06).
 *
 * <p>Só OWNER, e só a partir da versão atual: uma mudança feita de uma versão anterior é recusada e
 * não grava nada, então duas pessoas nunca sobrescrevem uma à outra em silêncio. A mudança e o
 * evento de auditoria dela são confirmados juntos ou não acontecem. O slug, o identificador, a
 * situação, o plano e os membros não são configurações e não podem ser mudados aqui. Um pedido pelo
 * nome que a organização já tem não muda nem registra nada.
 */
public interface UpdateOrganizationSettingsUseCase
    extends UseCase<UpdateOrganizationSettingsCommand, OrganizationDetails> {}
