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
 * O realm versionado do Keycloak concede a cada cliente o mínimo de que ele precisa ({@code
 * IAM-01}).
 *
 * <p>O arquivo do realm é importado como está escrito em todo início do ambiente local, então um
 * cliente ampliado (um fluxo de senha, uma conta de serviço no cliente do navegador, um scope
 * padrão que ponha papéis ou o endereço de quem chama em todo token) chegaria a toda pessoa que
 * desenvolve e a todo teste de fumaça sem ninguém decidir isso. Estas conferências transformam cada
 * mudança dessas num build reprovado. As mesmas regras são provadas contra o Keycloak real pelo
 * teste de fumaça; este permite revisá-las sem iniciá-lo.
 *
 * <p>Os nomes dos scopes são comparados com {@link IntegrationScope}, então o provedor de
 * identidade e o resource server nunca podem discordar de como uma capacidade se chama.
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
   * Declarar os client scopes substitui o conjunto embutido do Keycloak (profile, email, roles, web
   * origins, acr...). Só existem o scope do subject, os do login do navegador para o nome de
   * exibição ({@code GOV-27}) e para o e-mail verificado ({@code GOV-30}) e as capacidades de
   * integração, então nenhum token deste realm leva, por padrão, papéis, e-mail ou dados de rede.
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
   * As capacidades de integração aparecem na claim scope do token; o scope do subject, não. O do
   * nome de exibição é conferido à parte, abaixo.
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
   * O scope do nome de exibição ({@code GOV-27}, ADR-015) acrescenta exatamente uma claim, {@code
   * name}, ao ID token do login do navegador, e nada aos access tokens nem ao endpoint de dados do
   * usuário. Não é o scope padrão {@code profile}, que traria também o nome de usuário, nome e
   * sobrenome, foto, data de nascimento e mais.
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
   * O scope do e-mail verificado ({@code GOV-30}, {@code ACC-04}) acrescenta exatamente duas
   * claims, {@code email} e {@code email_verified}, só ao ID token, nunca aos access tokens, aos
   * dados do usuário ou à introspecção, e só o cliente do navegador pode pedi-lo.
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

  /**
   * Só endereços exatos: um curinga deixaria um código ou uma saída voltar a qualquer lugar que ele
   * alcance.
   */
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
   * As capacidades são scopes opcionais: um token só leva uma se o cliente a pediu, e o provedor
   * recusa um scope que não foi atribuído ({@code invalid_scope}).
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

  /** O resource server só aceita tokens para esta audiência; nenhuma outra é acrescentada. */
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
   * Sem isto, todo papel de realm da conta de serviço (e da pessoa, no cliente do navegador) é
   * copiado para o token.
   */
  @Test
  void noClientCopiesEveryRoleIntoItsTokens() {
    for (JsonNode client : realm.get("clients")) {
      assertThat(client.get("fullScopeAllowed").booleanValue())
          .as(client.get("clientId").stringValue())
          .isFalse();
    }
  }

  /**
   * Uma capacidade num cliente pelo qual pessoas entram deixaria um token de usuário chegar à API.
   */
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

  /** Segredos e senhas são injetados do ambiente local na importação, nunca versionados. */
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
