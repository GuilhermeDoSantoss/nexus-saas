package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma página da visão de colaboração ({@code ACC-02}, {@code GOV-25} A): as pessoas com membership
 * ativa, só pelo identificador público.
 *
 * <p>É um tipo separado de {@link MemberPage}, de propósito: a visão de colaboração é o que um
 * MEMBER recebe, e ela não pode ganhar papel, situação ou datas por reaproveitar o tipo
 * administrativo. Cada pessoa vem com o nome de exibição que a decisão menciona ({@code GOV-27}),
 * quando o provedor de identidade deu um.
 *
 * @param collaborators os membros ativos desta página, na ordem da identidade
 * @param displayNames os nomes de exibição dos que têm um
 * @param continueAfter onde a próxima página começa, ou vazio quando esta é a última
 */
public record CollaboratorPage(
    List<IdentityId> collaborators,
    Map<IdentityId, String> displayNames,
    Optional<IdentityId> continueAfter) {

  /** Congela a lista e os nomes. */
  public CollaboratorPage {
    collaborators = List.copyOf(Objects.requireNonNull(collaborators, "collaborators"));
    displayNames = Map.copyOf(Objects.requireNonNull(displayNames, "displayNames"));
    Objects.requireNonNull(continueAfter, "continueAfter");
  }

  /** O nome de exibição de {@code collaborator}, se houver. */
  public Optional<String> displayNameOf(IdentityId collaborator) {
    return Optional.ofNullable(displayNames.get(collaborator));
  }
}
