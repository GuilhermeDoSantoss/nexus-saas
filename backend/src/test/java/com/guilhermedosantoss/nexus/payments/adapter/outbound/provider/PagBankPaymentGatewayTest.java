package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.PayerDocument;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * O adaptador do PagBank ({@code PAY-07}) contra um servidor local que responde como a documentação
 * oficial da API de Pedidos mostra. Nenhum teste daqui chama o provedor.
 *
 * <p><b>O que prova:</b> que o pedido tem a forma documentada e só um dado de quem paga; que cada
 * resposta documentada vira o que ela significa; e que tudo o que não se reconhece, inclusive uma
 * recusa sem explicação, é uma dúvida, nunca uma aprovação nem uma prova de que nada foi cobrado.
 *
 * <p><b>O que não prova:</b> que o provedor se comporta como a documentação dele diz. Isso é do
 * sandbox.
 */
@ExtendWith(OutputCaptureExtension.class)
class PagBankPaymentGatewayTest {

  private static final String TOKEN = "token-sintetico-de-teste";
  private static final String ORDER = "ORDE_3D560F48-E086-4F3C-A5A1-B7AB7BEACC2C";
  private static final String CODE =
      "00020101021226850014br.gov.bcb.pix2563api-h.pagseguro.com/pix/v2/SINTETICO-0F63EB5F";

  private static final Payer PAYER = Payer.identifiedBy(new PayerDocument("12345678909"));
  private static final Instant DEADLINE = Instant.parse("2026-12-31T15:00:00Z");
  private static final Payment PIX = payment(PaymentMethod.PIX, 4990);
  private static final Payment CARD = payment(PaymentMethod.CREDIT_CARD, 4990);
  private static final Payment DEBIT = payment(PaymentMethod.DEBIT_CARD, 4990);

  private static final Duration PATIENCE = Duration.ofSeconds(5);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final ExecutorService threads = Executors.newCachedThreadPool();
  private final HttpClient client = client();

  private HttpServer server;
  private volatile Responder responder;

  /** O que o servidor recebeu. */
  private record Request(
      String method, String path, String token, String key, String type, String body) {}

  private interface Responder {
    void respond(HttpExchange exchange) throws IOException;
  }

  @BeforeEach
  void aProviderOnThisMachine() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(threads);
    server.createContext(
        "/",
        exchange -> {
          requests.add(
              new Request(
                  exchange.getRequestMethod(),
                  exchange.getRequestURI().toString(),
                  exchange.getRequestHeaders().getFirst("Authorization"),
                  exchange.getRequestHeaders().getFirst("x-idempotency-key"),
                  exchange.getRequestHeaders().getFirst("Content-Type"),
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
          try (exchange) {
            responder.respond(exchange);
          }
        });
    server.start();
  }

  @AfterEach
  void theProviderIsGone() {
    server.stop(0);
    client.shutdownNow();
    threads.shutdownNow();
  }

  // ----------------------------------------------------------------------------- o pedido enviado

  /** Campo a campo, a forma de {@code POST /orders} com um Pix. */
  @Test
  void aPixIsAskedForInTheDocumentedForm() {
    answers(201, order(waiting()));

    gateway(Optional.of(URI.create("https://nexus.example.com/webhooks/payments/pagbank")))
        .requestCharge(PIX, PAYER);

    assertThat(requests).hasSize(1);
    Request sent = requests.getFirst();
    assertThat(sent.method()).isEqualTo("POST");
    assertThat(sent.path()).isEqualTo("/orders");
    assertThat(sent.token()).isEqualTo("Bearer " + TOKEN);
    assertThat(sent.type()).isEqualTo("application/json");
    assertThat(JSON.readTree(sent.body()))
        .isEqualTo(
            JSON.readTree(
                """
                {
                  "reference_id": "%1$s",
                  "customer": {"tax_id": "12345678909"},
                  "charges": [
                    {
                      "reference_id": "%1$s",
                      "description": "Nexus PRO, 30 dias",
                      "amount": {"value": 4990, "currency": "BRL"},
                      "payment_method": {
                        "type": "PIX",
                        "pix": {"expiration_date": "2026-12-31T15:00:00Z"}
                      }
                    }
                  ],
                  "notification_urls": ["https://nexus.example.com/webhooks/payments/pagbank"]
                }
                """
                    .formatted(PIX.id())));
  }

  /** Sem um endereço público, o provedor não é avisado de endereço nenhum. */
  @Test
  void withoutAPublicAddressNoneIsSent() {
    answers(201, order(waiting()));

    gateway().requestCharge(PIX, PAYER);

    assertThat(JSON.readTree(requests.getFirst().body()).has("notification_urls")).isFalse();
  }

  /**
   * A mesma para o mesmo pagamento, e outra para outro: é dela que depende não cobrar duas vezes.
   */
  @Test
  void theIdempotencyKeyIsOfThePayment() {
    answers(201, order(waiting()));
    Payment another = payment(PaymentMethod.PIX, 4990);

    gateway().requestCharge(PIX, PAYER);
    gateway().requestCharge(PIX, PAYER);
    gateway().requestCharge(another, PAYER);

    assertThat(requests)
        .extracting(Request::key)
        .containsExactly(keyOf(PIX), keyOf(PIX), keyOf(another))
        .allSatisfy(key -> assertThat(key).matches("[0-9a-f]{32}"));
  }

  /**
   * PAY-08, campo a campo: à vista, cobrado na hora, sem guardar o cartão no provedor, e com o nome
   * do portador onde a referência do endpoint o declara.
   */
  @Test
  void aCreditCardIsChargedInTheDocumentedForm() {
    answers(201, orderOf(CARD, charge(CARD.id(), "PAID", 4990, 4990, 0)));

    gateway().requestCharge(CARD, SyntheticPayer.WITH_CARD);

    assertThat(requests).hasSize(1);
    Request sent = requests.getFirst();
    assertThat(sent.path()).isEqualTo("/orders");
    assertThat(sent.key()).isEqualTo(keyOf(CARD));
    assertThat(JSON.readTree(sent.body()))
        .isEqualTo(
            JSON.readTree(
                """
                {
                  "reference_id": "%1$s",
                  "customer": {"tax_id": "%2$s"},
                  "charges": [
                    {
                      "reference_id": "%1$s",
                      "description": "Nexus PRO, 30 dias",
                      "amount": {"value": 4990, "currency": "BRL"},
                      "payment_method": {
                        "type": "CREDIT_CARD",
                        "installments": 1,
                        "capture": true,
                        "card": {
                          "encrypted": "%3$s",
                          "store": false,
                          "holder": {"name": "%4$s"}
                        }
                      }
                    }
                  ]
                }
                """
                    .formatted(
                        CARD.id(),
                        SyntheticPayer.CPF,
                        SyntheticPayer.ENCRYPTED_CARD,
                        SyntheticPayer.CARD_HOLDER)));
  }

  /**
   * PAY-09: no débito vai a autenticação do portador, e não vão o parcelamento nem a captura, que o
   * provedor documenta como indisponíveis neste meio.
   */
  @Test
  void anAuthenticatedDebitIsChargedInTheDocumentedForm() {
    answers(201, orderOf(DEBIT, charge(DEBIT.id(), "PAID", 4990, 4990, 0)));

    ChargeOutcome outcome = charging().requestCharge(DEBIT, SyntheticPayer.AUTHENTICATED);

    assertThat(outcome).as("only the reading activates a plan").isEqualTo(inProgress());
    assertThat(requests).hasSize(1);
    Request sent = requests.getFirst();
    assertThat(sent.path()).isEqualTo("/orders");
    assertThat(sent.key()).isEqualTo(keyOf(DEBIT));
    assertThat(JSON.readTree(sent.body()))
        .isEqualTo(
            JSON.readTree(
                """
                {
                  "reference_id": "%1$s",
                  "customer": {"tax_id": "%2$s"},
                  "charges": [
                    {
                      "reference_id": "%1$s",
                      "description": "Nexus PRO, 30 dias",
                      "amount": {"value": 4990, "currency": "BRL"},
                      "payment_method": {
                        "type": "DEBIT_CARD",
                        "card": {
                          "encrypted": "%3$s",
                          "store": false,
                          "holder": {"name": "%4$s"}
                        },
                        "authentication_method": {"type": "THREEDS", "id": "%5$s"}
                      }
                    }
                  ]
                }
                """
                    .formatted(
                        DEBIT.id(),
                        SyntheticPayer.CPF,
                        SyntheticPayer.ENCRYPTED_CARD,
                        SyntheticPayer.CARD_HOLDER,
                        SyntheticPayer.AUTHENTICATION)));
  }

  /** Saber onde se autentica um cartão é o que põe o débito à venda, e mais nada muda. */
  @Test
  void theDebitIsOfferedWhereItsHolderCanBeAuthenticated() {
    assertThat(withDebit().methods())
        .containsExactlyInAnyOrder(
            PaymentMethod.PIX, PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD);
    for (PaymentMethod method : PaymentMethod.values()) {
      assertThat(withDebit().needsCard(method)).isEqualTo(gateway().needsCard(method));
    }
  }

  /** Um débito sem autenticação seria recusado lá; aqui é um defeito de quem chama. */
  @Test
  void aDebitWithoutTheAuthenticationIsNotSent() {
    for (Payer payer : List.of(PAYER, SyntheticPayer.WITH_CARD)) {
      assertThatIllegalArgumentException().isThrownBy(() -> charging().requestCharge(DEBIT, payer));
    }
    assertThat(requests).isEmpty();
  }

  /**
   * Onde o débito não é oferecido, ele chegar até aqui seria um defeito de quem chama. O motivo é
   * conferido porque ele também seria recusado mais adiante.
   */
  @Test
  void aDebitCardIsNotChargedAndNoCardIsChargedWithoutOne() {
    PagBankPaymentGateway gateway = gateway();

    assertThat(gateway.methods())
        .containsExactlyInAnyOrder(PaymentMethod.PIX, PaymentMethod.CREDIT_CARD);
    assertThat(gateway.needsCard(PaymentMethod.CREDIT_CARD)).isTrue();
    assertThat(gateway.needsCard(PaymentMethod.DEBIT_CARD)).isTrue();
    assertThat(gateway.needsCard(PaymentMethod.PIX)).isFalse();
    assertThatIllegalArgumentException()
        .isThrownBy(() -> gateway.requestCharge(DEBIT, SyntheticPayer.AUTHENTICATED))
        .withMessageContaining("does not charge by this method");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> gateway.requestCharge(CARD, PAYER))
        .withMessage("There is no card to charge");
    assertThat(requests).isEmpty();
  }

