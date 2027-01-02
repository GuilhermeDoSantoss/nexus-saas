package com.guilhermedosantoss.nexus.organizations.domain.membership;

/**
 * O papel que uma pessoa tem em uma organização (Blueprint, matriz de controle de acesso).
 *
 * <p>O papel é um fato da membership, limitado à organização dela: OWNER de uma organização e
 * VIEWER de outra são duas memberships independentes da mesma identidade. O que cada papel pode
 * fazer é decidido pela matriz de permissões do módulo {@code access} ({@code ACC-01}), nunca por
 * código que compare papéis aqui; a ordem das constantes não quer dizer nada.
 *
 * <p>É gravado como o nome da constante, conferido pela constraint {@code memberships_role_valid}.
 * Acrescentar um papel é uma decisão de produto que muda a matriz de permissões, a constraint e
 * este tipo na mesma alteração.
 */
public enum MembershipRole {
  OWNER,
  ADMIN,
  MANAGER,
  MEMBER,
  VIEWER;

  /**
   * Lê um papel nomeado de fora do sistema, como o papel pedido para um membro ({@code ACC-02}). Só
   * os nomes exatos das constantes são aceitos; a conversão é explícita, para a renomeação de uma
   * constante nunca mudar o que um cliente pode pedir.
   *
   * @throws InvalidMembershipRoleException se {@code name} é nulo ou não nomeia papel nenhum
   */
  public static MembershipRole parse(String name) {
    if (name == null) {
      throw new InvalidMembershipRoleException();
    }
    return switch (name) {
      case "OWNER" -> OWNER;
      case "ADMIN" -> ADMIN;
      case "MANAGER" -> MANAGER;
      case "MEMBER" -> MEMBER;
      case "VIEWER" -> VIEWER;
      default -> throw new InvalidMembershipRoleException();
    };
  }
}
