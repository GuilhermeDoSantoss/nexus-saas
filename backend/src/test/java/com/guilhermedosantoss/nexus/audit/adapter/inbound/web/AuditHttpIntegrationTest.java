package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The audit trail route over real HTTP and PostgreSQL (AUD-03): pages linked by an opaque cursor,
 * the response shape (identifier and current name of the author, never an e-mail or the correlation
 * id), no caching, and every malformed filter or foreign cursor refused with its own code instead
 * of an empty page. Who may call the route is a row of the authorization suite.
 */
@IntegrationTest
class AuditHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private RecordAuditEventUseCase record;

  private TenantId a;
  private BrowserSession owner;
  private IdentityId ownerId;

  AuditHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void anOrganizationWithAnOwner() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Auditoria pela web");
    owner = new BrowserSession(port);
    assertThat(owner.signIn(identityProvider, "owner-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    ownerId =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(owner.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    scenario.grant(a, ownerId, MembershipRole.OWNER);
  }

  /**
   * Five events read two at a time: three pages, newest first, the last without a cursor; each item
   * names its author by identifier and shows no e-mail, correlation id or price.
   */
  @Test
  void pagesFollowTheCursorAndShowOnlyTheTrailsClosedFields() {
    List<String> written = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      String resource = UUID.randomUUID().toString();
      written.addFirst(resource);
      write(AuditAction.PROJECT_CREATED, resource);
    }

    List<String> listed = new ArrayList<>();
    String next = audit("?resourceType=project&limit=2");
    int pages = 0;
    while (next != null) {
      HttpResponse<String> answer = owner.get(next);
      assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
      assertThat(answer.headers().firstValue("Cache-Control"))
          .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
      assertThat(answer.body())
          .doesNotContain("@")
          .doesNotContainIgnoringCase("correlation")
          .doesNotContainIgnoringCase("email");
      JsonNode page = JSON.readTree(answer.body());
      for (JsonNode item : page.get("items")) {
        listed.add(item.get("resourceId").asString());
        assertThat(item.get("actor").get("identityId").asString()).isEqualTo(ownerId.toString());
        assertThat(item.get("actor").get("kind").asString()).isEqualTo("IDENTITY");
        assertThat(item.get("action").asString()).isEqualTo("project.created");
        assertThat(item.get("previousRole").isNull()).isTrue();
      }
      next =
          page.get("nextCursor").isNull()
              ? null
              : audit("?resourceType=project&limit=2&cursor=" + page.get("nextCursor").asString());
      pages++;
    }

    assertThat(pages).isEqualTo(3);
    assertThat(listed).containsExactlyElementsOf(written);
  }

  /**
   * The plan began because a payment was confirmed, and nobody of the organization did it: the
   * answer says so, instead of naming who once asked for the purchase. It has the period, and
   * nothing that leads to the payment.
   */
  @Test
  void whatThePlatformDidHasNoAuthor() {
    String period = UUID.randomUUID().toString();
    write(AuditRecord.bySystem(context(), AuditAction.PAYMENT_CONFIRMED, period));
    write(AuditRecord.bySystem(context(), AuditAction.SUBSCRIPTION_ACTIVATED, period));

    JsonNode items = JSON.readTree(owner.get(audit("")).body()).get("items");

    assertThat(items).hasSize(1);
    JsonNode event = items.get(0);
    assertThat(event.get("action").asString()).isEqualTo("subscription.activated");
    assertThat(event.get("resourceType").asString()).isEqualTo("subscription");
    assertThat(event.get("resourceId").asString()).isEqualTo(period);
    assertThat(event.get("actor").get("kind").asString()).isEqualTo("SYSTEM");
    assertThat(event.get("actor").get("identityId").isNull()).isTrue();
    assertThat(event.get("actor").get("currentDisplayName").isNull()).isTrue();
  }

  /**
   * Malformed filters are told apart from an empty result: each is a {@code 400} with its code, and
   * the rejected value is never echoed. A cursor issued for other filters is refused too.
   */
  @Test
  void malformedFiltersAndForeignCursorsAreRefusedWithTheirCodes() {
    for (String filter :
        List.of(
            "?action=" + encode("Project Created"),
            "?action=project",
            "?resourceType=" + encode("project.created"),
            "?resourceId=" + encode("ana@example.com"),
            // A token the database could never hold: refused, not an empty page.
            "?resourceId=abc",
            "?from=yesterday",
            "?from=2026-12-25T10:00:00Z&to=2026-12-25T10:00:00Z")) {
      ProblemDocument problem = ProblemDocument.of(owner.get(audit(filter)));
      assertThat(problem.status()).as(filter).isEqualTo(400);
      assertThat(problem.code()).as(filter).isEqualTo("audit.invalid_filter");
      assertThat(problem.detail()).doesNotContain("example.com").doesNotContain("yesterday");
    }

    for (int index = 0; index < 3; index++) {
      write(AuditAction.TASK_CREATED, UUID.randomUUID().toString());
    }
    String cursor =
        JSON.readTree(owner.get(audit("?action=task.created&limit=1")).body())
            .get("nextCursor")
            .asString();
    ProblemDocument foreign =
        ProblemDocument.of(owner.get(audit("?action=project.created&limit=1&cursor=" + cursor)));
    assertThat(foreign.code()).isEqualTo("audit.invalid_cursor");
    assertThat(ProblemDocument.of(owner.get(audit("?limit=101"))).code())
        .isEqualTo("request.validation_failed");
  }

  private void write(AuditAction action, String resource) {
    write(new AuditRecord(context(), action, resource));
  }

  private void write(AuditRecord event) {
    transactions.run(event.context(), () -> record.execute(event));
  }

  private TenantContext context() {
    return new TenantContext(a, ownerId);
  }

  private String audit(String query) {
    return AuditAPI.AUDIT_PATH.replace("{tenantId}", a.toString()) + query;
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
