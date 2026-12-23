package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Display names end to end ({@code GOV-27}): the name claim of a real sign-in reaches the
 * collaboration and administrative views of the person's organization, follows the latest sign-in,
 * and never reaches another organization.
 */
@IntegrationTest
class DisplayNameHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantAccessScenario scenario;
  private TenantId team;
  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, String> subjects = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();

  DisplayNameHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /**
   * Ana (OWNER) and Bruno (MEMBER) work together; Carla is in another organization; Davi has no
   * name.
   */
  @BeforeEach
  void aTeamAndAnOutsider() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    team = scenario.organization("Equipe");
    TenantId elsewhere = scenario.organization("Outra");
    scenario.grant(team, signIn("ana", "Ana Souza"), MembershipRole.OWNER);
    scenario.grant(team, signIn("bruno", "Bruno"), MembershipRole.MEMBER);
    scenario.grant(team, signIn("davi", null), MembershipRole.MEMBER);
    scenario.grant(elsewhere, signIn("carla", "Carla"), MembershipRole.OWNER);
  }

  @Test
  void colleaguesSeeEachOthersNamesAndNothingElseAboutThePerson() {
    Map<String, JsonNode> byId = items(browsers.get("bruno").get(collaborators()));

    assertThat(byId).containsOnlyKeys(id("ana"), id("bruno"), id("davi"));
    assertThat(byId.get(id("ana")).get("displayName").asString()).isEqualTo("Ana Souza");
    assertThat(byId.get(id("bruno")).get("displayName").asString()).isEqualTo("Bruno");
    assertThat(byId.get(id("davi")).get("displayName").isNull())
        .as("no name: the client shows a neutral label")
        .isTrue();
    String body = browsers.get("bruno").get(collaborators()).body();
    assertThat(body).doesNotContain("Carla", subjects.get("ana"), TestIdentityProvider.ISSUER);
  }

  @Test
  void theAdministrativeListCarriesTheNamesToo() {
    Map<String, JsonNode> byId = items(browsers.get("ana").get(members()));

    assertThat(byId.get(id("bruno")).get("displayName").asString()).isEqualTo("Bruno");
    assertThat(byId.get(id("bruno")).get("role").asString()).isEqualTo("MEMBER");
  }

  /** The name follows the latest sign-in; a sign-in without a name clears it. */
  @Test
  void theNameFollowsTheLatestSignIn() {
    BrowserSession again = new BrowserSession(port);
    again.signIn(identityProvider, subjects.get("bruno"), "Bruno Lima");
    assertThat(
            items(browsers.get("ana").get(collaborators()))
                .get(id("bruno"))
                .get("displayName")
                .asString())
        .isEqualTo("Bruno Lima");

    new BrowserSession(port).signIn(identityProvider, subjects.get("bruno"));
    assertThat(
            items(browsers.get("ana").get(collaborators()))
                .get(id("bruno"))
                .get("displayName")
                .isNull())
        .isTrue();
  }

  private IdentityId signIn(String label, String name) {
    BrowserSession browser = new BrowserSession(port);
    String subject = label + "-" + UUID.randomUUID();
    int status =
        (name == null
                ? browser.signIn(identityProvider, subject)
                : browser.signIn(identityProvider, subject, name))
            .statusCode();
    assertThat(status).isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    browsers.put(label, browser);
    subjects.put(label, subject);
    people.put(label, identity);
    return identity;
  }

  private String id(String label) {
    return people.get(label).toString();
  }

  private String collaborators() {
    return MemberAPI.COLLABORATORS_PATH.replace("{tenantId}", team.toString());
  }

  private String members() {
    return MemberAPI.MEMBERS_PATH.replace("{tenantId}", team.toString());
  }

  private static Map<String, JsonNode> items(java.net.http.HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, JsonNode> byId = new HashMap<>();
    JSON.readTree(response.body())
        .get("items")
        .forEach(item -> byId.put(item.get("identityId").asString(), item));
    return byId;
  }
}
