package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.port.DisplayNameDirectory;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Os {@link MemberDisplayNames} para outros módulos, sobre o mesmo diretório restrito que as listas
 * de membros e de colaboradores usam ({@code GOV-27}): uma chamada para o lote inteiro, que só
 * responde sobre membros ativos da organização da transação, e nunca um e-mail. As repetições são
 * retiradas antes da consulta, então uma página em que uma pessoa fez vinte coisas pergunta por ela
 * uma vez.
 */
public final class CurrentMemberDisplayNames implements MemberDisplayNames {

  private final DisplayNameDirectory directory;

  public CurrentMemberDisplayNames(DisplayNameDirectory directory) {
    this.directory = Objects.requireNonNull(directory, "directory");
  }

  @Override
  public Map<IdentityId, String> currentNamesOf(
      TenantId tenantId, Collection<IdentityId> identities) {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(identities, "identities");
    return directory.namesOf(tenantId, Set.copyOf(identities));
  }
}
