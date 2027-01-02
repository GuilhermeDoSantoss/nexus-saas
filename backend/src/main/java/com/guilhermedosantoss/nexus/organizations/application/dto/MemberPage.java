package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma página da lista administrativa de membros ({@code ACC-02}).
 *
 * <p>Os nomes de exibição ({@code GOV-27}) vêm para os membros ativos que têm um; um membro
 * removido não tem nome aqui, porque a leitura restrita só responde sobre membros ativos da
 * organização.
 *
 * @param members os membros desta página, na ordem da identidade
 * @param displayNames os nomes de exibição dos que estão ativos e têm um
 * @param continueAfter onde a próxima página começa, ou vazio quando esta é a última
 */
public record MemberPage(
    List<MemberSummary> members,
    Map<IdentityId, String> displayNames,
    Optional<IdentityId> continueAfter) {

  /** Congela a lista e os nomes. */
  public MemberPage {
    members = List.copyOf(Objects.requireNonNull(members, "members"));
    displayNames = Map.copyOf(Objects.requireNonNull(displayNames, "displayNames"));
    Objects.requireNonNull(continueAfter, "continueAfter");
  }

  /** O nome de exibição de {@code member}, se houver. */
  public Optional<String> displayNameOf(IdentityId member) {
    return Optional.ofNullable(displayNames.get(member));
  }
}
