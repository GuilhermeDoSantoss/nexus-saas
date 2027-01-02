package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.ObservedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.ControlledPaymentGateway;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PlatformWrites;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os dados de quem paga, seguidos pelo caminho inteiro de um pagamento (seção de privacidade de
 * {@code docs/architecture/PAYMENTS.md}). Cada valor sensível é um canário: único, sintético e no
 * formato verdadeiro. Depois, ele é procurado em todo lugar em que a plataforma escreve.
 *
 * <p>Os testes de cada componente provam que ele não escreve; este prova que ninguém escreve. É o
 * que falha quando um campo novo do provedor passa a ser guardado, quando uma exceção nova leva o
 * que ele respondeu, ou quando alguém anota num span o corpo de uma requisição.
 *
 * <p>O provedor aqui é controlado pelo teste, para falhar e citar o que quiser. Com as respostas do
 * PagBank, a mesma procura está em {@link PagBankPurchaseIntegrationTest}. O contexto é fechado no
 * fim, porque a rotina que confirma pagamentos fica ligada nele.
 */
@IntegrationTest
@Import({FinancialDataPrivacyIntegrationTest.Provider.class, PlatformWrites.Spans.class})
@TestPropertySource(
    properties = {
      "nexus.payments.reconciliation.enabled=true",
      "nexus.payments.reconciliation.interval=1s",
      PlatformWrites.TRACES_ON,
      PlatformWrites.EVERY_TRACE
    })
