package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RegisterIdentityUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.UntrustedIdentityIssuerException;
import java.util.Objects;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Transforma uma entrada OpenID Connect validada num principal com identidade na plataforma ({@code
 * IAM-02} chamando {@code IAM-04}).
 *
 * <p>Roda dentro do callback da entrada, depois de o Spring Security trocar o código (com o
 * verifier do PKCE) e validar o ID token: assinatura, emissor, audiência, vencimento e nonce. Só
 * então {@code iss} e {@code sub} são confiáveis, e só esses dois valores, lidos desse token,
 * chegam a {@link RegisterIdentityUseCase} como identificação.
 *
 * <p>A ordem importa e é a razão desta classe: a identidade é registrada <em>antes</em> de o
 * principal existir. Se o registro falhar, este método lança, o framework não guarda autenticação
 * nenhuma, e o navegador fica sem sessão autenticada. Não há estado em que uma sessão esteja
 * autenticada sem uma identidade.
 *
 * <p>Falhas:
 *
 * <ul>
 *   <li>emissor não confiável, ou valores que nenhum provedor em conformidade enviaria: a entrada é
 *       recusada como falha de autenticação ({@code invalid_identity});
 *   <li>qualquer outra coisa (banco indisponível, defeito): segue sem mudança, então o tratamento
 *       de erros responde 503 ou 500 como em qualquer requisição, e ainda assim nenhuma sessão é
 *       autenticada.
 * </ul>
 *
 * <p>O que nunca faz: conceder organização, membership, papel ou plano. O principal não leva
 * autoridade nenhuma além de ter entrado.
 *
 * <p>A claim {@code name} do mesmo token validado vai junto, como nome de exibição ({@code
 * GOV-27}): é mostrada aos colegas e nunca usada para decidir nada. O principal guarda o nome como
 * o caso de uso o registrou, limpo, e não a claim como chegou.
 */
public final class IdentityRegisteringOidcUserService
    implements OAuth2UserService<OidcUserRequest, OidcUser> {

  /**
   * Código de erro de uma identidade recusada; é registrado pelo framework e nunca mostrado ao
   * navegador.
   */
  static final String INVALID_IDENTITY = "invalid_identity";

  private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;
  private final RegisterIdentityUseCase registerIdentity;

  /**
   * @param delegate monta o usuário OIDC a partir do ID token validado (o serviço do framework)
   * @param registerIdentity registra ou encontra a identidade do principal
   */
  public IdentityRegisteringOidcUserService(
      OAuth2UserService<OidcUserRequest, OidcUser> delegate,
      RegisterIdentityUseCase registerIdentity) {
    this.delegate = Objects.requireNonNull(delegate, "delegate");
    this.registerIdentity = Objects.requireNonNull(registerIdentity, "registerIdentity");
  }

  @Override
  public OidcUser loadUser(OidcUserRequest request) {
    OidcUser user = delegate.loadUser(request);
    OidcIdToken idToken = user.getIdToken();
    RegisteredIdentity identity;
    try {
      identity =
          registerIdentity.execute(
              new RegisterIdentityInput(
                  idToken.getIssuer().toString(), idToken.getSubject(), idToken.getFullName()));
    } catch (UntrustedIdentityIssuerException | IllegalArgumentException refused) {
      throw new OAuth2AuthenticationException(
          new OAuth2Error(INVALID_IDENTITY, "The identity could not be registered.", null),
          refused);
    }
    return new AuthenticatedBrowserUser(
        user, identity.identityId(), identity.firstAccess(), identity.displayName());
  }
}
