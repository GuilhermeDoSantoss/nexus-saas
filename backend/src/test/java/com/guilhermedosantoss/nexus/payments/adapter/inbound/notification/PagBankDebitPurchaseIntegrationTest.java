package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.StaticPage;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PagBankLaboratory;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PlatformWrites;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.PublishedContract;
import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Uma compra por cartão de débito pelo PagBank ({@code PAY-09}), da abertura do 3DS ao PRO ativo,
 * contra um servidor local que responde na forma documentada ({@link PagBankLaboratory}).
 *
 * <p>O débito vem desligado no que é empacotado; aqui ele é ligado. O desafio do banco acontece
 * entre o navegador e o provedor e não passa por esta plataforma, então o que se prova é o que fica
 * deste lado: quem pode começar, o que vai no pedido, e que a autenticação não fica em lugar
 * nenhum.
 */
@IntegrationTest
@Import(PlatformWrites.Spans.class)
@TestPropertySource(
    properties = {
      PlatformWrites.TRACES_ON,
      PlatformWrites.EVERY_TRACE,
      "nexus.payments.pagbank.debit-card=true"
    })
@DirtiesContext
class PagBankDebitPurchaseIntegrationTest extends PagBankPurchaseJourney {

  private static final PagBankSender ACCOUNT = new PagBankSender();
  private static final PagBankLaboratory PAGBANK = laboratory(ACCOUNT);

  PagBankDebitPurchaseIntegrationTest(@Value("${local.server.port}") int port) {
    super(port, PAGBANK, ACCOUNT);
  }

  @DynamicPropertySource
  static void thePagBankOfThisMachine(DynamicPropertyRegistry properties) {
    use(PAGBANK, ACCOUNT, properties);
    properties.add("nexus.payments.pagbank.authentication-url", PAGBANK::address);
  }

  @AfterAll
  static void thePagBankIsGone() {
    PAGBANK.close();
  }

  @BeforeEach
  void theBankApprovesAndTheProviderAuthenticates() {
    PAGBANK.answerCardsWith("PAID");
    PAGBANK.authenticatesCards(true);
  }

  /**
   * Com o débito ligado, as origens que a confirmação do banco abre são observadas: a política da
   * página de contratação vai em modo somente-relatório, e o que ela não precisa continua recusado.
   * Toda outra página fica como estava ({@code GOV-20}, {@code GOV-22}).
   */
  @ParameterizedTest
  @EnumSource(StaticPage.class)
  void onlyThePolicyOfTheCheckoutIsObservedInsteadOfImposed(StaticPage page) {
    boolean checkout = page == StaticPage.CHECKOUT;
    for (String method : List.of("GET", "HEAD")) {
      HttpHeaders headers =
          new HttpProbe(port).exchange(method, page.path(), Map.of(), null).headers();

      assertThat(headers.allValues("Content-Security-Policy"))
          .containsExactly(
              checkout
                  ? PageResponseHeaders.CHECKOUT_OBSERVATION_POLICY
                  : PageResponseHeaders.CONTENT_SECURITY_POLICY);
      assertThat(headers.allValues("Content-Security-Policy-Report-Only"))
          .isEqualTo(
              checkout ? List.of(PageResponseHeaders.CHECKOUT_CONTENT_SECURITY_POLICY) : List.of());
    }
  }

  /** O meio aparece com a chave, como o crédito, e a página sabe que precisa de um cartão. */
  @Test
  void theDebitIsAmongTheOptionsWithTheKeyOfTheAccount() {
    JsonNode methods =
        JSON.readTree(owner.get(organization("/payment-options")).body()).get("methods");

    assertThat(methods).hasSize(3);
    assertThat(methods)
        .filteredOn(option -> option.get("method").asString().equals("DEBIT_CARD"))
        .singleElement()
        .satisfies(option ->
            assertThat(option.get("cardPublicKey").asString())
                .isEqualTo(SyntheticCardKey.KEY.value()));
  }