@DirtiesContext
class FinancialDataPrivacyIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration LIMIT = Duration.ofSeconds(30);
  private static final String DIGEST = "x-authenticity-token";
  private static final PagBankSender PROVIDER = new PagBankSender();

  private final Canaries canaries = new Canaries();
  private final int port;

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private ControlledPaymentGateway provider;
  @Autowired private PlatformWrites.RecordedSpans spans;
  @Autowired private SdkTracerProvider tracing;
  @Autowired private MeterRegistry meters;

  private PlatformWrites written;

  FinancialDataPrivacyIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @DynamicPropertySource
  static void theAccountAtTheProvider(DynamicPropertyRegistry properties) {
    properties.add("nexus.payments.pagbank.notification-proof", () -> DIGEST);
    properties.add("nexus.payments.pagbank.token", PROVIDER::accountToken);
  }

  @BeforeEach
  void startLooking() {
    written = new PlatformWrites(spans, tracing, meters);
  }

  @AfterEach
  void stopLooking() {
    written.close();
  }

  @Test
  void whatBelongsToThePayerStaysInNoPlaceWhereThePlatformWrites() throws SQLException {
    BrowserSession owner = new BrowserSession(port);
    TenantId tenant = anOrganizationOf(owner);
    List<String> answers = new ArrayList<>();

    // O código é de quem compra: a resposta da compra é o único lugar em que ele aparece.
    var pix = JSON.readTree(buy(owner, tenant, canaries.purchase("PIX")).body());
    String payment = pix.get("id").asString();
    canaries.add(pix.get("pixCode").asString());

    answers.add(buy(owner, tenant, canaries.aCardWhereNoneIsExpected()).body());
    answers.add(announce("not-the-digest", canaries.notification(payment)).body());

    // O provedor falha citando o que tinha em mãos, como faria uma biblioteca que lê a resposta.
    provider.whenAsked(reference -> {
      throw new IllegalStateException(canaries.quotedByAnException());
    });
    String proven = canaries.notification(payment);
    answers.add(announce(PROVIDER.digest(proven.getBytes(StandardCharsets.UTF_8)), proven).body());
    await(() -> written.logged().contains("Payment " + payment + " could not be reconciled"));

    provider.whenAsked(provider::simulated);
    checkNow(payment);
    await(() -> stateOf(payment).equals("CONFIRMED"));

    BrowserSession another = new BrowserSession(port);
    TenantId second = anOrganizationOf(another);
    provider.beforeAnsweringACreation(outcome -> {
      throw new IllegalStateException(canaries.quotedByAnException());
    });
    answers.add(buy(another, second, canaries.purchase("CREDIT_CARD")).body());

    answers.add(owner.get(payments(tenant)).body());
    answers.add(owner.get(payments(tenant) + "/" + payment).body());
    answers.add(owner.get("/app/api/v1/organizations/" + tenant + "/audit").body());

    assertThat(answers).allSatisfy(this::isFreeOfThem);
    isFreeOfThem(written.logged());
    isFreeOfThem(written.traced());
    isFreeOfThem(written.measured());
    assertThat(PlatformWrites.tablesWithAny(canaries.all())).isEmpty();

    // Sem isto, um lugar que não foi lido passaria como um lugar limpo.
    assertThat(written.logged()).contains("[REDACTED]", "nothing proves who sent it");
    assertThat(written.traced()).contains("/payments", "/webhooks/payments/pagbank");
    assertThat(written.measured()).contains("nexus.payments.notifications");
    assertThat(answers).anyMatch(answer -> answer.contains("payment.unexpected_field"));
    assertThat(PlatformWrites.tablesWithAny(List.of(payment)))
        .contains("payments", "payment_checks", "payment_notifications", "audit_events");
  }

  private void isFreeOfThem(String text) {
    assertThat(canaries.all()).allSatisfy(value -> assertThat(text).doesNotContain(value));
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private TenantId anOrganizationOf(BrowserSession owner) {
    owner.signIn(TestIdentityProvider.shared(), "dona-" + UUID.randomUUID());
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(owner.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    TenantId tenant =
        new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Sigilo");
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return tenant;
  }

  private static HttpResponse<String> buy(BrowserSession owner, TenantId tenant, String body) {
    return owner.send(
        "POST",
        payments(tenant),
        Map.of(
            BrowserSession.CSRF_HEADER,
            owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Idempotency-Key",
            UUID.randomUUID().toString()),
        body);
  }

  private HttpResponse<String> announce(String digest, String message) {
    return new HttpProbe(port)
        .exchange(
            "POST",
            "/webhooks/payments/pagbank",
            Map.of("Content-Type", "application/json", DIGEST, digest),
            message);
  }

  private static String payments(TenantId tenant) {
    return "/app/api/v1/organizations/" + tenant + "/payments";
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

  private static String stateOf(String payment) {
    try {
      return PaymentFixture.texts("select status from public.payments where id = ?::uuid", payment)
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

  /**
   * Valores novos a cada execução, porque o banco é de toda a suíte: um valor fixo seria achado nas
   * linhas de outro teste. Os dígitos verificadores são os verdadeiros, sem os quais o mascaramento
   * não reconheceria o número.
   */
  private static final class Canaries {

    private final String mark = UUID.randomUUID().toString().substring(0, 8);
    private final String name = "Pagadora Canária " + mark;
    private final String email = "canaria-" + mark + "@example.com";
    private final String document = cpf();
    private final String card = card();
    private final String encryptedCard = "encrypted-" + UUID.randomUUID();
    private final String token = "token-" + UUID.randomUUID();
    private final String barcode = "0339" + digits(40);
    private final String typedLine =
        "03399."
            + digits(5)
            + " "
            + digits(5)
            + "."
            + digits(6)
            + " "
            + digits(5)
            + "."
            + digits(6)
            + " 2 78150000004990";
    private final String brCode =
        "00020101021226580014br.gov.bcb.pix0136"
            + UUID.randomUUID()
            + "5204000053039865802BR6304A1B2";
    private final List<String> all =
        new ArrayList<>(
            List.of(name, email, document, card, encryptedCard, token, barcode, typedLine, brCode));

    void add(String value) {
      all.add(value);
    }

    List<String> all() {
      return all;
    }

    String aCardWhereNoneIsExpected() {
      return """
      {
        "plan": "PRO",
        "method": "CREDIT_CARD",
        "payerDocument": "%s",
        "card": {"number": "%s", "encrypted": "%s"}
      }
      """
          .formatted(document, card, encryptedCard);
    }

    /** Uma compra com o documento de quem paga, o único dado pessoal que se pede (PAY-07). */
    String purchase(String method) {
      return """
      {"plan": "PRO", "method": "%s", "payerDocument": "%s"}
      """
          .formatted(method, document);
    }

    /** Um aviso no formato do provedor, com tudo o que ele poderia trazer de quem pagou. */
    String notification(String payment) {
      return """
      {
        "id": "ORDE_%s",
        "reference_id": "%s",
        "customer": {"name": "%s", "email": "%s", "tax_id": "%s"},
        "qr_codes": [{"text": "%s"}],
        "charges": [{"payment_method": {
          "card": {"number": "%s"},
          "boleto": {"barcode": "%s", "formatted_barcode": "%s"}
        }}]
      }
      """
          .formatted(mark, payment, name, email, document, brCode, card, barcode, typedLine);
    }

    /**
     * Sem o nome de quem pagou: um nome não tem forma que se reconheça num texto. Contra ele, a
     * defesa é o adaptador nunca citar o que o provedor respondeu.
     */
    String quotedByAnException() {
      return """
      unreadable answer {"email":"%s","tax_id":"%s","text":"%s","barcode":"%s"}
      for %s and %s, card %s, Authorization: Bearer %s, encrypted=%s\
      """
          .formatted(
              email, document, brCode, barcode, typedLine, document, card, token, encryptedCard);
    }

    private static String digits(int count) {
      return IntStream.range(0, count)
          .mapToObj(position -> String.valueOf(ThreadLocalRandom.current().nextInt(10)))
          .collect(Collectors.joining());
    }

    private static String cpf() {
      String digits = "9" + digits(8);
      for (int length = 9; length < 11; length++) {
        int sum = 0;
        for (int position = 0; position < length; position++) {
          sum += (digits.charAt(position) - '0') * (length + 1 - position);
        }
        digits += sum * 10 % 11 % 10;
      }
      return digits;
    }

    private static String card() {
      String digits = "400000" + digits(9);
      int sum = 0;
      for (int position = 0; position < digits.length(); position++) {
        int digit = (digits.charAt(position) - '0') * (position % 2 == 0 ? 2 : 1);
        sum += digit > 9 ? digit - 9 : digit;
      }
      return digits + (10 - sum % 10) % 10;
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Provider {

    /**
     * Com o nome do PagBank, porque os avisos dele só dizem respeito a pagamentos feitos com ele.
     */
    @Bean
    ControlledPaymentGateway controlledPaymentGateway() {
      return new ControlledPaymentGateway(PaymentProvider.PAGBANK);
    }

    @Bean
    @Primary
    PaymentGateway observedControlledGateway(
        ControlledPaymentGateway provider, MeterRegistry meters) {
      return new ObservedPaymentGateway(provider, meters);
    }
  }
}