  @Test
  void itsPaymentsAreStoredAsOfPagBank() {
    assertThat(gateway().provider()).isEqualTo(PaymentProvider.PAGBANK);
    assertThat(gateway().environment()).isEqualTo(PaymentEnvironment.SANDBOX);
  }

  // ------------------------------------------------------------------------ o pedido criado

  /** A resposta documentada. O prazo vale o mesmo com Z ou com o deslocamento de Brasília. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "2026-12-31T15:00:00Z",
        "2026-12-31T12:00:00.000-03:00",
        "2026-12-31T12:00:00-03:00"
      })
  void aCreatedPixWaitsForThePayer(String deadline) {
    answers(201, order(waiting().replace("@DEADLINE", deadline)));

    assertThat(gateway().requestCharge(PIX, PAYER))
        .isEqualTo(
            new ChargeOutcome.AwaitingPayer(
                new ProviderReference(ORDER), new PixCode(CODE), DEADLINE));
  }

  @Test
  void aRefusedPixIsDeclinedAndKeepsItsReference() {
    answers(201, order(charge(PIX.id(), "DECLINED", 4990, 0, 0)));

    assertThat(gateway().requestCharge(PIX, PAYER))
        .isEqualTo(new ChargeOutcome.Declined(Optional.of(new ProviderReference(ORDER))));
  }

  /**
   * O pedido existe, mas o que ele diz não basta para concluir nada. A referência é guardada e a
   * reconciliação pergunta: nem um pagamento já feito é aceito daqui.
   */
  @ParameterizedTest
  @ValueSource(strings = {"PAID", "AUTHORIZED", "IN_ANALYSIS", "CANCELED", "SOMETHING_NEW", ""})
  void anotherStatusIsVerifiedLater(String status) {
    answers(201, order(charge(PIX.id(), status, 4990, 0, 0)));

    assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(inProgress());
  }

  /** O que falta no Pix que espera por quem paga, e o que seria perigoso entregar a ele. */
  @Test
  void aPixThatCannotBePaidAsAgreedIsNotOfferedToThePayer(CapturedOutput output) {
    String complete = order(waiting());
    for (String answer :
        List.of(
            complete.replace("\"text\": \"" + CODE + "\"", "\"text\": \"\""),
            complete.replace("\"qr_code\"", "\"qr_codes\""),
            complete.replace("@DEADLINE", "amanhã"),
            complete.replace("\"expiration_date\"", "\"expires\""))) {
      answers(201, answer);
      assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(inProgress());
    }
    assertThat(output).doesNotContain("another amount");

    for (String answer :
        List.of(
            complete.replace("\"value\": 4990", "\"value\": 4991"),
            complete.replace("\"value\": 4990", "\"value\": 49.90"),
            complete.replace("\"value\": 4990", "\"value\": \"4990\""),
            complete.replace("\"BRL\"", "\"USD\""))) {
      answers(201, answer);
      assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(inProgress());
    }
    assertThat(output).contains("asks for another amount for payment " + PIX.id());
  }

