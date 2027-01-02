package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * Resultado de uma resolução de organização que deu certo: o contexto em que rodar e o papel que a
 * identidade tem nela.
 *
 * <p>Só é produzido pelo resolvedor de acesso à organização, depois de ele confirmar uma membership
 * ativa numa organização ativa; o {@link TenantContext} dentro dele não pode ser construído em
 * outro lugar (uma regra de arquitetura cobra isso). O papel é o gravado nessa membership no
 * momento da resolução.
 *
 * <p>É um valor de uma requisição. Nunca é guardado na sessão, num cache nem num campo estático, e
 * a requisição seguinte resolve de novo, então uma membership revogada ou um papel alterado vale já
 * nela.
 *
 * <p>O que ele não prova: que a operação é permitida. O caso de uso pergunta à matriz de permissões
 * ({@code ACC-01}) se {@link #role()} pode fazê-la, e o Row-Level Security ainda limita todo
 * comando a {@link TenantContext#tenantId()}.
 *
 * @param context organização e identidade a ligar à transação de tenant
 * @param role papel da identidade nessa organização
 */
public record TenantAccess(TenantContext context, TenantRole role) {

  /**
   * Recusa um resultado incompleto.
   *
   * @throws NullPointerException se algum componente for nulo
   */
  public TenantAccess {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(role, "role");
  }
}