  /**
   * A sessão volta inteira, no formato do contrato e sem ser guardada pelo navegador; a aprovação
   * do banco não ativa nada, e só a consulta ativa. No fim, a sessão, a autenticação e o cartão são
   * procurados em todo lugar em que a plataforma escreve.
   */
  @Test
  void anAuthenticatedDebitActivatesThePlanOnlyAfterTheProviderIsAsked() throws SQLException {
    HttpResponse<String> opened = openCardAuthentication();

    assertThat(opened.statusCode()).as(opened.body()).isEqualTo(200);
    JsonNode session = JSON.readTree(opened.body());
    assertThat(
            PublishedContract.violationsOf(
                "POST", "/app/api/v1/organizations/{tenantId}/card-authentications", 200, session))
        .isEmpty();
    assertThat(session.get("session").asString()).isEqualTo(PagBankLaboratory.SESSION);
    assertThat(Instant.parse(session.get("expiresAt").asString()))
        .isEqualTo(PagBankLaboratory.SESSION_DEADLINE);
    assertThat(opened.headers().firstValue("Cache-Control").orElse("")).contains("no-store");

    HttpResponse<String> purchase =
        send(SyntheticPayer.purchaseWithAuthenticatedCard("DEBIT_CARD"));

    assertThat(purchase.statusCode()).as(purchase.body()).isEqualTo(202);
    JsonNode debit = JSON.readTree(purchase.body());
    String payment = debit.get("id").asString();
    assertThat(debit.get("method").asString()).isEqualTo("DEBIT_CARD");
    assertThat(debit.get("status").asString()).isEqualTo("PROCESSING");
    JsonNode asked = JSON.readTree(PAGBANK.requested().getLast()).at("/charges/0/payment_method");
    assertThat(asked.at("/authentication_method/id").asString())
        .isEqualTo(SyntheticPayer.AUTHENTICATION);

    checkNow(payment);
    await(() -> stored("status", payment).equals("CONFIRMED"));

    assertThat(plan()).isEqualTo("PRO");
    List<String> secret =
        List.of(
            PagBankLaboratory.SESSION,
            SyntheticPayer.AUTHENTICATION,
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
    // Sem isto, um lugar que não foi lido passaria como um lugar limpo.
    assertThat(written.logged()).contains(payment);
    assertThat(written.traced()).contains("/card-authentications");
    assertThat(written.measured()).contains("open_card_authentication");
  }

  /** O que falta ao débito é dito antes de existir um pagamento, e a organização continua livre. */
  @Test
  void aDebitWithoutTheAuthenticationChargesNothing() throws SQLException {
    int before = PAGBANK.requested().size();

    for (String purchase :
        List.of(
            SyntheticPayer.purchaseWithCard("DEBIT_CARD"),
            SyntheticPayer.purchaseWithAuthenticatedCard("DEBIT_CARD")
                .replace(SyntheticPayer.AUTHENTICATION, "4111111111111111"))) {
      ProblemDocument refusal = ProblemDocument.of(send(purchase));
      assertThat(refusal.status()).isEqualTo(400);
      assertThat(refusal.code()).isEqualTo("payment.card_authentication_required");
    }
    ProblemDocument without = ProblemDocument.of(buy("DEBIT_CARD"));
    assertThat(without.code()).isEqualTo("payment.card_required");

    assertThat(PAGBANK.requested()).hasSize(before);
    assertThat(PaymentFixture.of(tenant)).isEmpty();
    assertThat(written.logged()).doesNotContain("4111111111111111");
    assertThat(JSON.readTree(buy("PIX").body()).get("status").asString())
        .isEqualTo("AWAITING_PAYMENT");
  }

  /** A recusa do banco libera a organização na mesma hora, e ela pode pagar por outro meio. */
  @Test
  void aDeclinedDebitFreesTheOrganization() {
    PAGBANK.answerCardsWith("DECLINED");

    HttpResponse<String> refused = send(SyntheticPayer.purchaseWithAuthenticatedCard("DEBIT_CARD"));

    assertThat(JSON.readTree(refused.body()).get("status").asString()).isEqualTo("DECLINED");
    assertThat(plan()).isEqualTo("FREE");
    assertThat(JSON.readTree(buy("PIX").body()).get("status").asString())
        .isEqualTo("AWAITING_PAYMENT");
  }

  /**
   * Com o débito em análise, outro meio espera por ele, e recarregar a página devolve a mesma
   * cobrança sem pedir de novo o cartão nem a autenticação.
   */
  @Test
  void aDebitUnderAnalysisHoldsTheOrganizationAndIsResumedWithoutTheCard() {
    PAGBANK.answerCardsWith("IN_ANALYSIS");
    String payment =
        JSON.readTree(send(SyntheticPayer.purchaseWithAuthenticatedCard("DEBIT_CARD")).body())
            .get("id")
            .asString();
    int charges = PAGBANK.requested().size();

    ProblemDocument another = ProblemDocument.of(buy("PIX"));
    assertThat(another.status()).isEqualTo(409);
    assertThat(another.code()).isEqualTo("payment.in_progress");
    assertThat(JSON.readTree(buy("DEBIT_CARD").body()).get("id").asString()).isEqualTo(payment);
    assertThat(PAGBANK.requested()).hasSize(charges);
  }

  /** Sem a sessão não há débito, e os outros meios continuam: nada ficou pela metade. */
  @Test
  void aProviderThatOpensNoAuthenticationStopsOnlyTheDebit() throws SQLException {
    PAGBANK.authenticatesCards(false);

    ProblemDocument refusal = ProblemDocument.of(openCardAuthentication());

    assertThat(refusal.status()).isEqualTo(503);
    assertThat(refusal.code()).isEqualTo("payment.card_authentication_unavailable");
    assertThat(PaymentFixture.of(tenant)).isEmpty();
    assertThat(JSON.readTree(buy("PIX").body()).get("status").asString())
        .isEqualTo("AWAITING_PAYMENT");
  }

  /** Cada sessão é uma chamada ao provedor em nome da conta: sem o token CSRF, nenhuma é feita. */
  @Test
  void withoutTheCsrfTokenNothingIsOpened() {
    long before = PAGBANK.sessions();

    HttpResponse<String> refused =
        owner.send("POST", organization("/card-authentications"), Map.of(), null);

    assertThat(refused.statusCode()).isEqualTo(403);
    assertThat(PAGBANK.sessions()).isEqualTo(before);
  }
}
