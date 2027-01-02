package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.StaticPage;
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
import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
 * Uma compra pelo PagBank, por Pix ({@code PAY-07}) ou por cartão de crédito ({@code PAY-08}), da
 * requisição do navegador ao PRO ativo: a aplicação inteira, com o provedor escolhido por
 * configuração, contra um servidor local que responde na forma documentada ({@link
 * PagBankLaboratory}).
 *
 * <p>Não é homologação: prova que as peças se encaixam e que o que o provedor manda sobre quem
 * pagou não fica em lugar nenhum. O contexto é fechado no fim, porque a rotina que confirma
 * pagamentos fica ligada nele.
 */
@IntegrationTest
@Import(PlatformWrites.Spans.class)
@TestPropertySource(properties = {PlatformWrites.TRACES_ON, PlatformWrites.EVERY_TRACE})
@DirtiesContext
class PagBankPurchaseIntegrationTest {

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

  PagBankPurchaseIntegrationTest(@Value("${local.server.port}") int port) {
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
  void theBankApproves() {
    PAGBANK.answerCardsWith("PAID");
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

  /** O débito exige a autenticação do portador, que ainda não existe: nada é pedido por ele. */
  @Test
  void aDebitCardIsRefusedWithoutAskingTheProvider() throws SQLException {
    int before = PAGBANK.requested().size();

    ProblemDocument refusal = ProblemDocument.of(buyWithCard("DEBIT_CARD"));

    assertThat(refusal.status()).isEqualTo(422);
    assertThat(refusal.code()).isEqualTo("payment.method_unavailable");
    assertThat(PAGBANK.requested()).hasSize(before);
    assertThat(PaymentFixture.of(tenant)).isEmpty();
  }

  /** O que a tela de contratação recebe: o Pix, e o cartão com a chave que o cifra. */
  @Test
  void theOptionsBringTheKeyOfTheAccount() {
    JsonNode options = JSON.readTree(owner.get(organization("/payment-options")).body());

    assertThat(options.get("environment").asString()).isEqualTo("SANDBOX");
    JsonNode methods = options.get("methods");
    assertThat(methods).hasSize(2);
    assertThat(methods.at("/0/method").asString()).isEqualTo("PIX");
    assertThat(methods.at("/0/cardPublicKey").isNull()).isTrue();
    assertThat(methods.at("/1/method").asString()).isEqualTo("CREDIT_CARD");
    assertThat(methods.at("/1/cardPublicKey").asString()).isEqualTo(SyntheticCardKey.KEY.value());
  }

  /**
   * WEB-09: com um provedor que pede cartão, a página de contratação pode executar a biblioteca
   * dele. Ela e mais nenhuma: toda outra página continua só com os scripts desta origem.
   */
  @ParameterizedTest
  @EnumSource(StaticPage.class)
  void onlyTheCheckoutPageMayRunTheLibraryThatEncryptsTheCard(StaticPage page) {
    for (String method : List.of("GET", "HEAD")) {
      assertThat(
              new HttpProbe(port)
                  .exchange(method, page.path(), Map.of(), null)
                  .headers()
                  .allValues("Content-Security-Policy"))
          .containsExactly(
              page == StaticPage.CHECKOUT
                  ? PageResponseHeaders.CHECKOUT_CONTENT_SECURITY_POLICY
                  : PageResponseHeaders.CONTENT_SECURITY_POLICY);
    }
  }

  /**
   * A aprovação que vem na criação não ativa nada: só a consulta ativa. No fim, o cartão cifrado, o
   * nome do portador e as pontas do número são procurados em todo lugar em que a plataforma
   * escreve.
   */
  @Test
  void anApprovedCardActivatesThePlanOnlyAfterTheProviderIsAsked() throws SQLException {
    HttpResponse<String> purchase = buyWithCard("CREDIT_CARD");

    assertThat(purchase.statusCode()).as(purchase.body()).isEqualTo(202);
    JsonNode card = JSON.readTree(purchase.body());
    String payment = card.get("id").asString();
    assertThat(card.get("status").asString()).isEqualTo("PROCESSING");
    assertThat(card.get("pixCode").isNull()).isTrue();
    assertThat(card.get("expiresAt").isNull()).isTrue();
    JsonNode asked = JSON.readTree(PAGBANK.requested().getLast());
    assertThat(asked.at("/charges/0/payment_method/card/encrypted").asString())
        .isEqualTo(SyntheticPayer.ENCRYPTED_CARD);

    checkNow(payment);
    await(() -> stored("status", payment).equals("CONFIRMED"));

    assertThat(PAGBANK.questionsAbout(payment)).isPositive();
    assertThat(plan()).isEqualTo("PRO");
    List<String> secret =
        List.of(
            SyntheticPayer.CPF,
            SyntheticPayer.ENCRYPTED_CARD,
            SyntheticPayer.CARD_HOLDER,
            PagBankLaboratory.PAYER_NAME,
            PagBankLaboratory.CARD_FIRST_DIGITS,
            PagBankLaboratory.CARD_LAST_DIGITS,
            ACCOUNT.accountToken());
    String answers =
        purchase.body()
            + owner.get(organization("/payments")).body()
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
    assertThat(written.logged()).contains(payment);
  }

  /**
   * A recusa libera a organização na mesma hora, e o motivo do banco fica só no log: na resposta,
   * serviria a quem testa cartões roubados.
   */
  @Test
  void aDeclinedCardFreesTheOrganizationAndSaysNothingMore() throws SQLException {
    PAGBANK.answerCardsWith("DECLINED");

    HttpResponse<String> refused = buyWithCard("CREDIT_CARD");

    String payment = JSON.readTree(refused.body()).get("id").asString();
    assertThat(JSON.readTree(refused.body()).get("status").asString()).isEqualTo("DECLINED");
    assertThat(refused.body()).doesNotContain(PagBankLaboratory.DECLINED_CODE);
    assertThat(written.logged())
        .contains(PAGBANK.referenceOf(payment))
        .contains("reason " + PagBankLaboratory.DECLINED_CODE)
        .doesNotContain("texto livre do banco");
    assertThat(plan()).isEqualTo("FREE");
    assertThat(JSON.readTree(buy("PIX").body()).get("status").asString())
        .isEqualTo("AWAITING_PAYMENT");
  }

  /** Em análise, a organização espera: outra compra poderia ser cobrada junto com esta. */
  @Test
  void aCardUnderAnalysisHoldsTheOrganizationUntilTheBankDecides() throws SQLException {
    PAGBANK.answerCardsWith("IN_ANALYSIS");
    String payment = JSON.readTree(buyWithCard("CREDIT_CARD").body()).get("id").asString();

    assertThat(ProblemDocument.of(buy("PIX")).status()).isEqualTo(409);
    int charges = PAGBANK.requested().size();
    JsonNode resumed = JSON.readTree(buy("CREDIT_CARD").body());
    assertThat(resumed.get("id").asString()).as("resumed after a reload").isEqualTo(payment);
    assertThat(PAGBANK.requested()).hasSize(charges);
    checkNow(payment);
    await(() -> PAGBANK.questionsAbout(payment) > 0);
    assertThat(stored("status", payment)).isEqualTo("PROCESSING");

    PAGBANK.charge(payment, "DECLINED");
    checkNow(payment);
    await(() -> stored("status", payment).equals("DECLINED"));
    assertThat(plan()).isEqualTo("FREE");
  }

  /** Sem cartão, ou com ele em claro, nada é pedido ao provedor e nenhum pagamento existe. */
  @Test
  void aPurchaseWithoutAnEncryptedCardChargesNothing() throws SQLException {
    int before = PAGBANK.requested().size();

    ProblemDocument without = ProblemDocument.of(buy("CREDIT_CARD"));
    ProblemDocument inTheClear =
        ProblemDocument.of(
            send(
                SyntheticPayer.purchaseWithCard("CREDIT_CARD")
                    .replace(SyntheticPayer.ENCRYPTED_CARD, "4111111111111111")));

    assertThat(without.status()).isEqualTo(400);
    assertThat(without.code()).isEqualTo("payment.card_required");
    assertThat(inTheClear.status()).isEqualTo(400);
    assertThat(inTheClear.code()).isEqualTo("payment.invalid_card");
    assertThat(PAGBANK.requested()).hasSize(before);
    assertThat(PaymentFixture.of(tenant)).isEmpty();
    assertThat(written.logged()).doesNotContain("4111111111111111");
    assertThat(PlatformWrites.tablesWithAny(List.of("4111111111111111"))).isEmpty();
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
    return send(SyntheticPayer.purchase(method));
  }

  private HttpResponse<String> buyWithCard(String method) {
    return send(SyntheticPayer.purchaseWithCard(method));
  }

  private HttpResponse<String> send(String purchase) {
    return owner.send(
        "POST",
        organization("/payments"),
        Map.of(
            BrowserSession.CSRF_HEADER,
            owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Idempotency-Key",
            UUID.randomUUID().toString()),
        purchase);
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
