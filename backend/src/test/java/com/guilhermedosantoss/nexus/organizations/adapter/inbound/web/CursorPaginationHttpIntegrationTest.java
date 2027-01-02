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
 * A paginação compartilhada por cursor ({@code API-02}) como os clientes a veem, por HTTP, em três
 * listas paginadas que a usam: membros, colaboradores e convites.
 *
 * <p>O que prova: as páginas seguem a ordem total da lista, com o identificador como desempate; a
 * última página não tem cursor; os limites são os publicados; um cursor inválido é um documento de
 * problema que não repete nada; e um cursor nem carrega autorização nem atravessa listas, filtros
 * ou organizações. Também declara, em forma de testes, o que a paginação por chave promete e o que
 * não promete quando a lista muda entre duas requisições.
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

  /** A organização A com Ana (OWNER) e mais seis membros; a organização B com Ana e mais dois. */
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

  // ------------------------------------------------------------------------ o percurso das páginas

  /**
   * Cenários 1 a 3, 7 e 18: limite 3 sobre sete membros dá 3, 3 e 1, na ordem dos identificadores,
   * cada membro exatamente uma vez, e a última página não leva cursor.
   */
  @Test
  void pagesFollowTheTotalOrderAndTheLastHasNoCursor() {
    List<JsonNode> pages = walk("/members?status=ACTIVE&limit=3", a);

    assertThat(pages).extracting(page -> page.get("items").size()).containsExactly(3, 3, 1);
    assertThat(pages.getLast().get("nextCursor").isNull()).isTrue();
    assertThat(identities(pages)).containsExactlyElementsOf(ids(membersOfA));
  }

  /** Cenários 6 e 8: exatamente uma página é uma página só; sem um limite vale o padrão de 50. */
  @Test
  void exactlyAPageAndTheDefaultLimitGiveOneLastPage() {
    JsonNode exact = page("/members?status=ACTIVE&limit=7", a);
    JsonNode byDefault = page("/collaborators", a);

    assertThat(exact.get("items").size()).isEqualTo(7);
    assertThat(exact.get("nextCursor").isNull()).isTrue();
    assertThat(byDefault.get("items").size()).isEqualTo(7);
    assertThat(byDefault.get("nextCursor").isNull()).isTrue();
  }

  /** Cenários 4, 5 e 9: uma lista vazia, um item só e o limite máximo. */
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

  /** Cenários 10 a 12 e 28: limites fora de 1 a 100 são um documento de problema de validação. */
  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "101"})
  void aLimitOutsideTheBoundsIsAValidationProblem(String limit) {
    assertProblem(
        ana.get(path(a, "/invitations?limit=" + limit)), 400, "request.validation_failed");
  }

  /**
   * Cenário 17: convites criados no mesmo instante são ordenados pelo identificador, então um
   * percurso com limite 2 visita cada um uma vez e numa ordem determinística.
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

  // ---------------------------------------------------------------- o que um cursor não pode fazer

  /**
   * Cenários 13 a 16 e 28: cursores inválidos são recusados com o código da lista, sem repetir
   * nada.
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
   * Cenários 21 e 22: um cursor só continua a própria lista e o próprio filtro. Um cursor de
   * convites na lista de membros, um de membros na visão de colaboração ou sob outra situação, e um
   * de colaboradores nos convites são todos recusados.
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
   * Cenários 19 e 25: um cursor obtido na organização A e enviado à organização B continua a lista
   * da própria B a partir daquela posição. Ele é uma posição, e não uma autorização: nada de A
   * aparece.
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
   * Cenário 20: a próxima página é uma requisição nova, resolvida e autorizada de novo. Um membro
   * removido depois de ler a primeira página é recusado na segunda, seja qual for o cursor que
   * tenha.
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

  // --------------------------------------------------------------- mudanças entre duas requisições

  /**
   * Cenários 23 e 24, a garantia que a paginação por chave dá: enquanto a lista muda, um item nunca
   * é mostrado duas vezes, um item removido antes da página dele não é mostrado, e um acrescentado
   * depois da posição atual aparece numa página seguinte. Um item acrescentado antes da posição não
   * é visto neste percurso; é visto no próximo. Não há retrato único entre requisições.
   */
  @Test
  void changesBetweenPagesNeverRepeatAnItem() throws SQLException {
    JsonNode first = page("/members?status=ACTIVE&limit=3", a);
    String position = first.get("items").get(2).get("identityId").asString();
    String requester = anaIdentity.identityId().toString();
    // O membro revogado é um que ainda não foi visto, e nunca Ana, que percorre a lista: os
    // identificadores são aleatórios, e revogá-la encerraria o percurso com 404 (cada página é
    // autorizada de novo), o que aMemberRemovedBetweenPagesCannotReadTheNext prova por si. Este
    // cenário é sobre a lista mudar debaixo de quem lê e mantém o acesso.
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

  /** Cenário 27: a forma da resposta das três listas não mudou: items e nextCursor. */
  @Test
  void theResponseShapeIsUnchanged() {
    for (String list :
        List.of("/members?status=ACTIVE&limit=1", "/collaborators", "/invitations")) {
      List<String> names = new ArrayList<>();
      page(list, a).propertyNames().forEach(names::add);
      assertThat(names).as(list).containsExactlyInAnyOrder("items", "nextCursor");
    }
  }

  // ------------------------------------------------------------------------------------ auxiliares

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
   * Dá a todos os convites da organização o mesmo instante de criação, mantendo a validade de sete
   * dias que a tabela exige. O trigger de transição recusa qualquer mudança de um convite pendente,
   * então a preparação grava com os triggers desligados, como o superusuário, numa sessão própria.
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
