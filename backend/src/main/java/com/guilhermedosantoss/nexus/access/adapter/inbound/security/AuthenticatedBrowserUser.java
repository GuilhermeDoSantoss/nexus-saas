package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.io.Serial;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * O principal de uma sessão do navegador: o usuário OpenID Connect validado mais a identidade da
 * plataforma com que ele foi registrado na entrada ({@code IAM-02}, {@code IAM-04}).
 *
 * <p>Existe para que uma sessão só possa ser estabelecida com uma identidade: uma instância é
 * criada depois de {@code RegisterIdentityUseCase} retornar, nunca antes, e nada mais na aplicação
 * constrói uma. O código que precisa saber quem entrou lê {@link #identityId()}, nunca as claims do
 * token.
 *
 * <p>O nome de exibição fica ao lado da identidade pela mesma razão: é o valor já limpo que a
 * plataforma registrou nesta entrada ({@code GOV-27}), então a sessão mostra à pessoa o nome que os
 * colegas veem, e nada lê de novo a claim {@code name} original. É texto para mostrar e nunca
 * participa de uma decisão.
 *
 * <p>Vive só na sessão do servidor; nunca é serializado numa resposta. O {@link #toString()} omite
 * os dados porque a versão do framework imprime todas as claims do ID token, inclusive o subject.
 */
public final class AuthenticatedBrowserUser extends DefaultOidcUser {

  // Mudou junto com a forma serializada (o nome de exibição foi acrescentado). As sessões ficam em
  // memória e não sobrevivem a um reinício, então nenhuma sessão escrita na forma anterior chega a
  // ser lida.
  @Serial private static final long serialVersionUID = 2L;

  // O valor bruto, para o principal continuar serializável como o tipo do framework que ele
  // estende.
  private final UUID identityId;
  private final boolean firstAccess;
  // Nulo quando o provedor não enviou um nome utilizável; é uma String simples porque Optional não
  // é serializável.
  private final String displayName;

  AuthenticatedBrowserUser(
      OidcUser user, IdentityId identityId, boolean firstAccess, Optional<String> displayName) {
    super(user.getAuthorities(), user.getIdToken(), user.getUserInfo());
    this.identityId = Objects.requireNonNull(identityId, "identityId").value();
    this.firstAccess = firstAccess;
    this.displayName = Objects.requireNonNull(displayName, "displayName").orElse(null);
  }

  /** A identidade da plataforma da pessoa que entrou. */
  public IdentityId identityId() {
    return new IdentityId(identityId);
  }

  /** Verdadeiro quando esta entrada registrou a identidade; falso em toda entrada posterior. */
  public boolean firstAccess() {
    return firstAccess;
  }

  /**
   * O nome registrado para a pessoa nesta entrada, já limpo; vazio quando não há. É fixo pela vida
   * da sessão: um nome alterado no provedor aparece na entrada seguinte.
   */
  public Optional<String> displayName() {
    return Optional.ofNullable(displayName);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof AuthenticatedBrowserUser that
        && super.equals(that)
        && identityId.equals(that.identityId)
        && firstAccess == that.firstAccess
        && Objects.equals(displayName, that.displayName);
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), identityId, firstAccess, displayName);
  }

  @Override
  public String toString() {
    return "AuthenticatedBrowserUser[identityId=" + identityId + ", claims=<redacted>]";
  }
}