  // ------------------------------------------------------------------------- o cartão de crédito

  /**
   * Nem aprovado ele confirma nada daqui: a resposta de uma criação só diz que a cobrança existe, e
   * quem confirma é a consulta. Em análise, idem.
   */
  @ParameterizedTest
  @ValueSource(strings = {"PAID", "AUTHORIZED", "IN_ANALYSIS", "WAITING", "SOMETHING_NEW"})
  void anAcceptedCardIsConfirmedLater(String status) {
    answers(201, orderOf(CARD, charge(CARD.id(), status, 4990, 4990, 0)));

    assertThat(gateway().requestCharge(CARD, SyntheticPayer.WITH_CARD)).isEqualTo(inProgress());
  }

  /**
   * O motivo do banco fica no log, pelo código, e não sai dele: numa resposta, serviria a quem
   * testa cartões roubados. O texto que o acompanha não é repetido nem ali.
   */
  @Test
  void aRefusedCardIsDeclinedAndTheReasonStaysInTheLog(CapturedOutput output) {
    answers(
        201,
        orderOf(CARD, charge(CARD.id(), "DECLINED", 4990, 0, 0))
            .replace("\"20000\"", "\"10002\"")
            .replace("SUCESSO", "texto livre do banco"));

    assertThat(gateway().requestCharge(CARD, SyntheticPayer.WITH_CARD))
        .isEqualTo(new ChargeOutcome.Declined(Optional.of(new ProviderReference(ORDER))));
    assertThat(output)
        .contains("INFO", "Charge " + ORDER + " was declined at the provider, reason 10002")
        .doesNotContain("texto livre do banco");
  }

  /** Um código sem a forma documentada poderia trazer qualquer coisa. */
  @ParameterizedTest
  @ValueSource(strings = {"\"Jose Silva\"", "10002", "null", "\"100021\"", "\"1000\"", "{}"})
  void aReasonWithoutTheDocumentedFormIsNotRepeated(String code, CapturedOutput output) {
    answers(
        200, orderOf(CARD, charge(CARD.id(), "DECLINED", 4990, 0, 0)).replace("\"20000\"", code));

    assertThat(find()).isEqualTo(new ChargeObservation.Declined(CARD.id()));
    assertThat(output)
        .contains("Charge " + ORDER + " was declined at the provider, reason unknown")
        .doesNotContain("Jose Silva");
  }

  /** A consulta de uma cobrança por cartão, com o que o provedor devolve dele. */
  @Test
  void aPaidCardIsConfirmedByAsking() {
    answers(200, orderOf(CARD, charge(CARD.id(), "PAID", 4990, 4990, 0)));

    assertThat(find())
        .isEqualTo(
            new ChargeObservation.Paid(
                new ReceivedMoney(CARD.id(), new ProviderReference(ORDER), Money.brl(4990))));
  }

  // --------------------------------------------------------------------- a chave dos cartões

  @Test
  void theKeyOfTheCardsIsReadFromTheAccount(CapturedOutput output) {
    answers(200, key(SyntheticCardKey.KEY.value()));

    assertThat(gateway().cardPublicKey()).contains(SyntheticCardKey.KEY);
    assertThat(requests).hasSize(1);
    Request sent = requests.getFirst();
    assertThat(sent.method()).isEqualTo("GET");
    assertThat(sent.path()).isEqualTo("/public-keys/card");
    assertThat(sent.token()).isEqualTo("Bearer " + TOKEN);
    assertThat(output).doesNotContain("WARN").doesNotContain("ERROR");
  }

  /** Um cartão cifrado com uma chave fraca ou errada seria recusado, ou poderia ser aberto. */
  @Test
  void aKeyThatCannotProtectACardIsNotUsed(CapturedOutput output) {
    for (String answer :
        List.of(
            "",
            "{}",
            "[]",
            "{\"public_key\": null}",
            key("nao-e-uma-chave"),
            key(SyntheticCardKey.ofBits("RSA", 1024)),
            key(SyntheticCardKey.KEY.value()) + "{}")) {
      answers(200, answer);
      assertThat(gateway().cardPublicKey()).as(answer).isEmpty();
    }
    assertThat(output.getOut().split("The provider answered a key that cannot protect a card", -1))
        .hasSize(8);
    assertThat(output).contains("ERROR").doesNotContain("nao-e-uma-chave");
  }

  /** Uma conta em que ninguém criou a chave responde 404, e só alguém pode criá-la. */
  @ParameterizedTest
  @ValueSource(ints = {302, 404, 409, 500, 503})
  void withoutAnAnswerThereIsNoKey(int status, CapturedOutput output) {
    answers(status, key(SyntheticCardKey.KEY.value()));

    assertThat(gateway().cardPublicKey()).isEmpty();
    assertThat(output)
        .contains("WARN")
        .contains(
            "The provider answered HTTP " + status + " when asked for the key that protects cards")
        .doesNotContain("ERROR");
  }

  @Test
  void aRefusedCredentialAlsoHidesTheKey(CapturedOutput output) {
    answers(401, "");

    assertThat(gateway().cardPublicKey()).isEmpty();
    assertThat(output)
        .contains("ERROR", "The provider refused the credential of this installation: HTTP 401")
        .doesNotContain("when asked for the key");
  }

  @Test
  void aSilentProviderHasNoKey(CapturedOutput output) {
    responder = exchange -> pause(Duration.ofSeconds(2));

    assertThat(gateway(address(), Duration.ofMillis(200)).cardPublicKey()).isEmpty();
    assertThat(output)
        .contains("WARN", "The provider did not answer when asked for the key that protects cards");
  }

  // --------------------------------------------------------------- a autenticação do portador

  /** PAY-09: outro endereço, sem corpo, e um prazo em milissegundos, como só ali. */
  @Test
  void theSessionIsOpenedInTheDocumentedForm(CapturedOutput output) {
    answers(200, session("\"eyJzZXNzYW8=\"", "1798902000123"));

    assertThat(withDebit().openCardAuthentication())
        .contains(
            new CardAuthenticationSession(
                "eyJzZXNzYW8=", Instant.parse("2027-01-02T15:00:00.123Z")));
    assertThat(requests)
        .containsExactly(
            new Request(
                "POST", "/checkout-sdk/sessions", "Bearer " + TOKEN, null, "application/json", ""));
    assertThat(output).doesNotContain("WARN").doesNotContain("ERROR");
  }

