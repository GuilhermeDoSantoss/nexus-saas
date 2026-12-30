package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * O endereço em que o PagBank entrega as notificações (PAY-05), por HTTP real: a cadeia de
 * segurança, a prova e a linha gravada por trás de cada resposta.
 *
 * <p>A aplicação sobe com as duas credenciais e com o mecanismo que a documentação indica para a
 * API de Pedidos. É a configuração de uma instalação que também chama o provedor, e nela a
 * assinatura do outro mecanismo, mesmo válida, não pode abrir a porta. O token e a chave são
 * gerados por este teste.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PagBankNotificationHttpIntegrationTest {

  private static final String PATH = "/webhooks/payments/pagbank";
  private static final String DIGEST = "x-authenticity-token";
  private static final String SIGNATURE = "x-payload-signature";
  private static final String AFTER_THE_SALE =
      "notificationCode=ABCDEF-123456&notificationType=transaction";
  private static final String JSON = "application/json";
  private static final String FORM = "application/x-www-form-urlencoded";
  private static final PagBankSender PROVIDER = new PagBankSender();

  private final int port;
  private final HttpProbe http;

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private String owner;
  private TenantId tenant;
  private PaymentId payment;
  private String order;

  PagBankNotificationHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.http = new HttpProbe(port);
  }

  @DynamicPropertySource
  static void theAccountAtTheProvider(DynamicPropertyRegistry properties) {
    properties.add("nexus.payments.pagbank.notification-proof", () -> DIGEST);
    properties.add("nexus.payments.pagbank.token", PROVIDER::accountToken);
    properties.add("nexus.payments.pagbank.webhook-public-keys", PROVIDER::publishedKey);
  }

  /** O caso que depende de uma notificação: a plataforma não sabe qual é a cobrança dele. */
  @BeforeEach
  void aPaymentWhoseCreationWasNeverAnswered() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    owner = "dona-" + UUID.randomUUID();
    tenant = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Notificada");
    scenario.grant(
        tenant,
        identities.register(new ExternalIdentity(TestIdentityProvider.ISSUER, owner)).identityId(),
        MembershipRole.OWNER);
    payment = new PaymentId(PaymentFixture.withoutItsCharge(tenant));
    order = "ORDE_" + UUID.randomUUID();
  }

  /**
   * A prova é sobre os bytes que chegaram, diga o que disser o tipo do conteúdo: um tipo de
   * formulário não pode fazer o servidor ler o corpo antes de ele ser conferido.
   */
  @ParameterizedTest
  @ValueSource(strings = {JSON, "application/json;charset=UTF-8", "text/plain", FORM})
  void aProvenNotificationIsWrittenDownAndChangesNoPayment(
      String contentType, CapturedOutput output) throws SQLException {
    HttpResponse<String> answer = send(contentType, message(), PROVIDER.digest(bytes(message())));

    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(204);
    assertThat(answer.body()).isEmpty();
    assertThat(answer.headers().map()).doesNotContainKeys("set-cookie", "www-authenticate");
    assertThat(announced()).containsExactly(order);
    assertThat(stateOf()).containsExactly("PROCESSING");
    assertThat(output)
        .contains(order)
        .doesNotContain(
            PROVIDER.accountToken(),
            PagBankSender.PAYER_NAME,
            PagBankSender.PAYER_EMAIL,
            PagBankSender.PAYER_DOCUMENT);
  }

  /**
   * Sem prova, com a de outra conta, com a certa de outra mensagem e com a do mecanismo que não
   * está em vigor: a mesma resposta. A última é uma assinatura válida, com a chave configurada, e
   * seria aceita se um mecanismo valesse pelo outro.
   */
  @Test
  void aMessageWithoutProofIsRefusedAndWritesNothing(CapturedOutput output) throws SQLException {
    String message = message();
    String ofAnotherMessage = PROVIDER.digest(bytes("{}"));
    String ofAnother = new PagBankSender().digest(bytes(message));

    for (HttpResponse<String> refused :
        List.of(
            http.exchange("POST", PATH, Map.of("Content-Type", JSON), message),
            send(JSON, message, ofAnother),
            send(JSON, message, ofAnotherMessage),
            send(JSON, message, "0".repeat(64)),
            http.exchange(
                "POST",
                PATH,
                Map.of("Content-Type", JSON, SIGNATURE, PROVIDER.sign(bytes(message))),
                message))) {
      assertThat(refused.statusCode()).isEqualTo(401);
      ProblemDocument problem = ProblemDocument.of(refused);
      assertThat(problem.code()).isEqualTo("auth.authentication_required");
      assertThat(refused.body()).doesNotContain(order, payment.toString());
      assertThat(refused.headers().map()).doesNotContainKeys("set-cookie", "www-authenticate");
    }

    assertThat(announced()).isEmpty();
    assertThat(output)
        .doesNotContain(
            ofAnother,
            order,
            PagBankSender.PAYER_NAME,
            PagBankSender.PAYER_EMAIL,
            PagBankSender.PAYER_DOCUMENT);
  }

  /**
   * Uma sessão de verdade não dá autoridade nenhuma aqui. É o ataque que a proteção de CSRF evita
   * no resto da aplicação: o navegador da pessoa, levado a enviar esta mensagem, anexa o cookie
   * dela.
   *
   * <p>A sessão é a do próprio dono do pagamento, com o token de CSRF dela, e o teste antes confere
   * que ela abre o pagamento pela API. Se a cadeia deste endereço lesse a sessão, seria com esta
   * que a mensagem passaria. Um token de integração válido também não serve.
   */
  @Test
  void aSignedInOwnerHasNoAuthorityHere() throws SQLException {
    TestIdentityProvider identityProvider = TestIdentityProvider.shared();
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, owner);
    String ofThePayment =
        "/app/api/v1/organizations/%s/payments/%s".formatted(tenant.value(), payment.value());
    assertThat(browser.get(ofThePayment).statusCode())
        .as("the session is the one of who may see this payment")
        .isEqualTo(200);
    String csrfToken = browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();

    HttpResponse<String> withTheSession =
        browser.send("POST", PATH, Map.of(BrowserSession.CSRF_HEADER, csrfToken), message());
    HttpResponse<String> withABearerToken =
        http.exchange(
            "POST",
            PATH,
            Map.of(
                "Content-Type",
                JSON,
                "Authorization",
                "Bearer " + identityProvider.tokenWithScope("projects:read tasks:read")),
            message());

    for (HttpResponse<String> refused : List.of(withTheSession, withABearerToken)) {
      assertThat(refused.statusCode()).isEqualTo(401);
      assertThat(ProblemDocument.of(refused).code()).isEqualTo("auth.authentication_required");
      assertThat(refused.headers().map()).doesNotContainKeys("set-cookie", "www-authenticate");
    }
    assertThat(announced()).isEmpty();
    assertThat(stateOf()).containsExactly("PROCESSING");
    // A recusa não encerrou a sessão: um site de terceiros também não consegue isso.
    assertThat(browser.get(ofThePayment).statusCode()).isEqualTo(200);
  }

  /** Quem envia não consegue descobrir quais pagamentos existem. */
  @Test
  void aProvenMessageAboutNoPaymentIsAnsweredTheSame() throws SQLException {
    String message =
        new String(
            PagBankSender.orderPaid(order, UUID.randomUUID().toString()), StandardCharsets.UTF_8);

    HttpResponse<String> answer = send(JSON, message, PROVIDER.digest(bytes(message)));

    assertThat(answer.statusCode()).isEqualTo(204);
    assertThat(answer.body()).isEmpty();
    assertThat(announced()).isEmpty();
  }

  /**
   * O outro formato do provedor precisa da mesma prova. Com ou sem ela nada muda aqui, porque a
   * mensagem não diz de qual cobrança se trata.
   */
  @Test
  void aMessageAboutSomethingAfterTheSaleNeedsTheSameProofAndHasNoEffect(CapturedOutput output)
      throws SQLException {
    HttpResponse<String> unproven =
        http.exchange("POST", PATH, Map.of("Content-Type", FORM), AFTER_THE_SALE);
    HttpResponse<String> proven =
        send(FORM, AFTER_THE_SALE, PROVIDER.digest(bytes(AFTER_THE_SALE)));

    assertThat(unproven.statusCode()).isEqualTo(401);
    assertThat(proven.statusCode()).isEqualTo(204);
    assertThat(announced()).isEmpty();
    assertThat(stateOf()).containsExactly("PROCESSING");
    assertThat(output).doesNotContain("ABCDEF-123456");
  }

  /** O limite vale antes de a prova ser calculada sobre o corpo. */
  @Test
  void aBodyLargerThanTheLimitIsRefusedEvenProven() throws SQLException {
    String message = message() + " ".repeat(64 * 1024);

    HttpResponse<String> answer = send(JSON, message, PROVIDER.digest(bytes(message)));

    assertThat(answer.statusCode()).isEqualTo(413);
    assertThat(announced()).isEmpty();
  }

  /** Um método de um endereço exato. Tudo em volta continua tão fechado quanto antes. */
  @ParameterizedTest
  @CsvSource({
    "GET,    /webhooks/payments/pagbank",
    "PUT,    /webhooks/payments/pagbank",
    "DELETE, /webhooks/payments/pagbank",
    "OPTIONS,/webhooks/payments/pagbank",
    "POST,   /webhooks/payments/pagbank/",
    "POST,   /webhooks/payments/pagbank/other",
    "POST,   /webhooks/payments",
    "POST,   /webhooks/payments/simulated",
    "POST,   /webhooks"
  })
  void nothingElseIsReachableThere(String method, String path) throws SQLException {
    HttpResponse<String> answer =
        http.exchange(
            method,
            path,
            Map.of("Content-Type", JSON, DIGEST, PROVIDER.digest(bytes(message()))),
            message());

    assertThat(answer.statusCode()).isEqualTo(401);
    assertThat(answer.headers().map()).doesNotContainKeys("set-cookie", "allow");
    assertThat(announced()).isEmpty();
  }

  private String message() {
    return new String(PagBankSender.orderPaid(order, payment.toString()), StandardCharsets.UTF_8);
  }

  private static byte[] bytes(String message) {
    return message.getBytes(StandardCharsets.UTF_8);
  }

  private HttpResponse<String> send(String contentType, String message, String digest) {
    return http.exchange(
        "POST", PATH, Map.of("Content-Type", contentType, DIGEST, digest), message);
  }

  /** As cobranças que foram anotadas para o pagamento. */
  private List<String> announced() throws SQLException {
    return PaymentFixture.texts(
        "select provider_reference from public.payment_notifications where payment_id = ?",
        payment.value());
  }

  private List<String> stateOf() throws SQLException {
    return PaymentFixture.texts("select status from public.payments where id = ?", payment.value());
  }
}
