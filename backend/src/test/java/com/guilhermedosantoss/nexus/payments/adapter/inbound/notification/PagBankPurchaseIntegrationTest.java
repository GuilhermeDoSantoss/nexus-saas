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
import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.sql.SQLException;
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
class PagBankPurchaseIntegrationTest extends PagBankPurchaseJourney {

  private static final PagBankSender ACCOUNT = new PagBankSender();
  private static final PagBankLaboratory PAGBANK = laboratory(ACCOUNT);

  PagBankPurchaseIntegrationTest(@Value("${local.server.port}") int port) {
    super(port, PAGBANK, ACCOUNT);
  }

  @DynamicPropertySource
  static void thePagBankOfThisMachine(DynamicPropertyRegistry properties) {
    use(PAGBANK, ACCOUNT, properties);
  }

  @AfterAll
  static void thePagBankIsGone() {
    PAGBANK.close();
  }

  @BeforeEach
  void theBankApproves() {
    PAGBANK.answerCardsWith("PAID");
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

  /**
   * O débito vem desligado até o desafio do banco ser visto com a política de conteúdo da página
   * (GOV-22). Nem a compra nem a autenticação dele chegam ao provedor.
   */
  @Test
  void aDebitCardIsRefusedWithoutAskingTheProvider() throws SQLException {
    int before = PAGBANK.requested().size();

    for (HttpResponse<String> answer :
        List.of(
            send(SyntheticPayer.purchaseWithAuthenticatedCard("DEBIT_CARD")),
            openCardAuthentication())) {
      ProblemDocument refusal = ProblemDocument.of(answer);
      assertThat(refusal.status()).isEqualTo(422);
      assertThat(refusal.code()).isEqualTo("payment.method_unavailable");
    }
    assertThat(PAGBANK.requested()).hasSize(before);
    assertThat(PAGBANK.sessions()).isZero();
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
      HttpHeaders headers =
          new HttpProbe(port).exchange(method, page.path(), Map.of(), null).headers();

      assertThat(headers.allValues("Content-Security-Policy"))
          .containsExactly(
              page == StaticPage.CHECKOUT
                  ? PageResponseHeaders.CHECKOUT_CONTENT_SECURITY_POLICY
                  : PageResponseHeaders.CONTENT_SECURITY_POLICY);
      // Nada é observado enquanto o débito está desligado: a política é imposta.
      assertThat(headers.allValues("Content-Security-Policy-Report-Only")).isEmpty();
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
}
