package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.OwnerContinuity;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * As memberships de que uma mudança da administração de membros depende, travadas pela transação
 * atual ({@code ACC-02}). Todo valor é o estado confirmado no momento em que o lock foi obtido, e
 * continua verdadeiro até a transação terminar.
 *
 * @param actor a membership de quem age, se houver; ausente ou revogada significa que a pessoa
 *     perdeu o acesso à organização enquanto a requisição estava a caminho
 * @param target a membership sobre a qual se age, se houver
 * @param activeOwners as identidades com uma membership ativa de OWNER
 */
public record LockedMemberships(
    Optional<Membership> actor, Optional<Membership> target, Set<IdentityId> activeOwners) {

  /** Recusa um resultado incompleto e congela o conjunto. */
  public LockedMemberships {
    Objects.requireNonNull(actor, "actor");
    Objects.requireNonNull(target, "target");
    activeOwners = Set.copyOf(Objects.requireNonNull(activeOwners, "activeOwners"));
  }

  /** A regra do último OWNER sobre os OWNERs travados. */
  public OwnerContinuity ownerContinuity() {
    return OwnerContinuity.of(activeOwners);
  }
}
