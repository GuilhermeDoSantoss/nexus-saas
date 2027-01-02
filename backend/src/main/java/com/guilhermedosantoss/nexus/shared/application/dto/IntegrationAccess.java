package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Sobre o que uma requisição de integração resolvida pode agir ({@code IAM-05}): a organização da
 * rota, confirmada contra o vínculo ativo do service principal, e o próprio principal.
 *
 * <p>Não há papel nem pessoa. O que o principal pode fazer é decidido pelo scope que a cadeia de
 * segurança já exigiu para a operação; este valor só diz em qual organização. Ele não é um {@link
 * TenantAccess}, de propósito: nada escrito para pessoas (matriz de permissões, administração de
 * membros, auditoria de um autor) o aceita, então uma máquina não pode virar OWNER nem ADMIN.
 *
 * @param tenantId a organização da rota, vinculada ao principal
 * @param principal o service principal do token validado
 */
public record IntegrationAccess(TenantId tenantId, ServicePrincipal principal) {

  public IntegrationAccess {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(principal, "principal");
  }
}
