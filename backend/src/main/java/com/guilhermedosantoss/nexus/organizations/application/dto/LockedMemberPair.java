package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * Os papéis que duas memberships têm agora, ambas travadas contra mudança até o fim da transação
 * atual. Uma membership revogada, ou inexistente, é vazia.
 *
 * @param caller o papel da identidade do contexto da consulta
 * @param other o papel da outra identidade
 */
public record LockedMemberPair(Optional<TenantRole> caller, Optional<TenantRole> other) {

  public LockedMemberPair {
    Objects.requireNonNull(caller, "caller");
    Objects.requireNonNull(other, "other");
  }
}
