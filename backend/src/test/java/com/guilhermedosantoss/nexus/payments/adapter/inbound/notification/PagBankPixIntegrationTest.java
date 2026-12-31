package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PagBankLaboratory;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PlatformWrites;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Uma compra por Pix com o adaptador do PagBank ({@code PAY-07}), da requisição do navegador ao PRO
 * ativo: a aplicação inteira, com o provedor escolhido por configuração, contra um servidor local
 * que responde na forma documentada ({@link PagBankLaboratory}).
 *
 * <p>Não é homologação: prova que as peças se encaixam e que o que o provedor manda sobre quem
 * pagou não fica em lugar nenhum. O contexto é fechado no fim, porque a rotina que confirma
 * pagamentos fica ligada nele.
 */
@IntegrationTest
@Import(PlatformWrites.Spans.class)
@TestPropertySource(properties = {PlatformWrites.TRACES_ON, PlatformWrites.EVERY_TRACE})
@DirtiesContext
class PagBankPixIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration LIMIT = Duration.ofSeconds(30);
  private static final String DIGEST = "x-authenticity-token";
  private static final PagBankSender ACCOUNT = new PagBankSender();
  private static final PagBankLaboratory PAGBANK = laboratory();

  private final int port;
  private final BrowserSession owner;

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private PlatformWrites.RecordedSpans spans;
  @Autowired private SdkTracerProvider tracing;
  @Autowired private MeterRegistry meters;

  private PlatformWrites written;
  private TenantId tenant;

  PagBankPixIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.owner = new BrowserSession(port);
  }

  @DynamicPropertySource
  static void thePagBankOfThisMachine(DynamicPropertyRegistry properties) {
    properties.add("nexus.payments.provider", () -> "pagbank");
    properties.add("nexus.payments.pagbank.base-url", PAGBANK::address);
    properties.add("nexus.payments.pagbank.token", ACCOUNT::accountToken);
    properties.add("nexus.payments.pagbank.notification-proof", () -> DIGEST);
    properties.add(
        "nexus.payments.pagbank.notification-url",
        () -> "https://nexus.example.com/webhooks/payments/pagbank");
    properties.add("nexus.payments.reconciliation.enabled", () -> true);
    properties.add("nexus.payments.reconciliation.interval", () -> "1s");
  }

  @AfterAll
  static void thePagBankIsGone() {
    PAGBANK.close();
  }

  @BeforeEach
  void startLooking() {
    written = new PlatformWrites(spans, tracing, meters);
  }

  @AfterEach
  void stopLooking() {
    written.close();
  }

  @BeforeEach
  void anOrganizationOnFree() {
    owner.signIn(TestIdentityProvider.shared(), "dona-" + UUID.randomUUID());
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(owner.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    tenant = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Pix");
    scenario.grant(tenant, identity, MembershipRole.OWNER);
  }

  /**
   * O provedor avisa, a aplicação pergunta a ele, e só a resposta ativa o PRO. No fim, o que ele
   * mandou sobre quem pagou, o documento, o token e o código que paga são procurados em todo lugar
   * em que a plataforma escreve.
   */
  @Test
  void aPixPaidAtTheProviderActivatesThePlan() throws SQLException {
    HttpResponse<String> purchase = buy("PIX");

    assertThat(purchase.statusCode()).as(purchase.body()).isEqualTo(201);
    JsonNode pix = JSON.readTree(purchase.body());
    String payment = pix.get("id").asString();
    String code = PAGBANK.codeOf(payment);
    assertThat(pix.get("status").asString()).isEqualTo("AWAITING_PAYMENT");
    assertThat(pix.get("pixCode").asString()).isEqualTo(code);
    assertThat(stored("provider || ' ' || provider_reference", payment))
        .isEqualTo("PAGBANK " + PAGBANK.referenceOf(payment));
    JsonNode asked = JSON.readTree(PAGBANK.requested().getLast());
    assertThat(asked.at("/customer").toString())
        .isEqualTo("{\"tax_id\":\"" + SyntheticPayer.CPF + "\"}");
    assertThat(asked.at("/notification_urls/0").asString())
        .isEqualTo("https://nexus.example.com/webhooks/payments/pagbank");

    // O aviso traz um pagamento, mas o que ele diz não é acreditado: a cobrança ainda espera.
    PAGBANK.charge(payment, "PAID");
    String announced = PAGBANK.notificationOf(payment);
    PAGBANK.charge(payment, "WAITING");
    assertThat(announce(announced).statusCode()).isEqualTo(204);
    await(() -> PAGBANK.questionsAbout(payment) > 0);
    assertThat(stored("status", payment)).isEqualTo("AWAITING_PAYMENT");
    assertThat(plan()).isEqualTo("FREE");

    PAGBANK.charge(payment, "PAID");
    checkNow(payment);
    await(() -> stored("status", payment).equals("CONFIRMED"));

    assertThat(plan()).isEqualTo("PRO");
    assertThat(stored("pix_code is null", payment)).isEqualTo("true");

    List<String> secret =
        List.of(SyntheticPayer.CPF, PagBankLaboratory.PAYER_NAME, ACCOUNT.accountToken(), code);
    String answers =
        owner.get(organization("/payments")).body()
            + owner.get(organization("/payments/" + payment)).body()
            + owner.get(organization("/audit")).body();
    assertThat(secret)
        .allSatisfy(value -> {
          assertThat(answers).doesNotContain(value);
          assertThat(written.logged()).doesNotContain(value);
          assertThat(written.traced()).doesNotContain(value);
          assertThat(written.measured()).doesNotContain(value);
        });
    assertThat(PlatformWrites.tablesWithAny(secret)).isEmpty();
    // Sem isto, um lugar que não foi lido passaria como um lugar limpo.
    assertThat(answers).contains(payment);
    assertThat(written.logged()).contains(payment);
    assertThat(written.traced()).contains("/payments", "/webhooks/payments/pagbank");
    assertThat(written.measured()).contains("nexus.payments.provider.requests");
    assertThat(PlatformWrites.tablesWithAny(List.of(payment))).contains("payments", "audit_events");
  }

  /** O provedor encerra a cobrança sem dinheiro, e a organização volta a poder comprar. */
  @Test
  void aPixThatEndsWithoutMoneyFreesTheOrganization() throws SQLException {
    String first = JSON.readTree(buy("PIX").body()).get("id").asString();
    PAGBANK.charge(first, "CANCELED");
    checkNow(first);
    await(() -> !stored("status", first).equals("AWAITING_PAYMENT"));

    assertThat(stored("status", first)).isIn("CANCELED", "EXPIRED");
    HttpResponse<String> second = buy("PIX");
    assertThat(second.statusCode()).as(second.body()).isEqualTo(201);
    assertThat(JSON.readTree(second.body()).get("id").asString()).isNotEqualTo(first);
    assertThat(plan()).isEqualTo("FREE");
  }

  /** Cartão ainda não é cobrado pelo PagBank: a recusa vem antes de qualquer pedido a ele. */
  @Test
  void aCardIsRefusedWithoutAskingTheProvider() throws SQLException {
    int before = PAGBANK.requested().size();

    ProblemDocument refusal = ProblemDocument.of(buy("CREDIT_CARD"));

    assertThat(refusal.status()).isEqualTo(422);
    assertThat(refusal.code()).isEqualTo("payment.method_unavailable");
    assertThat(PAGBANK.requested()).hasSize(before);
    assertThat(PaymentFixture.of(tenant)).isEmpty();
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private static PagBankLaboratory laboratory() {
    try {
      return new PagBankLaboratory(ACCOUNT.accountToken());
    } catch (IOException noPort) {
      throw new IllegalStateException(noPort);
    }
  }

  private HttpResponse<String> buy(String method) {
    return owner.send(
        "POST",
        organization("/payments"),
        Map.of(
            BrowserSession.CSRF_HEADER,
            owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Idempotency-Key",
            UUID.randomUUID().toString()),
        SyntheticPayer.purchase(method));
  }

  private HttpResponse<String> announce(String message) {
    return new HttpProbe(port)
        .exchange(
            "POST",
            "/webhooks/payments/pagbank",
            Map.of(
                "Content-Type",
                "application/json",
                DIGEST,
                ACCOUNT.digest(message.getBytes(StandardCharsets.UTF_8))),
            message);
  }

  private String plan() {
    return JSON.readTree(owner.get(organization("/subscription")).body()).get("plan").asString();
  }

  private String organization(String path) {
    return "/app/api/v1/organizations/" + tenant + path;
  }

  /** Só para não esperar o próximo minuto da fila. */
  private static void checkNow(String payment) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement update =
            connection.prepareStatement(
                "update public.payment_checks set next_check_at = clock_timestamp()"
                    + " where payment_id = ?::uuid")) {
      update.setString(1, payment);
      assertThat(update.executeUpdate()).isEqualTo(1);
    }
  }

  private static String stored(String expression, String payment) {
    try {
      return PaymentFixture.texts(
              "select (%s)::text from public.payments where id = ?::uuid".formatted(expression),
              payment)
          .getFirst();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void await(BooleanSupplier condition) {
    Instant limit = Instant.now().plus(LIMIT);
    while (!condition.getAsBoolean()) {
      assertThat(Instant.now()).as("ainda não aconteceu").isBefore(limit);
      LockSupport.parkNanos(Duration.ofMillis(100).toNanos());
    }
  }
}
