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
import com.guilhermedosantoss.nexus.testsupport.PagBankLaboratory;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PlatformWrites;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import tools.jackson.databind.json.JsonMapper;

/**
 * O que toda compra pelo PagBank precisa para ser provada de ponta a ponta: uma organização no
 * FREE, o navegador de quem é dono dela, o provedor desta máquina ({@link PagBankLaboratory}) e um
 * lugar em que se procura tudo o que a plataforma escreveu.
 */
abstract class PagBankPurchaseJourney {

  static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration LIMIT = Duration.ofSeconds(30);
  private static final String DIGEST = "x-authenticity-token";

  final int port;
  final BrowserSession owner;
  private final PagBankLaboratory pagBank;
  private final PagBankSender account;

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private PlatformWrites.RecordedSpans spans;
  @Autowired private SdkTracerProvider tracing;
  @Autowired private MeterRegistry meters;

  PlatformWrites written;
  TenantId tenant;

  /**
   * @param account quem prova a origem das notificações, com o token da conta
   */
  PagBankPurchaseJourney(int port, PagBankLaboratory pagBank, PagBankSender account) {
    this.port = port;
    this.pagBank = pagBank;
    this.account = account;
    this.owner = new BrowserSession(port);
  }

  /** A aplicação inteira, com o provedor trocado pelo desta máquina. */
  static void use(
      PagBankLaboratory pagBank, PagBankSender account, DynamicPropertyRegistry properties) {
    properties.add("nexus.payments.provider", () -> "pagbank");
    properties.add("nexus.payments.pagbank.base-url", pagBank::address);
    properties.add("nexus.payments.pagbank.token", account::accountToken);
    properties.add("nexus.payments.pagbank.notification-proof", () -> DIGEST);
    properties.add(
        "nexus.payments.pagbank.notification-url",
        () -> "https://nexus.example.com/webhooks/payments/pagbank");
    properties.add("nexus.payments.reconciliation.enabled", () -> true);
    properties.add("nexus.payments.reconciliation.interval", () -> "1s");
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

  static PagBankLaboratory laboratory(PagBankSender account) {
    try {
      return new PagBankLaboratory(account.accountToken());
    } catch (IOException noPort) {
      throw new IllegalStateException(noPort);
    }
  }

  HttpResponse<String> buy(String method) {
    return send(SyntheticPayer.purchase(method));
  }

  HttpResponse<String> buyWithCard(String method) {
    return send(SyntheticPayer.purchaseWithCard(method));
  }

  /** Abre a autenticação do portador de um cartão, sem corpo, como a página faz. */
  HttpResponse<String> openCardAuthentication() {
    return owner.send(
        "POST",
        organization("/card-authentications"),
        Map.of(BrowserSession.CSRF_HEADER, owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow()),
        null);
  }

  HttpResponse<String> send(String purchase) {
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

  HttpResponse<String> announce(String message) {
    return new HttpProbe(port)
        .exchange(
            "POST",
            "/webhooks/payments/pagbank",
            Map.of(
                "Content-Type",
                "application/json",
                DIGEST,
                account.digest(message.getBytes(StandardCharsets.UTF_8))),
            message);
  }

  String plan() {
    return JSON.readTree(owner.get(organization("/subscription")).body()).get("plan").asString();
  }

  String organization(String path) {
    return "/app/api/v1/organizations/" + tenant + path;
  }

  /** Só para não esperar o próximo minuto da fila. */
  static void checkNow(String payment) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement update =
            connection.prepareStatement(
                "update public.payment_checks set next_check_at = clock_timestamp()"
                    + " where payment_id = ?::uuid")) {
      update.setString(1, payment);
      assertThat(update.executeUpdate()).isEqualTo(1);
    }
  }

  static String stored(String expression, String payment) {
    try {
      return PaymentFixture.texts(
              "select (%s)::text from public.payments where id = ?::uuid".formatted(expression),
              payment)
          .getFirst();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  static void await(BooleanSupplier condition) {
    Instant limit = Instant.now().plus(LIMIT);
    while (!condition.getAsBoolean()) {
      assertThat(Instant.now()).as("ainda não aconteceu").isBefore(limit);
      LockSupport.parkNanos(Duration.ofMillis(100).toNanos());
    }
  }
}