  /** Uma sessão que não é uma deixaria a página falhar na frente do cliente, sem explicação. */
  @Test
  void whatIsNotASessionIsNotHandedToThePage(CapturedOutput output) {
    List<String> answers =
        List.of(
            "",
            "{}",
            "[]",
            session("null", "1798902000123"),
            session("\"\"", "1798902000123"),
            session("\"tem espaco\"", "1798902000123"),
            session("12345", "1798902000123"),
            session("\"segredo\"", "null"),
            session("\"segredo\"", "\"1798902000123\""),
            session("\"segredo\"", "1798902000.123"),
            session("\"segredo\"", "99999999999999999999"),
            "{\"session\": \"segredo\"}",
            session("\"segredo\"", "1798902000123") + "{}");
    for (String answer : answers) {
      answers(200, answer);
      assertThat(withDebit().openCardAuthentication()).as(answer).isEmpty();
    }
    assertThat(
            output
                .getOut()
                .split("The provider answered a session that cannot authenticate a card", -1))
        .hasSize(answers.size() + 1);
    assertThat(output).contains("ERROR").doesNotContain("segredo");
  }

  /** O 400 é a única recusa que ele documenta, e não diz por quê. */
  @ParameterizedTest
  @ValueSource(ints = {302, 400, 404, 429, 500, 503})
  void aRefusedSessionIsNoSession(int status, CapturedOutput output) {
    answers(status, session("\"segredo\"", "1798902000123"));

    assertThat(withDebit().openCardAuthentication()).isEmpty();
    assertThat(output)
        .contains("WARN")
        .contains("The provider answered HTTP " + status + " when asked to authenticate a card")
        .doesNotContain("ERROR")
        .doesNotContain("segredo");
  }

  @Test
  void aRefusedCredentialAlsoHidesTheSession(CapturedOutput output) {
    answers(401, "");

    assertThat(withDebit().openCardAuthentication()).isEmpty();
    assertThat(output)
        .contains("ERROR", "The provider refused the credential of this installation: HTTP 401")
        .doesNotContain("when asked to authenticate");
  }

  /** O pedido não é repetido: quem decide tentar de novo é quem está comprando. */
  @Test
  void aSilentProviderOpensNoSession(CapturedOutput output) {
    responder = exchange -> pause(Duration.ofSeconds(2));

    assertThat(withDebit(Duration.ofMillis(200)).openCardAuthentication()).isEmpty();
    assertThat(requests).hasSize(1);
    assertThat(output)
        .contains("WARN", "The provider did not answer when asked to authenticate a card");
  }

  /** O caso de uso pergunta antes se o débito é oferecido; chegar aqui é um defeito. */
  @Test
  void whereDebitIsNotOfferedNoSessionIsAskedFor() {
    assertThatThrownBy(() -> gateway().openCardAuthentication())
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("No card is authenticated where debit is not offered");
    assertThat(requests).isEmpty();
  }

  /** O pedido é nosso, mas não mostra a cobrança, ou mostra mais de uma. */
  @Test
  void ourOrderWithoutOneChargeIsVerifiedLater() {
    for (String charges :
        List.of(
            "",
            charge(PIX.id(), "DECLINED", 4990, 0, 0)
                + ","
                + charge(PIX.id(), "WAITING", 4990, 0, 0))) {
      answers(201, order(charges));
      assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(inProgress());
    }
  }

  /** Basta um dos dois lugares dizer de quem é, desde que o outro não diga outra coisa. */
  @Test
  void theOrderOrItsChargeSaysWhoseItIs() {
    String complete = order(waiting());
    for (String answer :
        List.of(
            complete.replaceFirst("\"reference_id\"", "\"reference\""),
            order(waiting().replace("\"reference_id\"", "\"reference\"")),
            order(waiting().replace("\"" + PIX.id() + "\"", "null")))) {
      answers(201, answer);
      assertThat(gateway().requestCharge(PIX, PAYER))
          .as(answer)
          .isInstanceOf(ChargeOutcome.AwaitingPayer.class);
    }
  }

  /**
   * A referência gravada num pagamento é definitiva. A de um pedido que não prova ser dele o
   * prenderia para sempre a uma cobrança que nunca vai decidi-lo, então ela só vai para o log, para
   * quem opera.
   */
  @Test
  void anOrderThatDoesNotProveToBeOursIsNotKept(CapturedOutput output) {
    String ours = PIX.id().toString();
    String complete = order(waiting());
    for (String answer :
        List.of(
            complete.replace(ours, PaymentId.generate().toString()),
            complete.replace(ours, "outra-referencia"),
            complete.replace("\"reference_id\"", "\"reference\""),
            order(charge(PaymentId.generate(), "WAITING", 4990, 0, 0)),
            order(waiting().replace(ours, "outra-referencia")),
            order(waiting()).replaceFirst(ours, PaymentId.generate().toString()))) {
      answers(201, answer);
      assertThat(gateway().requestCharge(PIX, PAYER))
          .as(answer)
          .isEqualTo(new ChargeOutcome.Unknown());
    }
    assertThat(output).contains("ERROR", "order " + ORDER + ", which does not prove to be of it");
  }

  /** Sem mudar nada para quem paga: o prazo que vale é o do provedor. Só fica registrado. */
  @ParameterizedTest
  @CsvSource({
    "2026-12-31T15:00:59Z, false",
    "2026-12-31T14:59:01Z, false",
    "2026-12-31T15:01:01Z, true",
    "2026-12-31T14:58:59Z, true",
    // Um fuso trocado: o código nasceria vencido.
    "2026-12-31T12:00:00Z, true",
  })
  void anotherDeadlineIsNoticed(String deadline, boolean noticed, CapturedOutput output) {
    answers(201, order(waiting().replace("@DEADLINE", deadline)));

    assertThat(gateway().requestCharge(PIX, PAYER))
        .isEqualTo(
            new ChargeOutcome.AwaitingPayer(
                new ProviderReference(ORDER), new PixCode(CODE), Instant.parse(deadline)));
    assertThat(output.toString().contains("set another deadline for payment " + PIX.id()))
        .isEqualTo(noticed);
  }

