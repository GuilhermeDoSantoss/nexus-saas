package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The versioned Keycloak realm grants each client the least it needs ({@code IAM-01}).
 *
 * <p>The realm file is imported as written on every start of the local environment, so a widened
 * client (a password grant, a service account on the browser client, a default scope that puts
 * roles or the caller's address in every token) would reach every developer and every smoke test
 * without anyone deciding it. These checks turn each such change into a failed build. The same
 * rules are proven against the real Keycloak by the smoke test; this test makes them reviewable
 * without starting it.
 *
 * <p>The scope names are compared with {@link IntegrationScope}, so the identity provider and the
 * resource server can never disagree on what a capability is called.
 */
class KeycloakRealmConfigurationTest {

  private static final String REALM_FILE = "infra/keycloak/realm/nexus-realm.json";
  private static final String BFF = "nexus-bff";
  private static final String DISPLAY_NAME = "nexus-display-name";
  private static final String VERIFIED_EMAIL = "nexus-verified-email";
  private static final String INTEGRATION = "nexus-integration-sample";
  private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{[A-Z0-9_]+}");

  private static JsonNode realm;

  @BeforeAll
  static void readRealm() {
    realm = JsonMapper.builder().build().readTree(RepositoryFiles.read(REALM_FILE));
  }

  /**
   * Declaring the client scopes replaces Keycloak's built-in set (profile, email, roles, web
   * origins, acr...). Only the subject scope, the display name scope of the browser login ({@code
   * GOV-27}) and the integration capabilities exist, so no token of this realm can carry roles,
   * e-mail or network data by default.
   */
  @Test
  void theRealmDeclaresOnlyTheSubjectScopeAndTheIntegrationCapabilities() {
    List<String> expected = new ArrayList<>(List.of("basic", DISPLAY_NAME, VERIFIED_EMAIL));
    Arrays.stream(IntegrationScope.values()).map(IntegrationScope::value).forEach(expected::add);

    assertThat(names(realm.get("clientScopes"))).containsExactlyInAnyOrderElementsOf(expected);
    assertThat(strings(realm.get("defaultDefaultClientScopes"))).containsExactly("basic");
    assertThat(strings(realm.get("defaultOptionalClientScopes"))).isEmpty();
  }

  @Test
  void noWriteOrAdministrativeCapabilityIsDeclared() {
    assertThat(names(realm.get("clientScopes")))
        .noneMatch(name -> name.contains("write") || name.contains("admin"));
  }

  /**
   * The integration capabilities appear in the token's scope claim; the subject scope does not. The
   * display name scope is checked on its own below.
   */
  @Test
  void capabilityScopesAreIssuedInTheScopeClaim() {
    for (JsonNode scope : realm.get("clientScopes")) {
      String included = scope.get("attributes").get("include.in.token.scope").stringValue();
      boolean capability =
          !"basic".equals(scope.get("name").stringValue())
              && !DISPLAY_NAME.equals(scope.get("name").stringValue())
              && !VERIFIED_EMAIL.equals(scope.get("name").stringValue());
      assertThat(included)
          .as(scope.get("name").stringValue())
          .isEqualTo(String.valueOf(capability));
    }
  }

  @Test
  void theBrowserClientUsesTheAuthorizationCodeFlowWithPkceOnly() {
    JsonNode bff = client(BFF);

    assertThat(bff.get("publicClient").booleanValue()).isFalse();
    assertThat(bff.get("standardFlowEnabled").booleanValue()).isTrue();
    assertThat(bff.get("implicitFlowEnabled").booleanValue()).isFalse();
    assertThat(bff.get("directAccessGrantsEnabled").booleanValue()).isFalse();
    assertThat(bff.get("serviceAccountsEnabled").booleanValue()).isFalse();
    assertThat(bff.get("attributes").get("pkce.code.challenge.method").stringValue())
        .isEqualTo("S256");
    assertThat(strings(bff.get("optionalClientScopes")))
        .containsExactly(DISPLAY_NAME, VERIFIED_EMAIL);
  }

  /**
   * The display name scope ({@code GOV-27}, ADR-015) adds exactly one claim, {@code name}, to the
   * ID token of the browser login, and nothing to access tokens or the user-info endpoint. It is
   * not the standard {@code profile} scope, which would also bring the username, given and family
   * names, picture, birthdate and more.
   */
  @Test
  void theDisplayNameScopeAddsOnlyTheNameClaimToTheIdToken() {
    JsonNode scope = null;
    for (JsonNode candidate : realm.get("clientScopes")) {
      if (DISPLAY_NAME.equals(candidate.get("name").stringValue())) {
        scope = candidate;
      }
    }
    assertThat(scope).isNotNull();
    assertThat(scope.get("protocolMappers")).hasSize(1);
    JsonNode mapper = scope.get("protocolMappers").get(0);
    assertThat(mapper.get("protocolMapper").stringValue()).isEqualTo("oidc-full-name-mapper");
    assertThat(mapper.get("config").get("id.token.claim").stringValue()).isEqualTo("true");
    assertThat(mapper.get("config").get("access.token.claim").stringValue()).isEqualTo("false");
    assertThat(mapper.get("config").get("userinfo.token.claim").stringValue()).isEqualTo("false");
    for (JsonNode client : realm.get("clients")) {
      List<String> assigned = new ArrayList<>(strings(client.get("defaultClientScopes")));
      assigned.addAll(strings(client.get("optionalClientScopes")));
      assertThat(assigned.contains(DISPLAY_NAME))
          .as(client.get("clientId").stringValue())
          .isEqualTo(BFF.equals(client.get("clientId").stringValue()));
    }
  }

  /**
   * The verified e-mail scope ({@code GOV-30}, {@code ACC-04}) adds exactly two claims, {@code
   * email} and {@code email_verified}, to the ID token only, never to access tokens, user-info or
   * introspection, and only the browser client may request it.
   */
  @Test
  void theVerifiedEmailScopeAddsOnlyTheAddressAndItsVerificationToTheIdToken() {
    JsonNode scope = null;
    for (JsonNode candidate : realm.get("clientScopes")) {
      if (VERIFIED_EMAIL.equals(candidate.get("name").stringValue())) {
        scope = candidate;
      }
    }
    assertThat(scope).isNotNull();
    List<String> claims = new ArrayList<>();
    for (JsonNode mapper : scope.get("protocolMappers")) {
      JsonNode config = mapper.get("config");
      claims.add(config.get("claim.name").stringValue());
      assertThat(config.get("id.token.claim").stringValue()).isEqualTo("true");
      assertThat(config.get("access.token.claim").stringValue()).isEqualTo("false");
      assertThat(config.get("userinfo.token.claim").stringValue()).isEqualTo("false");
      assertThat(config.get("introspection.token.claim").stringValue()).isEqualTo("false");
    }
    assertThat(claims).containsExactlyInAnyOrder("email", "email_verified");
    for (JsonNode client : realm.get("clients")) {
      List<String> assigned = new ArrayList<>(strings(client.get("defaultClientScopes")));
      assigned.addAll(strings(client.get("optionalClientScopes")));
      assertThat(assigned.contains(VERIFIED_EMAIL))
          .as(client.get("clientId").stringValue())
          .isEqualTo(BFF.equals(client.get("clientId").stringValue()));
    }
  }

  /** Exact addresses only: a wildcard would let a code or a logout return anywhere it matches. */
  @Test
  void theBrowserClientRedirectsOnlyToExactRegisteredAddresses() {
    JsonNode bff = client(BFF);

    assertThat(strings(bff.get("redirectUris")))
        .containsExactly("http://localhost:8080/login/oauth2/code/keycloak");
    assertThat(bff.get("attributes").get("post.logout.redirect.uris").stringValue())
        .isEqualTo("http://localhost:8080/");
    assertThat(strings(bff.get("webOrigins"))).isEmpty();
  }

  @Test
  void theIntegrationClientUsesClientCredentialsOnly() {
    JsonNode integration = client(INTEGRATION);

    assertThat(integration.get("publicClient").booleanValue()).isFalse();
    assertThat(integration.get("serviceAccountsEnabled").booleanValue()).isTrue();
    assertThat(integration.get("standardFlowEnabled").booleanValue()).isFalse();
    assertThat(integration.get("implicitFlowEnabled").booleanValue()).isFalse();
    assertThat(integration.get("directAccessGrantsEnabled").booleanValue()).isFalse();
  }

  /**
   * Capabilities are optional scopes: a token carries one only if the client asked for it, and the
   * provider refuses a scope that is not assigned ({@code invalid_scope}).
   */
  @Test
  void theIntegrationClientMayRequestTheReadCapabilitiesAndNothingElse() {
    JsonNode integration = client(INTEGRATION);

    assertThat(strings(integration.get("defaultClientScopes"))).containsExactly("basic");
    assertThat(strings(integration.get("optionalClientScopes")))
        .containsExactlyInAnyOrder(
            Arrays.stream(IntegrationScope.values())
                .map(IntegrationScope::value)
                .toArray(String[]::new));
  }

  /** The resource server accepts only tokens for this audience; nothing else is mapped in. */
  @Test
  void theIntegrationClientTokensCarryTheApiAudience() {
    JsonNode mappers = client(INTEGRATION).get("protocolMappers");

    assertThat(mappers).hasSize(1);
    JsonNode audience = mappers.get(0);
    assertThat(audience.get("protocolMapper").stringValue()).isEqualTo("oidc-audience-mapper");
    assertThat(audience.get("config").get("included.custom.audience").stringValue())
        .isEqualTo("nexus-api");
    assertThat(audience.get("config").get("id.token.claim").stringValue()).isEqualTo("false");
  }

  /**
   * Without this, every realm role of the service account (and of the user, on the browser client)
   * is copied into the token.
   */
  @Test
  void noClientCopiesEveryRoleIntoItsTokens() {
    for (JsonNode client : realm.get("clients")) {
      assertThat(client.get("fullScopeAllowed").booleanValue())
          .as(client.get("clientId").stringValue())
          .isFalse();
    }
  }

  /** A capability on a client that signs people in would let a user token reach the API. */
  @Test
  void onlyServiceAccountClientsCanRequestIntegrationCapabilities() {
    Set<String> capabilities = new TreeSet<>(names(realm.get("clientScopes")));
    capabilities.remove("basic");
    capabilities.remove(DISPLAY_NAME);
    capabilities.remove(VERIFIED_EMAIL);
    for (JsonNode client : realm.get("clients")) {
      List<String> assigned = new ArrayList<>(strings(client.get("defaultClientScopes")));
      assigned.addAll(strings(client.get("optionalClientScopes")));
      if (assigned.stream().anyMatch(capabilities::contains)) {
        assertThat(client.get("serviceAccountsEnabled").booleanValue()).isTrue();
        assertThat(client.get("standardFlowEnabled").booleanValue()).isFalse();
      }
    }
  }

  /**
   * Secrets and passwords are injected from the local environment at import time, never versioned.
   */
  @Test
  void everyCredentialIsAPlaceholder() {
    for (JsonNode client : realm.get("clients")) {
      assertThat(client.get("secret").stringValue())
          .as(client.get("clientId").stringValue())
          .matches(PLACEHOLDER);
    }
    for (JsonNode user : realm.get("users")) {
      for (JsonNode credential : user.get("credentials")) {
        assertThat(credential.get("value").stringValue()).matches(PLACEHOLDER);
      }
    }
  }

  @Test
  void theRealmOffersNoSelfServiceAndShortLivedAccessTokens() {
    assertThat(realm.get("registrationAllowed").booleanValue()).isFalse();
    assertThat(realm.get("resetPasswordAllowed").booleanValue()).isFalse();
    assertThat(realm.get("bruteForceProtected").booleanValue()).isTrue();
    assertThat(realm.get("accessTokenLifespan").intValue()).isLessThanOrEqualTo(300);
  }

  private static JsonNode client(String clientId) {
    for (JsonNode client : realm.get("clients")) {
      if (clientId.equals(client.get("clientId").stringValue())) {
        return client;
      }
    }
    throw new AssertionError("No client " + clientId + " in " + REALM_FILE);
  }

  private static List<String> names(JsonNode scopes) {
    List<String> names = new ArrayList<>();
    scopes.forEach(scope -> names.add(scope.get("name").stringValue()));
    return names;
  }

  private static List<String> strings(JsonNode array) {
    List<String> values = new ArrayList<>();
    if (array != null) {
      array.forEach(value -> values.add(value.stringValue()));
    }
    return values;
  }
}
