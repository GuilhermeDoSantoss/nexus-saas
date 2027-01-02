package com.guilhermedosantoss.nexus.access.adapter.config;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.IdentityRegisteringOidcUserService;
import com.guilhermedosantoss.nexus.access.adapter.inbound.web.IdentityProviderLogout;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RegisterIdentityUseCase;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.client.RestClient;

/**
 * Monta a entrada pelo navegador do backend-for-frontend ({@code IAM-02}, ADR-004): o registro do
 * cliente, a troca do token e o serviço de usuário OIDC que registra a identidade.
 *
 * <p>A cadeia de filtros que usa estes beans fica na raiz de composição ({@code
 * HttpSecurityConfiguration}), com as outras, para a ordem e os padrões de todas as superfícies
 * serem revisados num lugar só.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BrowserLoginSettings.class)
class BrowserLoginConfiguration {

  /** Segmento das rotas de entrada e de callback; também faz parte do redirect URI do provedor. */
  static final String REGISTRATION_ID = "keycloak";

  /**
   * O scope dedicado do realm que só acrescenta a claim {@code name} ao ID token ({@code GOV-27},
   * ADR-015). É pedido no lugar do scope padrão {@code profile}, que também traria o nome de
   * usuário, nome e sobrenome, foto, data de nascimento e mais.
   */
  static final String DISPLAY_NAME_SCOPE = "nexus-display-name";

  /**
   * O scope dedicado do realm que só acrescenta {@code email} e {@code email_verified} ao ID token
   * ({@code GOV-30}, {@code ACC-04}). É pedido no lugar do scope padrão {@code email}, que também
   * os põe nos access tokens e na resposta de user-info. Só serve para provar que quem aceita um
   * convite é o destinatário dele.
   */
  static final String VERIFIED_EMAIL_SCOPE = "nexus-verified-email";

  /**
   * O único registro de cliente do BFF.
   *
   * <ul>
   *   <li>Authorization Code com PKCE ({@code requireProofKey}): o framework envia o challenge e o
   *       verifier mesmo sendo o cliente confidencial, então um code roubado não serve para nada.
   *   <li>Só os scopes {@code openid}, {@link #DISPLAY_NAME_SCOPE} e {@link #VERIFIED_EMAIL_SCOPE}:
   *       o nome de exibição é gravado; o endereço verificado fica na sessão, só para provar quem
   *       pode aceitar um convite, e nunca é gravado.
   *   <li>{@code issuerUri} definido: o validador do ID token recusa um cujo {@code iss} seja
   *       outro. Sem ele, o framework pula essa conferência em silêncio.
   *   <li>Nenhum endpoint de user-info: tudo o que é preciso ({@code iss}, {@code sub}, {@code
   *       name}, {@code email}, {@code email_verified}) está no ID token.
   *   <li>Redirect URI montado da URL pública configurada, nunca do {@code Host} da requisição.
   * </ul>
   */
  @Bean
  ClientRegistrationRepository clientRegistrationRepository(BrowserLoginSettings settings) {
    ClientRegistration registration =
        ClientRegistration.withRegistrationId(REGISTRATION_ID)
            .clientId(settings.clientId())
            .clientSecret(settings.clientSecret())
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri(settings.redirectUri(REGISTRATION_ID))
            .scope(OidcScopes.OPENID, DISPLAY_NAME_SCOPE, VERIFIED_EMAIL_SCOPE)
            .authorizationUri(settings.authorizationUri().toString())
            .tokenUri(settings.tokenUri().toString())
            .issuerUri(settings.issuerUri().toString())
            .userNameAttributeName(IdTokenClaimNames.SUB)
            .clientName("Nexus")
            .clientSettings(
                ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
            .build();
    return new InMemoryClientRegistrationRepository(List.of(registration));
  }

  /**
   * Troca o código de autorização em tempo limitado.
   *
   * <p>Usa os mesmos conversores e o mesmo tratador de erros do cliente padrão do framework; a
   * diferença é a fábrica de requisições. A padrão não tem limites de tempo, então um provedor que
   * aceitasse a conexão e nunca respondesse prenderia uma thread indefinidamente, e entradas lentas
   * em número suficiente esgotariam as threads do servidor (o raciocínio de {@code SEC-06},
   * aplicado ao endpoint de token).
   */
  @Bean
  OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenResponseClient(
      BrowserLoginSettings settings) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(settings.connectTimeout());
    requestFactory.setReadTimeout(settings.readTimeout());
    RestClient restClient =
        RestClient.builder()
            .requestFactory(requestFactory)
            .configureMessageConverters(converters ->
                converters
                    .disableDefaults()
                    .addCustomConverter(new FormHttpMessageConverter())
                    .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
            .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
            .build();
    RestClientAuthorizationCodeTokenResponseClient client =
        new RestClientAuthorizationCodeTokenResponseClient();
    client.setRestClient(restClient);
    return client;
  }

  /**
   * Constrói o principal de uma sessão do navegador, registrando antes a identidade. O endpoint de
   * user-info nunca é chamado: o ID token já leva o emissor e o subject.
   */
  @Bean
  OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService(
      RegisterIdentityUseCase registerIdentity) {
    OidcUserService framework = new OidcUserService();
    framework.setRetrieveUserInfo(request -> false);
    return new IdentityRegisteringOidcUserService(framework, registerIdentity);
  }

  @Bean
  IdentityProviderLogout identityProviderLogout(BrowserLoginSettings settings) {
    return IdentityProviderLogout.of(
        settings.endSessionUri(), settings.clientId(), settings.postLogoutRedirectUri());
  }
}