  /** Um sucesso que não diz qual pedido foi criado: ele pode existir, e ninguém sabe qual é. */
  @Test
  void aSuccessWithoutTheOrderIsADoubt() {
    String complete = order(waiting());
    for (String answer :
        List.of(
            "",
            "<html>ok</html>",
            "[]",
            "null",
            "{}",
            complete.replace(ORDER, "CHAR_114DB991-F5EA-496A-8D2C-4497F53CED22"),
            complete.replace(ORDER, "ORDE_/../charges"),
            complete.replace("\"id\": \"" + ORDER + "\"", "\"id\": 7"),
            complete.replace(
                "\"id\": \"" + ORDER + "\"", "\"id\": \"" + ORDER + "\", \"id\": \"ORDE_OUTRO\""),
            complete + "{}")) {
      answers(201, answer);
      assertThat(gateway().requestCharge(PIX, PAYER))
          .as(answer)
          .isEqualTo(new ChargeOutcome.Unknown());
    }
  }

  // ------------------------------------------------------------------------------------ as recusas

  /** Os códigos documentados que vêm antes de qualquer cobrança provam que não há nenhuma. */
  @ParameterizedTest
  @CsvSource({
    "400, 40001",
    "400, 40002",
    "400, 40003",
    "400, 40004",
    "400, 40010",
    "400, 40011",
    // O limite de uso é documentado com os dois status.
    "429, 40004",
  })
  void aDocumentedRefusalProvesThatNothingWasCreated(
      int status, String code, CapturedOutput output) {
    answers(status, refusal(code));

    assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.NotCreated());
    assertThat(output)
        .contains(
            "The provider refused the charge of payment "
                + PIX.id()
                + ": ["
                + code
                + " customer.tax_id]");
  }

  /**
   * Um erro nos dados do pedido, como um documento que o provedor não aceita, pode vir sem código,
   * só com o nome do motivo. Sem isso, quem errou o documento esperaria meia hora para corrigir.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "required_parameter",
        "invalid_parameter",
        "parameter_unknow",
        "rate_limit",
        "pix_key_not_found",
        "open_finance_unsupported"
      })
  void aRefusalMayBringOnlyTheNameOfTheReason(String reason, CapturedOutput output) {
    answers(400, namedRefusal("", reason));
    assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.NotCreated());

    answers(400, namedRefusal("\"code\": null, ", reason));
    assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.NotCreated());

    assertThat(output.toString().lines().filter(line -> line.contains("refused the charge")))
        .hasSize(2)
        .allSatisfy(
            line -> assertThat(line).endsWith(PIX.id() + ": [" + reason + " customer.tax_id]"));
  }

  /** O nome só vale na falta do código, e só quando é um dos que provam que nada foi criado. */
  @Test
  void theNameOfTheReasonDoesNotReplaceTheCode() {
    for (String body :
        List.of(
            namedRefusal("\"code\": \"40005\", ", "invalid_parameter"),
            namedRefusal("\"code\": \"\", ", "invalid_parameter"),
            namedRefusal("\"code\": 40002, ", "invalid_parameter"),
            namedRefusal("", "idempotency_key_in_use"),
            namedRefusal("", "invalid_value"),
            namedRefusal("", ""),
            namedRefusal("", "invalid_parameter").replace("\"error\"", "\"erro\""))) {
      answers(400, body);
      assertThat(gateway().requestCharge(PIX, PAYER))
          .as(body)
          .isEqualTo(new ChargeOutcome.Unknown());
    }
  }

  /** Quem investiga uma recusa desconhecida lê o motivo, mas nunca um texto livre do provedor. */
  @Test
  void theReasonOfAnUnknownRefusalIsNoticed(CapturedOutput output) {
    String doubt = "The provider answered HTTP 400 for the charge of payment " + PIX.id() + ": ";

    answers(400, refusal("49999"));
    gateway().requestCharge(PIX, PAYER);
    assertThat(output).contains(doubt + "[49999 customer.tax_id]");

    answers(400, namedRefusal("", "invalid_value"));
    gateway().requestCharge(PIX, PAYER);
    assertThat(output).contains(doubt + "[invalid_value customer.tax_id]");

    for (String hostile :
        List.of("Jose Silva", "12345678909", "invalid 12345678909", "x".repeat(200_000))) {
      answers(400, refusal(hostile));
      gateway().requestCharge(PIX, PAYER);
      answers(400, namedRefusal("", hostile));
      gateway().requestCharge(PIX, PAYER);
    }
    assertThat(output.toString().lines().filter(line -> line.endsWith("[? customer.tax_id]")))
        .hasSize(8);
    assertThat(output).doesNotContain("Jose").doesNotContain("12345678909");
  }

  /** Só o que tem a forma do nome de um campo: o resto é texto do provedor, e fica fora do log. */
  @Test
  void onlyTheNameOfAFieldIsRepeatedFromARefusal(CapturedOutput output) {
    for (String name :
        List.of(
            "Jose Silva",
            "12345678909",
            "customer.tax_id 12345678909",
            "customer.tax_id=123",
            "customer[123456789]",
            // Perto do maior corpo que é lido, para um nome hostil não prender o processador.
            "x".repeat(200_000),
            "a.".repeat(100_000))) {
      answers(400, refusal("40002").replace("customer.tax_id", name));
      assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.NotCreated());
    }
    assertThat(output.toString().lines().filter(line -> line.contains("refused the charge")))
        .hasSize(7)
        .allSatisfy(line -> assertThat(line).endsWith(PIX.id() + ": [40002]"));

    answers(400, refusal("40002").replace("customer.tax_id", "charges[0].payment_method.pix"));
    gateway().requestCharge(PIX, PAYER);
    assertThat(output).contains(": [40002 charges[0].payment_method.pix]");
  }

  /**
   * Uma recusa que não se reconhece não libera a organização para comprar de novo. A primeira delas
   * é a chave de idempotência já usada: um pedido deste pagamento pode existir. Uma em que só um
   * dos erros diz o motivo também não: o outro pode ser justamente esse.
   */
  @Test
  void aRefusalThatProvesNothingIsADoubt() {
    record Refusal(int status, String body) {}

    for (Refusal refusal :
        List.of(
            new Refusal(409, refusal("40005")),
            new Refusal(400, refusal("40005")),
            new Refusal(400, refusal("40002", "40005")),
            new Refusal(400, refusal("49999")),
            new Refusal(400, refusal("40002").replace("\"code\"", "\"codigo\"")),
            new Refusal(400, refusal("40002", "?").replace("\"code\": \"?\"", "\"code\": null")),
            new Refusal(400, "{\"error_messages\": []}"),
            new Refusal(400, "{}"),
            new Refusal(400, "<html>Bad Request</html>"),
            new Refusal(400, ""),
            new Refusal(404, refusal("40002")),
            new Refusal(409, refusal("40009")),
            new Refusal(429, ""),
            new Refusal(429, refusal("49999")),
            new Refusal(500, refusal("40002")),
            new Refusal(503, ""),
            new Refusal(302, ""))) {
      answers(refusal.status(), refusal.body());
      assertThat(gateway().requestCharge(PIX, PAYER))
          .as(refusal.toString())
          .isEqualTo(new ChargeOutcome.Unknown());
    }
  }

  /** Nada foi processado, e nenhuma compra passa até alguém corrigir: é um erro no log. */
  @ParameterizedTest
  @ValueSource(ints = {401, 403})
  void aRefusedCredentialCallsTheOperation(int status, CapturedOutput output) {
    answers(status, "");

    assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.NotCreated());
    assertThat(output)
        .contains("ERROR")
        .contains("The provider refused the credential of this installation: HTTP " + status);
  }

  // --------------------------------------------------------------------------- a rede e os limites

  @Test
  void aConnectionThatDidNotOpenProvesThatNothingWasSent() throws IOException {
    int nobody;
    try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      nobody = closed.getLocalPort();
    }

    PagBankPaymentGateway gateway = gateway(URI.create("http://127.0.0.1:" + nobody), PATIENCE);

    assertThat(gateway.requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.NotCreated());
    assertThat(gateway.findCharge(new ProviderReference(ORDER)))
        .isEqualTo(new ChargeObservation.Unknown());
  }

  /**
   * Um provedor que nem aceita a conexão no prazo também não recebeu nada. A fila de conexões do
   * servidor fica cheia, e o Linux passa a ignorar as novas, como faria um servidor fora de
   * alcance.
   */
  @Test
  @Timeout(30)
  void aConnectionThatTookTooLongProvesThatNothingWasSent() throws IOException {
    List<SocketChannel> ahead = new ArrayList<>();
    try (ServerSocket full = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      for (int caller = 0; caller < 8; caller++) {
        SocketChannel channel = SocketChannel.open();
        channel.configureBlocking(false);
        channel.connect(full.getLocalSocketAddress());
        ahead.add(channel);
      }

      assertThat(
              gateway(URI.create("http://127.0.0.1:" + full.getLocalPort()), PATIENCE)
                  .requestCharge(PIX, PAYER))
          .isEqualTo(new ChargeOutcome.NotCreated());
    } finally {
      for (SocketChannel channel : ahead) {
        channel.close();
      }
    }
  }

  /**
   * Uma conexão segura recusada também é uma dúvida. No TLS 1.3 o servidor pode recusar depois de
   * já ter recebido o pedido, e aqui os dois casos chegam com o mesmo erro.
   */
  @Test
  @Timeout(30)
  void aRefusedSecureConnectionIsADoubt() throws Exception {
    // Um alerta de TLS: nível fatal, handshake_failure.
    byte[] refusal = {0x15, 0x03, 0x03, 0x00, 0x02, 0x02, 0x28};
    try (ServerSocket secure = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
      threads.execute(() -> {
        try (Socket caller = secure.accept()) {
          assertThat(caller.getInputStream().read(new byte[16 * 1024])).isPositive();
          caller.getOutputStream().write(refusal);
          caller.getOutputStream().flush();
          pause(Duration.ofMillis(500));
        } catch (IOException closed) {
          return;
        }
      });

      assertThat(
              gateway(URI.create("https://127.0.0.1:" + secure.getLocalPort()), PATIENCE)
                  .requestCharge(PIX, PAYER))
          .isEqualTo(new ChargeOutcome.Unknown());
    }
  }

  /** O provedor recebeu o pedido e a conexão caiu: ele pode ter cobrado. E não se repete. */
  @Test
  @Timeout(30)
  void aConnectionThatFellIsADoubtAndTheRequestIsNotRepeated() throws Exception {
    List<Integer> connections = new CopyOnWriteArrayList<>();
    try (ServerSocket falls = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
      threads.execute(() -> {
        while (!falls.isClosed()) {
          try (Socket caller = falls.accept()) {
            connections.add(caller.getPort());
            int read = caller.getInputStream().read(new byte[16 * 1024]);
            assertThat(read).isPositive();
          } catch (IOException closed) {
            return;
          }
        }
      });

      assertThat(
              gateway(URI.create("http://127.0.0.1:" + falls.getLocalPort()), PATIENCE)
                  .requestCharge(PIX, PAYER))
          .isEqualTo(new ChargeOutcome.Unknown());
      assertThat(connections).hasSize(1);
    }
  }

  /** Um provedor mudo, e um que começa a responder e não termina: os dois acabam no mesmo prazo. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @Timeout(30)
  void aSlowProviderIsNotWaitedFor(boolean startsAnswering) {
    responder =
        exchange -> {
          if (startsAnswering) {
            exchange.sendResponseHeaders(201, 1000);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
          }
          pause(Duration.ofSeconds(20));
        };
    PagBankPaymentGateway gateway = gateway(address(), Duration.ofMillis(700));
    long start = System.nanoTime();

    assertThat(gateway.requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.Unknown());
    assertThat(gateway.findCharge(new ProviderReference(ORDER)))
        .isEqualTo(new ChargeObservation.Unknown());

    assertThat(Duration.ofNanos(System.nanoTime() - start))
        .isBetween(Duration.ofMillis(1300), Duration.ofSeconds(8));
  }

  @Test
  void anAnswerLargerThanItCouldBeIsNotRead() {
    String largest = order(waiting()).replace("@DEADLINE", DEADLINE.toString());
    answers(201, largest + " ".repeat(PagBankHttp.LARGEST_BODY - bytes(largest).length));
    assertThat(gateway().requestCharge(PIX, PAYER)).isInstanceOf(ChargeOutcome.AwaitingPayer.class);

    answers(201, largest + " ".repeat(PagBankHttp.LARGEST_BODY - bytes(largest).length + 1));
    assertThat(gateway().requestCharge(PIX, PAYER)).isEqualTo(new ChargeOutcome.Unknown());
  }

  /** Quem pede para parar continua sendo ouvido depois da chamada. */
  @Test
  void anInterruptionEndsTheWaitAndIsNotSwallowed() {
    responder = exchange -> pause(Duration.ofSeconds(20));
    Thread.currentThread().interrupt();

    ChargeOutcome outcome = gateway().requestCharge(PIX, PAYER);

    assertThat(Thread.interrupted()).isTrue();
    assertThat(outcome).isEqualTo(new ChargeOutcome.Unknown());
  }

  // ----------------------------------------------------------------------- perguntar pela cobrança

  @Test
  void aPaidChargeShowsTheMoneyReceived() {
    answers(200, order(charge(PIX.id(), "PAID", 4990, 4990, 0)));

    assertThat(find()).isEqualTo(paid(Money.brl(4990)));

    Request asked = requests.getFirst();
    assertThat(asked.method()).isEqualTo("GET");
    assertThat(asked.path()).isEqualTo("/orders/" + ORDER);
    assertThat(asked.token()).isEqualTo("Bearer " + TOKEN);
  }

  /** O que conta é o que ficou, e não o que foi cobrado: a comparação com o preço é do domínio. */
  @ParameterizedTest
  @CsvSource({"4990, 1990, 3000", "4989, 0, 4989", "5000, 0, 5000", "4990, 4989, 1"})
  void whatWasGivenBackIsNotReceived(long received, long returned, long kept) {
    answers(200, order(charge(PIX.id(), "PAID", 4990, received, returned)));

    assertThat(find()).isEqualTo(paid(Money.brl(kept)));
  }

  @Test
  void moneyOfAnotherCurrencyIsShownAsItIs() {
    answers(200, order(charge(PIX.id(), "PAID", 4990, 4990, 0)).replace("\"BRL\"", "\"USD\""));

    assertThat(find()).isEqualTo(paid(new Money(4990, Currency.getInstance("USD"))));
  }

  /** Paga, mas sem mostrar quanto ficou: não há o que comparar com o preço. */
  @Test
  void aPaidChargeWithoutTheMoneyIsUnknown() {
    String complete = order(charge(PIX.id(), "PAID", 4990, 4990, 0));
    for (String answer :
        List.of(
            order(charge(PIX.id(), "PAID", 4990, 4990, 4990)),
            order(charge(PIX.id(), "PAID", 4990, 0, 0)),
            complete.replace("\"summary\"", "\"resumo\""),
            complete.replace("\"refunded\"", "\"returned\""),
            complete.replace("\"paid\": 4990", "\"paid\": \"4990\""),
            complete.replace("\"paid\": 4990", "\"paid\": 4990.0"),
            complete.replace("\"paid\": 4990", "\"paid\": 99999999999999999999"),
            complete.replace("\"BRL\"", "\"REAL\""))) {
      answers(200, answer);
      assertThat(find()).as(answer).isEqualTo(new ChargeObservation.Unknown());
    }
  }

  @Test
  void everyDocumentedStatusIsWhatItMeans() {
    assertThat(observed("WAITING")).isEqualTo(new ChargeObservation.Pending(PIX.id()));
    assertThat(observed("IN_ANALYSIS")).isEqualTo(new ChargeObservation.Pending(PIX.id()));
    assertThat(observed("DECLINED")).isEqualTo(new ChargeObservation.Declined(PIX.id()));
    assertThat(observed("CANCELED")).isEqualTo(new ChargeObservation.Canceled(PIX.id()));
    // Nunca pedimos uma pré-autorização, e o resto não está na lista do provedor.
    for (String status : List.of("AUTHORIZED", "paid", "PAID ", "EXPIRED", "")) {
      assertThat(observed(status)).as(status).isEqualTo(new ChargeObservation.Unknown());
    }
  }

  /** O pedido de outro pagamento é respondido como dele, e nunca como o de quem perguntou. */
  @Test
  void theOwnerIsTheOneTheProviderShows() {
    PaymentId another = PaymentId.generate();
    answers(
        200,
        order(charge(PIX.id(), "CANCELED", 4990, 0, 0))
            .replace(PIX.id().toString(), another.toString()));

    assertThat(find()).isEqualTo(new ChargeObservation.Canceled(another));
  }

  /** O pedido é nosso e a cobrança dele não se identifica: não há de quem mais ela seja. */
  @Test
  void aChargeWithoutAnOwnerIsOfItsOrder() {
    answers(
        200,
        order(
            charge(PIX.id(), "PAID", 4990, 4990, 0).replace("\"reference_id\"", "\"reference\"")));

    assertThat(find()).isEqualTo(paid(Money.brl(4990)));
  }

  @Test
  void anAnswerThatDoesNotSayWhoseItIsTeachesNothing() {
    String paid = charge(PIX.id(), "PAID", 4990, 4990, 0);
    for (String answer :
        List.of(
            order(""),
            order(paid + "," + paid),
            order(paid + "," + charge(PIX.id(), "WAITING", 4990, 0, 0)),
            order(paid.replace(PIX.id().toString(), "outra-referencia")),
            order(charge(PaymentId.generate(), "PAID", 4990, 4990, 0)),
            order(paid).replace("\"reference_id\"", "\"reference\""),
            order(paid).replace(ORDER, "ORDE_OUTRO-PEDIDO"),
            "",
            "{}")) {
      answers(200, answer);
      assertThat(find()).as(answer).isEqualTo(new ChargeObservation.Unknown());
    }
  }

  /** O provedor também responde 404 quando está sem sincronia: não achar não é não existir. */
  @ParameterizedTest
  @ValueSource(ints = {302, 400, 401, 403, 404, 429, 500, 503})
  void aFailedQuestionTeachesNothing(int status, CapturedOutput output) {
    answers(status, order(charge(PIX.id(), "PAID", 4990, 4990, 0)));

    assertThat(find()).isEqualTo(new ChargeObservation.Unknown());
    // Sem o motivo, um token revogado depois da venda só apareceria como "não respondeu".
    if (status == 401 || status == 403) {
      assertThat(output)
          .contains("ERROR", "refused the credential of this installation: HTTP " + status);
    } else {
      assertThat(output).contains("WARN", "HTTP " + status + " when asked about charge " + ORDER);
    }
  }

  /** Um pedido nosso com duas cobranças não se resolve sozinho: alguém precisa olhar. */
  @Test
  void twoChargesInOneOrderCallTheOperation(CapturedOutput output) {
    String waiting = charge(PIX.id(), "WAITING", 4990, 0, 0);
    answers(200, order(waiting + "," + waiting));

    assertThat(find()).isEqualTo(new ChargeObservation.Unknown());
    assertThat(output).contains("ERROR", "Order " + ORDER + " has 2 charges");
  }

  // ----------------------------------------------------------------------------------- privacidade

  /**
   * O token, o documento, o código do Pix e o que o provedor escreve não saem daqui, em nenhum
   * desfecho.
   */
  @Test
  void nothingSentOrReceivedIsLogged(CapturedOutput output) {
    String complete = order(waiting());
    for (String answer :
        List.of(complete, complete.replace("4990", "4991"), refusal("40002"), "", "<html>")) {
      for (int status : List.of(200, 201, 400, 401, 403, 409, 500)) {
        answers(status, answer);
        gateway().requestCharge(PIX, PAYER);
        find();
      }
    }

    assertThat(output)
        .doesNotContain(TOKEN)
        .doesNotContain("12345678909")
        .doesNotContain(CODE)
        .doesNotContain("Jose Silva")
        .doesNotContain("parameter_name");
    // O JDK cita o cabeçalho inteiro ao recusá-lo, e a mensagem dele iria para o log.
    for (String hidden : List.of("\u200B", "\r", "\n", "\u201D", " ", "\u0000", "")) {
      String token = hidden.isEmpty() ? "" : "segredo" + hidden + "da-conta";
      assertThatIllegalArgumentException()
          .as("U+%04X", hidden.isEmpty() ? 0 : (int) hidden.charAt(0))
          .isThrownBy(() ->
              new PagBankPaymentGateway(
                  client, address(), token, PATIENCE, Optional.empty(), Optional.empty()))
          .withMessageContaining("character that cannot be sent")
          .satisfies(refused -> assertThat(refused).hasNoCause())
          .withMessageNotContaining("segredo");
    }
    assertThat(new PagBankHttp.Received(201, bytes(complete)))
        .hasToString("Received[status=201, body=%d bytes]".formatted(bytes(complete).length));
  }

  // --------------------------------------------------------------------------------------
  // respostas

  private void answers(int status, String body) {
    byte[] content = bytes(body.replace("@DEADLINE", DEADLINE.toString()));
    responder =
        exchange -> {
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          if (status == 302) {
            exchange.getResponseHeaders().set("Location", address() + "/outro");
          }
          exchange.sendResponseHeaders(status, content.length == 0 ? -1 : content.length);
          exchange.getResponseBody().write(content);
        };
  }

  /** O pedido como a documentação o mostra, com os dados de quem pagou, que ninguém deve ler. */
  private static String order(String charges) {
    return orderOf(PIX, charges);
  }

  private static String key(String written) {
    return "{\"public_key\": \"" + written + "\", \"created_at\": 1735646400000}";
  }

  private static String session(String value, String deadline) {
    return "{\"session\": " + value + ", \"expires_at\": " + deadline + "}";
  }

  private static String orderOf(Payment payment, String charges) {
    return """
    {
      "id": "%s",
      "reference_id": "%s",
      "created_at": "2026-12-31T11:30:00.000-03:00",
      "customer": {
        "name": "Jose Silva",
        "email": "comprador@example.com",
        "tax_id": "12345678909"
      },
      "charges": [%s],
      "links": [{"rel": "SELF", "href": "https://sandbox.api.pagseguro.com/orders/ORDE_X"}]
    }
    """
        .formatted(ORDER, payment.id(), charges);
  }

  private static String waiting() {
    return charge(PIX.id(), "WAITING", 4990, 0, 0);
  }

  private static String charge(
      PaymentId payment, String status, long value, long paid, long refunded) {
    return """
    {
      "id": "CHAR_114DB991-F5EA-496A-8D2C-4497F53CED22",
      "reference_id": "%s",
      "status": "%s",
      "amount": {
        "value": %d,
        "currency": "BRL",
        "summary": {"total": %d, "paid": %d, "refunded": %d}
      },
      "payment_response": {"code": "20000", "message": "SUCESSO"},
      "payment_method": {"type": "PIX", "pix": {"expiration_date": "@DEADLINE"}},
      "qr_code": {"id": "QRCO_0F63EB5F", "text": "%s"}
    }
    """
        .formatted(payment, status, value, value, paid, refunded, CODE);
  }

  private static String refusal(String... codes) {
    return "{\"error_messages\": ["
        + String.join(
            ",",
            List.of(codes).stream()
                .map(
                    code -> "{\"code\": \"" + code + "\", \"parameter_name\": \"customer.tax_id\"}")
                .toList())
        + "]}";
  }

  /** O outro formato documentado: o nome do motivo em um campo próprio, e o código opcional. */
  private static String namedRefusal(String code, String reason) {
    return "{\"error_messages\": [{"
        + code
        + "\"error\": \""
        + reason
        + "\", \"description\": \"Jose Silva\", \"parameter_name\": \"customer.tax_id\"}]}";
  }

  // ----------------------------------------------------------------------------------------- apoio

  /**
   * Sempre com o dinheiro recebido por inteiro: assim só a situação decide a resposta, e uma que
   * passasse a contar como paga apareceria.
   */
  private ChargeObservation observed(String status) {
    answers(200, order(charge(PIX.id(), status, 4990, 4990, 0)));
    return find();
  }

  private ChargeObservation find() {
    return gateway().findCharge(new ProviderReference(ORDER));
  }

  private static ChargeObservation paid(Money money) {
    return new ChargeObservation.Paid(
        new ReceivedMoney(PIX.id(), new ProviderReference(ORDER), money));
  }

  private static ChargeOutcome inProgress() {
    return new ChargeOutcome.InProgress(new ProviderReference(ORDER));
  }

  private static String keyOf(Payment payment) {
    return payment.id().toString().replace("-", "");
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static void pause(Duration length) {
    try {
      Thread.sleep(length);
    } catch (InterruptedException theTestEnded) {
      Thread.currentThread().interrupt();
    }
  }

  private URI address() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
  }

  private PagBankPaymentGateway gateway() {
    return gateway(Optional.empty());
  }

  private PagBankPaymentGateway gateway(Optional<URI> notifications) {
    return new PagBankPaymentGateway(
        client, address(), TOKEN, PATIENCE, Optional.empty(), notifications);
  }

  /** O que cobra no débito. A autenticação não responde: a cobrança não pode ser pedida a ela. */
  private PagBankPaymentGateway charging() {
    return new PagBankPaymentGateway(
        client,
        address(),
        TOKEN,
        PATIENCE,
        Optional.of(URI.create("http://127.0.0.1:1")),
        Optional.empty());
  }

  /** O contrário: só o endereço em que se autentica um cartão responde. */
  private PagBankPaymentGateway withDebit() {
    return withDebit(PATIENCE);
  }

  private PagBankPaymentGateway withDebit(Duration patience) {
    return new PagBankPaymentGateway(
        client,
        URI.create("http://127.0.0.1:1"),
        TOKEN,
        patience,
        Optional.of(address()),
        Optional.empty());
  }

  private PagBankPaymentGateway gateway(URI address, Duration patience) {
    return new PagBankPaymentGateway(
        client, address, TOKEN, patience, Optional.empty(), Optional.empty());
  }

  private static HttpClient client() {
    return HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofMillis(500))
        .build();
  }

  private static Payment payment(PaymentMethod method, long cents) {
    return Payment.create(
        new TenantId(UUID.randomUUID()),
        new IdentityId(UUID.randomUUID()),
        new PurchaseTerms(PaidPlan.PRO, Money.brl(cents), 30),
        method,
        method == PaymentMethod.PIX
            ? Optional.of(DEADLINE.plusNanos(123_456_000))
            : Optional.empty());
  }
}
