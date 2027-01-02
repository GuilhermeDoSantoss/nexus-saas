package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;

/**
 * Resultado do registro de uma identidade.
 *
 * @param identityId o identificador do principal na plataforma; o mesmo em toda chamada com o mesmo
 *     emissor e subject, seja qual for a ordem ou a concorrência delas
 * @param firstAccess verdadeiro em exatamente uma chamada por identidade: aquela cuja linha foi
 *     inserida. Permite a quem chama registrar o primeiro acesso (auditoria, métrica de produto)
 *     sem ler mais nada; nunca muda o que a identidade pode fazer
 * @param displayName o nome registrado para a pessoa nesta entrada, exatamente como os colegas o
 *     veem ({@code GOV-27}): a claim {@code name} do provedor depois da limpeza. Vazio quando o
 *     provedor não enviou nada utilizável. É só para mostrar: nunca é identificador nem entra numa
 *     decisão
 */
public record RegisteredIdentity(
    IdentityId identityId, boolean firstAccess, Optional<String> displayName) {

  public RegisteredIdentity {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(displayName, "displayName");
  }

  /**
   * Uma identidade como o registro a encontra: o banco só responde pelo identificador, e o nome da
   * entrada é acrescentado pelo caso de uso depois de gravado.
   */
  public RegisteredIdentity(IdentityId identityId, boolean firstAccess) {
    this(identityId, firstAccess, Optional.empty());
  }

  /**
   * A mesma identidade com o nome registrado nesta entrada.
   *
   * @param recordedName o nome limpo que foi gravado, ou vazio quando se gravou a falta dele
   */
  public RegisteredIdentity named(Optional<String> recordedName) {
    return new RegisteredIdentity(identityId, firstAccess, recordedName);
  }
}
