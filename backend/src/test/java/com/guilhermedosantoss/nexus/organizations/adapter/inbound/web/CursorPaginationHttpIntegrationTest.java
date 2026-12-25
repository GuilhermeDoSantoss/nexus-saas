package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shared cursor pagination ({@code API-02}) as clients see it, over HTTP, on the three
 * paginated lists that use it: members, collaborators and invitations.
 *
 * <p>What it proves: pages follow the list's total order with the identifier as tie-breaker, the
 * last page has no cursor, the bounds are the published ones, an invalid cursor is a problem
 * document that echoes nothing, and a cursor neither carries authorization nor crosses lists,
 * filters or organizations. It also states, as tests, what keyset pagination does and does not
 * promise when the list changes between two requests.
 */
@IntegrationTest
class CursorPaginationHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private CreateInvitationUseCase createInvitation;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private BrowserSession ana;
  private AuthenticatedIdentity anaIdentity;
  private final List<IdentityId> membersOfA = new ArrayList<>();

  CursorPaginationHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /** Organization A with Ana (OWNER) and six more members; organization B with Ana and two. */
  @BeforeEach
  void twoOrganizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Paginação A");
    b = scenario.organization("Paginação B");
    ana = new BrowserSession(port);
    String subject = "api02-ana-" + UUID.randomUUID();
    assertThat(ana.signIn(identityProvider, subject).statusCode()).isEqualTo(302);
    IdentityId anaId =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(ana.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    anaIdentity = new AuthenticatedIdentity(anaId, TestIdentityProvider.ISSUER, subject);
    scenario.grant(a, anaId, MembershipRole.OWNER);
    scenario.grant(b, anaId, MembershipRole.OWNER);
    membersOfA.add(anaId);
    for (int index = 0; index < 6; index++) {
      membersOfA.add(member(a, MembershipRole.MEMBER));
    }
    member(b, MembershipRole.MEMBER);
    member(b, MembershipRole.VIEWER);
    membersOfA.sort(Comparator.comparing(IdentityId::toString));
  }

  // ------------------------------------------------------------------------------ the page walk

  /**
   * Scenarios 1 to 3, 7 and 18: limit 3 over seven members gives 3, 3 and 1, in identifier order,
   * each member exactly once, and the last page carries no cursor.
   */
  @Test
  void pagesFollowTheTotalOrderAndTheLastHasNoCursor() {
    List<JsonNode> pages = walk("/members?status=ACTIVE&limit=3", a);

    assertThat(pages).extracting(page -> page.get("items").size()).containsExactly(3, 3, 1);
    assertThat(pages.getLast().get("nextCursor").isNull()).isTrue();
    assertThat(identities(pages)).containsExactlyElementsOf(ids(membersOfA));
  }

  /** Scenarios 6 and 8: exactly a page is one page; without a limit the default of 50 applies. */
  @Test
  void exactlyAPageAndTheDefaultLimitGiveOneLastPage() {
    JsonNode exact = page("/members?status=ACTIVE&limit=7", a);
    JsonNode byDefault = page("/collaborators", a);

    assertThat(exact.get("items").size()).isEqualTo(7);
    assertThat(exact.get("nextCursor").isNull()).isTrue();
    assertThat(byDefault.get("items").size()).isEqualTo(7);
    assertThat(byDefault.get("nextCursor").isNull()).isTrue();
  }

  /** Scenarios 4, 5 and 9: an empty list, a single item, and the maximum limit. */
  @Test
  void anEmptyListASingleItemAndTheMaximumLimit() {
    JsonNode empty = page("/invitations?limit=100", a);
    invite(a);
    JsonNode single = page("/invitations?limit=100", a);

    assertThat(empty.get("items").size()).isZero();
    assertThat(empty.get("nextCursor").isNull()).isTrue();
    assertThat(single.get("items").size()).isEqualTo(1);
    assertThat(single.get("nextCursor").isNull()).isTrue();
  }

  /** Scenarios 10 to 12 and 28: limits outside 1 to 100 are a validation problem document. */
  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "101"})
  void aLimitOutsideTheBoundsIsAValidationProblem(String limit) {
    assertProblem(
        ana.get(path(a, "/invitations?limit=" + limit)), 400, "request.validation_failed");
  }

  /**
   * Scenario 17: invitations created in the same instant are ordered by identifier, so a walk with
   * limit 2 visits each once and in a deterministic order.
   */
  @Test
  void itemsWithTheSameSortValueAreOrderedByIdentifier() throws SQLException {
    List<UUID> issued = List.of(invite(a), invite(a), invite(a));
    sameCreationInstant(a);

    List<JsonNode> pages = walk("/invitations?limit=2", a);

    List<String> expected =
        issued.stream().map(UUID::toString).sorted(Comparator.reverseOrder()).toList();
    assertThat(pages).hasSize(2);
    assertThat(field(pages, "id")).containsExactlyElementsOf(expected);
  }

  // --------------------------------------------------------------------- what a cursor cannot do

  /**
   * Scenarios 13 to 16 and 28: invalid cursors are refused with the list's code, echoing nothing.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "not a cursor",
        "bWVtYmVyLWFjdGl2ZTo",
        "bWVtYmVyOjEyMw",
        "QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFB"
      })
  void anInvalidCursorIsAProblemThatEchoesNothing(String cursor) {
    HttpResponse<String> response =
        ana.get(path(a, "/members?status=ACTIVE&cursor=" + encode(cursor)));

    ProblemDocument problem = assertProblem(response, 400, "organization.invalid_member_cursor");
    assertThat(problem.rawBody()).doesNotContain(cursor);
  }

  /**
   * Scenarios 21 and 22: a cursor continues only its own list and filter. An invitation cursor on
   * the member list, a member cursor on the collaboration view or under another status, and a
   * collaborator cursor on invitations are all refused.
   */
  @Test
  void aCursorDoesNotCrossListsOrFilters() {
    invite(a);
    invite(a);
    String invitationCursor = cursorOf(page("/invitations?limit=1", a));
    String activeCursor = cursorOf(page("/members?status=ACTIVE&limit=2", a));
    String collaboratorCursor = cursorOf(page("/collaborators?limit=2", a));

    assertProblem(
        ana.get(path(a, "/members?status=ACTIVE&cursor=" + invitationCursor)),
        400,
        "organization.invalid_member_cursor");
    assertProblem(
        ana.get(path(a, "/members?status=REVOKED&cursor=" + activeCursor)),
        400,
        "organization.invalid_member_cursor");
    assertProblem(
        ana.get(path(a, "/collaborators?cursor=" + activeCursor)),
        400,
        "organization.invalid_member_cursor");
    assertProblem(
        ana.get(path(a, "/invitations?cursor=" + collaboratorCursor)),
        400,
        "invitation.invalid_cursor");
  }

  /**
   * Scenarios 19 and 25: a cursor taken in organization A and sent to organization B continues B's
   * own list from that position. It is a position, not an authorization: nothing of A appears.
   */
  @Test
  void aCursorFromAnotherOrganizationOnlyPositionsThisOne() {
    String cursorOfA = cursorOf(page("/members?status=ACTIVE&limit=1", a));

    JsonNode inB = page("/members?status=ACTIVE&limit=100&cursor=" + cursorOfA, b);

    Set<String> ofA = new HashSet<>(ids(membersOfA));
    ofA.remove(anaIdentity.identityId().toString());
    assertThat(identities(List.of(inB))).doesNotContainAnyElementsOf(ofA);
  }

  /**
   * Scenario 20: the next page is a new request, resolved and authorized again. A member removed
   * after reading the first page is refused on the second, whatever cursor they hold.
   */
  @Test
  void aMemberRemovedBetweenPagesCannotReadTheNext() throws SQLException {
    BrowserSession bruno = new BrowserSession(port);
    String subject = "api02-bruno-" + UUID.randomUUID();
    assertThat(bruno.signIn(identityProvider, subject).statusCode()).isEqualTo(302);
    IdentityId brunoId =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(bruno.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    scenario.grant(a, brunoId, MembershipRole.ADMIN);
    String cursor =
        JSON.readTree(bruno.get(path(a, "/members?status=ACTIVE&limit=2")).body())
            .get("nextCursor")
            .asString();

    TenantAccessScenario.revoke(a, brunoId);

    assertProblem(
        bruno.get(path(a, "/members?status=ACTIVE&limit=2&cursor=" + cursor)),
        404,
        "tenant.not_found");
  }

  // -------------------------------------------------------- changes between two requests

  /**
   * Scenarios 23 and 24, the guarantee keyset pagination gives: while the list changes, an item is
   * never shown twice, an item removed before its page is not shown, and an item added after the
   * current position appears in a later page. An item added before the position is not seen in this
   * walk; it is in the next one. There is no snapshot across requests.
   */
  @Test
  void changesBetweenPagesNeverRepeatAnItem() throws SQLException {
    JsonNode first = page("/members?status=ACTIVE&limit=3", a);
    String position = first.get("items").get(2).get("identityId").asString();
    String requester = anaIdentity.identityId().toString();
    // The member revoked is one not yet seen, and never Ana, who walks the list: identifiers are
    // random, and revoking her would end the walk with 404 (every page is authorized again), which
    // aMemberRemovedBetweenPagesCannotReadTheNext proves on its own. This scenario is about the
    // list changing under a reader who keeps her access.
    List<String> unseen =
        ids(membersOfA).stream()
            .filter(id -> id.compareTo(position) > 0)
            .filter(id -> !id.equals(requester))
            .toList();
    IdentityId removed = IdentityId.parse(unseen.getFirst());
    TenantAccessScenario.revoke(a, removed);
    IdentityId added = member(a, MembershipRole.VIEWER);

    List<JsonNode> rest = walk("/members?status=ACTIVE&limit=3&cursor=" + cursorOf(first), a);

    List<String> seen = new ArrayList<>(identities(List.of(first)));
    seen.addAll(identities(rest));
    assertThat(seen).doesNotHaveDuplicates().doesNotContain(removed.toString());
    assertThat(seen.contains(added.toString())).isEqualTo(added.toString().compareTo(position) > 0);
  }

  /** Scenario 27: the response shape of the three lists is unchanged: items and nextCursor. */
  @Test
  void theResponseShapeIsUnchanged() {
    for (String list :
        List.of("/members?status=ACTIVE&limit=1", "/collaborators", "/invitations")) {
      List<String> names = new ArrayList<>();
      page(list, a).propertyNames().forEach(names::add);
      assertThat(names).as(list).containsExactlyInAnyOrder("items", "nextCursor");
    }
  }

  // ------------------------------------------------------------------------------------ helpers

  private List<JsonNode> walk(String first, TenantId tenant) {
    List<JsonNode> pages = new ArrayList<>();
    String query = first;
    while (true) {
      JsonNode page = page(query, tenant);
      pages.add(page);
      if (page.get("nextCursor").isNull() || pages.size() > 20) {
        return pages;
      }
      String base = first.replaceAll("&cursor=[^&]*", "");
      query = base + (base.contains("?") ? "&" : "?") + "cursor=" + cursorOf(page);
    }
  }

  private JsonNode page(String query, TenantId tenant) {
    HttpResponse<String> response = ana.get(path(tenant, query));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JSON.readTree(response.body());
  }

  private static String path(TenantId tenant, String query) {
    return "/app/api/v1/organizations/" + tenant + query;
  }

  private static String cursorOf(JsonNode page) {
    return encode(page.get("nextCursor").asString());
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private static List<String> identities(List<JsonNode> pages) {
    return field(pages, "identityId");
  }

  private static List<String> field(List<JsonNode> pages, String name) {
    List<String> values = new ArrayList<>();
    for (JsonNode page : pages) {
      page.get("items").forEach(item -> values.add(item.get(name).asString()));
    }
    return values;
  }

  private static List<String> ids(List<IdentityId> identities) {
    return identities.stream().map(IdentityId::toString).sorted().toList();
  }

  private IdentityId member(TenantId tenant, MembershipRole role) {
    IdentityId identity =
        identities
            .register(
                new ExternalIdentity(
                    TestIdentityProvider.ISSUER, "api02-member-" + UUID.randomUUID()))
            .identityId();
    scenario.grant(tenant, identity, role);
    return identity;
  }

  private UUID invite(TenantId tenant) {
    return createInvitation
        .execute(
            new CreateInvitationCommand(
                resolver.resolve(anaIdentity, tenant),
                InvitationEmail.of(
                    "api02-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com"),
                MembershipRole.MEMBER))
        .invitation()
        .id();
  }

  /**
   * Gives every invitation of the organization the same creation instant, keeping the seven-day
   * validity the table requires. The transition trigger refuses any change of a pending invitation,
   * so the fixture writes with triggers off, as the superuser, in its own session.
   */
  private static void sameCreationInstant(TenantId tenant) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement replica =
            superuser.prepareStatement("set session_replication_role = replica");
        PreparedStatement update =
            superuser.prepareStatement(
                "update public.invitations set created_at = date_trunc('second', now()),"
                    + " expires_at = date_trunc('second', now()) + interval '168 hours'"
                    + " where tenant_id = ?")) {
      replica.execute();
      update.setObject(1, tenant.value());
      update.executeUpdate();
    }
  }

  private static ProblemDocument assertProblem(
      HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    return problem;
  }
}
