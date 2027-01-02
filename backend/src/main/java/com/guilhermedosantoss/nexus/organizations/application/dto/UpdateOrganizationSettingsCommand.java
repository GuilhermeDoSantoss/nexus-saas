package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Objects;

/**
 * Muda as configurações da organização para a qual o acesso foi resolvido: o nome de exibição, a
 * única que há ({@code ORG-03}, FR-ORG-06).
 *
 * @param access o acesso já resolvido de quem chama; a organização é a dele, nunca um parâmetro
 * @param name o nome pedido, como recebido; validado e normalizado pelo domínio
 * @param condition a precondição enviada com a mudança, avaliada pelo caso de uso depois das
 *     conferências normais; a mudança só vale se a versão atual for uma que ela aceita
 */
public record UpdateOrganizationSettingsCommand(
    TenantAccess access, String name, VersionCondition condition) {

  /** Recusa um comando incompleto. */
  public UpdateOrganizationSettingsCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(condition, "condition");
  }
}
