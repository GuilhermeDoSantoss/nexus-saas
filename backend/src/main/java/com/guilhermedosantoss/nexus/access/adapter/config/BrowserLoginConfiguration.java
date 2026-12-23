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
 * Wires the browser login of the backend-for-frontend ({@code IAM-02}, ADR-004): the client
 * registration, the token exchange and the OIDC user service that registers the identity.
 *
 * <p>The filter chain that uses these beans is in the composition root ({@code
 * HttpSecurityConfiguration}), with the other chains, so the order and the matchers of every
 * surface are reviewed in one place.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BrowserLoginSettings.class)
class BrowserLoginConfiguration {

  /** Path segment of the login and callback routes; also part of the provider's redirect URI. */
  static final String REGISTRATION_ID = "keycloak";

  /**
   * The realm's dedicated scope that adds only the {@code name} claim to the ID token ({@code
   * GOV-27}, ADR-015). Requested instead of the standard {@code profile} scope, which would also
   * bring the username, given and family names, picture, birthdate and more.
   */
  static final String DISPLAY_NAME_SCOPE = "nexus-display-name";

  /**
   * The realm's dedicated scope that adds only {@code email} and {@code email_verified} to the ID
   * token ({@code GOV-30}, {@code ACC-04}). Requested instead of the standard {@code email} scope,
   * which also puts them in access tokens and the user-info response. Used only to prove that the
   * person accepting an invitation is its recipient.
   */
  static final String VERIFIED_EMAIL_SCOPE = "nexus-verified-email";

  /**
   * The single client registration of the BFF.
   *
   * <ul>
   *   <li>Authorization Code with PKCE ({@code requireProofKey}): the framework sends the challenge
   *       and the verifier even though the client is confidential, so a stolen code is useless.
   *   <li>Scopes {@code openid}, {@link #DISPLAY_NAME_SCOPE} and {@link #VERIFIED_EMAIL_SCOPE}
   *       only: the display name is stored; the verified address is kept in the session, only to
   *       prove who may accept an invitation, and never stored.
   *   <li>{@code issuerUri} set: the ID token validator rejects a token whose {@code iss} differs.
   *       Without it the framework silently skips that check.
   *   <li>No user-info endpoint: everything needed ({@code iss}, {@code sub}, {@code name}, {@code
   *       email}, {@code email_verified}) is in the ID token.
   *   <li>Redirect URI from the configured public base URL, never from the request's {@code Host}.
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
   * Exchanges the authorization code within bounded time.
   *
   * <p>Same converters and error handler as the framework's default client; the difference is the
   * request factory. The default one has no timeouts, so a provider that accepts the connection and
   * never answers would hold a request thread indefinitely, and enough slow logins would exhaust
   * the server's threads (the reasoning of {@code SEC-06}, applied to the token endpoint).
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
   * Builds the principal of a browser session, registering the identity first. The user-info
   * endpoint is never called: the ID token already carries the issuer and the subject.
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
