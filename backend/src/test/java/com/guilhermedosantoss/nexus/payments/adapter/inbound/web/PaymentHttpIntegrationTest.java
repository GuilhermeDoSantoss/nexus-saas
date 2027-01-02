package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A compra do PRO por HTTP real (PAY-03): o login pelo navegador, o cookie de sessão, o token CSRF,
 * o resolvedor de tenant, a matriz, o provedor simulado e as linhas guardadas por trás de cada
 * resposta. Toda asserção sobre o resultado relê as tabelas com o superusuário.
 *
 * <p>A organização A está no FREE e pertence a Guilherme, com um membro de cada um dos outros
 * papéis; a organização B pertence a outra pessoa.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String PIX = SyntheticPayer.purchase("PIX");
  private static final String CREDIT = SyntheticPayer.purchase("CREDIT_CARD");

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;

  PaymentHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario plans = new ProjectQuotaScenario(scenario, startFreePlan);
    a = plans.organizationOnFree("Agência A");
    b = plans.organizationOnFree("Agência B");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(b, signIn("estranho"), MembershipRole.OWNER);
  }

  /** O que a página precisa para mostrar o Pix: o código, o preço do catálogo e o prazo. */
  @Test
  void aPixIsCreatedAndCanBeReadAtItsAddress() throws SQLException {
    Instant before = Instant.now();

    HttpResponse<String> response = buy("guilherme", a, "compra-pix-da-agencia", PIX);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    JsonNode pix = JSON.readTree(response.body());
    assertThat(pix.get("plan").asString()).isEqualTo("PRO");
    assertThat(pix.get("method").asString()).isEqualTo("PIX");
    assertThat(pix.get("status").asString()).isEqualTo("AWAITING_PAYMENT");
    assertThat(pix.get("amountCents").asLong()).isEqualTo(4990);
    assertThat(pix.get("currency").asString()).isEqualTo("BRL");
    assertThat(pix.get("periodDays").asInt()).isEqualTo(30);
    assertThat(pix.get("pixCode").asString()).startsWith("PIX SIMULADO");
    assertThat(pix.get("confirmedAt").isNull()).isTrue();
    assertThat(Instant.parse(pix.get("expiresAt").asString()))
        .isBetween(before.plus(Duration.ofMinutes(29)), before.plus(Duration.ofMinutes(31)));
    String id = pix.get("id").asString();
    assertThat(response.headers().firstValue("Location")).contains(path(a) + "/" + id);
    assertThat(response.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");

    HttpResponse<String> read = browsers.get("guilherme").get(path(a) + "/" + id);
    assertThat(read.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(read.body())).isEqualTo(pix);
    assertThat(read.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(PaymentFixture.audited(a))
        .containsExactly("payment.created " + id + " " + people.get("guilherme"));
  }

  /**
   * A página que espera por quem paga só lê (PAY-06): a resposta é o que está guardado, quem lê
   * nunca espera o provedor, e a próxima pergunta a ele vem mais cedo. Um pagamento encerrado não
   * tem ninguém esperando por ele.
   */
  @Test
  void readingAPaymentThatWaitsBringsItsNextCheckForward() throws SQLException {
    JsonNode pix = JSON.readTree(buy("guilherme", a, "compra-que-espera-na-tela", PIX).body());
    String id = pix.get("id").asString();
    String isDue =
        "select next_check_at <= clock_timestamp() from public.payment_checks"
            + " where payment_id = ?::uuid";
    assertThat(PaymentFixture.texts(isDue, id)).containsExactly("f");

    HttpResponse<String> read = browsers.get("guilherme").get(path(a) + "/" + id);

    assertThat(read.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(read.body())).isEqualTo(pix);
    assertThat(PaymentFixture.texts(isDue, id)).containsExactly("t");
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");

    UUID over = PaymentFixture.declined(a, people.get("guilherme"));
    assertThat(browsers.get("guilherme").get(path(a) + "/" + over).statusCode()).isEqualTo(200);
    assertThat(PaymentFixture.texts(isDue, over.toString())).containsExactly("f");
  }

  /** Um cartão ainda não tem resultado: 202, e o endereço onde o resultado estará. */
  @Test
  void aCardIsAcceptedWithoutAResult() throws SQLException {
    HttpResponse<String> response = buy("guilherme", a, "compra-cartao-da-agencia", CREDIT);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
    JsonNode card = JSON.readTree(response.body());
    assertThat(card.get("status").asString()).isEqualTo("PROCESSING");
    assertThat(card.get("pixCode").isNull()).isTrue();
    assertThat(card.get("expiresAt").isNull()).isTrue();
    assertThat(response.headers().firstValue("Location"))
        .contains(path(a) + "/" + card.get("id").asString());
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD PROCESSING 4990 1");
  }

  /** FR-PAY-02: diga a página o que disser sobre o preço, cobra-se o do catálogo. */
  @Test
  void aTamperedPriceChangesNothing() throws SQLException {
    HttpResponse<String> response =
        buy(
            "guilherme",
            a,
            "compra-adulterada-1",
            with(
                PIX, "\"amountCents\":1,\"amount\":0.01,\"currency\":\"USD\",\"periodDays\":3650"));

    assertThat(response.statusCode()).isEqualTo(201);
    JsonNode pix = JSON.readTree(response.body());
    assertThat(pix.get("amountCents").asLong()).isEqualTo(4990);
    assertThat(pix.get("currency").asString()).isEqualTo("BRL");
    assertThat(pix.get("periodDays").asInt()).isEqualTo(30);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
  }

  /**
   * GOV-19: um cartão em claro é recusado em qualquer lugar em que venha, e o número não está em
   * nenhuma resposta nem em nenhum log. O código diz a quem escreveu a página onde ela errou.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "payment.unexpected_field  | {'number':'4111111111111111','securityCode':'987'}",
        "payment.unexpected_field  | {'encrypted':'a','holderName':'Ana','4111111111111111':'987'}",
        "payment.invalid_card      | {'encrypted':'4111111111111111','holderName':'Ana Exemplo'}",
        "payment.invalid_card      | {'encrypted':'a','holderName':'4111111111111111'}",
        "request.validation_failed | {'encrypted':'a','holderName':'Ana Exemplo 4111111111111111 12/30'}",
        "request.validation_failed | {'encrypted':'a','holderName':'Ana','authenticationId':'4111111111111111 4111111111111111 12/30 987'}",
        "request.malformed_body    | '4111111111111111'",
        "request.malformed_body    | 4111111111111111",
        "request.malformed_body    | ['4111111111111111']",
      })
  void aCardNumberIsRefusedAndNeverRepeated(String code, String card, CapturedOutput output)
      throws SQLException {
    HttpResponse<String> response =
        buy("guilherme", a, "compra-com-cartao", with(CREDIT, "'card':" + card).replace('\'', '"'));

    assertThat(assertProblem(response, 400, code).rawBody())
        .doesNotContain("4111111111111111", "securityCode");
    assertThat(output).doesNotContain("4111111111111111").doesNotContain("securityCode");
    assertThat(PaymentFixture.of(a)).isEmpty();
  }

  /** O que falta ou é desconhecido é recusado antes de qualquer coisa ser guardada. */
  @Test
  void anInvalidRequestBuysNothing() throws SQLException {
    assertProblem(
        buy("guilherme", a, "chave-valida-da-agencia", PIX.replace("PRO", "FREE")),
        400,
        "payment.invalid_plan");
    assertProblem(
        buy("guilherme", a, "chave-valida-da-agencia", PIX.replace("PIX", "BOLETO")),
        400,
        "payment.invalid_method");
    assertProblem(
        buy("guilherme", a, "chave-valida-da-agencia", "{\"plan\":\"PRO\"}"),
        400,
        "request.validation_failed");
    assertProblem(
        buy("guilherme", a, "chave-valida-da-agencia", "{\"plan\":\"PRO\",\"method\":\"PIX\"}"),
        400,
        "request.validation_failed");
    for (String key : new String[] {null, "curta", "com espaco no meio da chave"}) {
      assertThat(ProblemDocument.of(buy("guilherme", a, key, PIX)).status())
          .as("key %s", key)
          .isEqualTo(400);
    }
    assertProblem(buy("guilherme", a, "curta", PIX), 400, "provisioning.invalid_idempotency_key");
    assertThat(PaymentFixture.of(a)).isEmpty();
  }

  /**
   * PAY-07: o documento de quem paga vai para o provedor e para mais nenhum lugar. Recusado ou
   * aceito, ele não está em nenhuma resposta, em nenhum log e em nenhuma coluna do banco.
   */
  @Test
  void theDocumentOfThePayerIsKeptNowhere(CapturedOutput output) throws SQLException {
    String mistyped = "12345678900";
    HttpResponse<String> refused =
        buy("guilherme", a, "documento-errado-1", PIX.replace(SyntheticPayer.CPF, mistyped));
    assertThat(assertProblem(refused, 400, "payment.invalid_payer_document").rawBody())
        .doesNotContain(mistyped);
    assertThat(PaymentFixture.of(a)).isEmpty();

    HttpResponse<String> accepted = buy("guilherme", a, "documento-certo-01", PIX);

    assertThat(accepted.statusCode()).isEqualTo(201);
    assertThat(accepted.body()).doesNotContain(SyntheticPayer.CPF);
    assertThat(output).doesNotContain(mistyped).doesNotContain(SyntheticPayer.CPF);
    assertThat(
            PaymentFixture.texts(
                "select to_jsonb(p)::text from public.payments p where tenant_id = ?", a.value()))
        .hasSize(1)
        .noneMatch(row -> row.contains(SyntheticPayer.CPF));
    assertThat(
            PaymentFixture.texts(
                "select to_jsonb(e)::text from public.audit_events e where tenant_id = ?",
                a.value()))
        .isNotEmpty()
        .noneMatch(row -> row.contains(SyntheticPayer.CPF));
  }

  /**
   * A resposta se perdeu e a página pede de novo: o mesmo pagamento, o mesmo código de status. A
   * mesma chave para outra coisa é um erro do cliente, e nenhum outro pagamento é mostrado.
   */
  @Test
  void aRepeatedRequestIsTheSamePayment() throws SQLException {
    HttpResponse<String> first = buy("guilherme", a, "compra-repetida-1", PIX);
    HttpResponse<String> again = buy("guilherme", a, "compra-repetida-1", PIX);

    assertThat(again.statusCode()).isEqualTo(first.statusCode()).isEqualTo(201);
    assertThat(JSON.readTree(again.body())).isEqualTo(JSON.readTree(first.body()));
    assertProblem(
        buy("guilherme", a, "compra-repetida-1", CREDIT), 409, "payment.idempotency_key_reused");
    assertThat(PaymentFixture.of(a)).hasSize(1);

    // A chave pertence à organização: outra pode usar a mesma.
    HttpResponse<String> other = buy("estranho", b, "compra-repetida-1", CREDIT);
    assertThat(other.statusCode()).isEqualTo(202);
    assertThat(other.body()).doesNotContain(JSON.readTree(first.body()).get("id").asString());
  }

  /**
   * Uma cobrança por outro método ainda aberta, sobre a qual ninguém tem resposta, e um período já
   * pago: duas recusas diferentes, porque o que a pessoa pode fazer em cada uma é diferente.
   */
  @Test
  void whatIsInTheWayIsSaid() throws SQLException {
    PaymentFixture.withoutItsCharge(a);
    assertProblem(buy("guilherme", a, "segunda-compra-01", PIX), 409, "payment.in_progress");
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD PROCESSING 4990 0");

    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        b, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    assertProblem(
        buy("estranho", b, "compra-antecipada-1", PIX), 409, "payment.plan_already_in_force");
    assertThat(PaymentFixture.of(b))
        .as("only the payment of the period in force")
        .containsExactly("CREDIT_CARD CONFIRMED 4990 0");
  }

  /**
   * R-20: quem troca de método depois de pagar o Pix, antes de a plataforma saber, não paga duas
   * vezes. O provedor é consultado, o Pix ativa o plano, e o cartão não é cobrado.
   */
  @Test
  void changingTheMethodOfAPixThatWasJustPaidActivatesItAndChargesNothing() throws SQLException {
    String pix =
        JSON.readTree(buy("guilherme", a, "compra-pix-ja-pago-1", PIX).body()).get("id").asString();

    assertProblem(
        buy("guilherme", a, "troca-para-cartao-1", CREDIT), 409, "payment.plan_already_in_force");

    assertThat(PaymentFixture.of(a)).containsExactly("PIX CONFIRMED 4990 2");
    assertThat(
            PaymentFixture.texts(
                "select payment_id from public.subscriptions"
                    + " where tenant_id = ? and plan_code = 'PRO'",
                a.value()))
        .containsExactly(pix);
  }

  /** FR-PAY-01, FR-PAY-18: só o OWNER compra, e só o OWNER vê o que foi comprado. */
  @Test
  void onlyTheOwnerBuysAndReads() throws SQLException {
    String payment =
        JSON.readTree(buy("guilherme", a, "compra-da-proprietaria", PIX).body())
            .get("id")
            .asString();

    for (MembershipRole role :
        List.of(
            MembershipRole.ADMIN,
            MembershipRole.MANAGER,
            MembershipRole.MEMBER,
            MembershipRole.VIEWER)) {
      String person = "papel-" + role;
      scenario.grant(a, signIn(person), role);
      assertProblem(
          buy(person, a, "compra-do-papel-" + role, PIX), 403, "authorization.permission_denied");
      assertProblem(
          browsers.get(person).get(path(a) + "/" + payment),
          403,
          "authorization.permission_denied");
      assertProblem(browsers.get(person).get(path(a)), 403, "authorization.permission_denied");
    }
    assertThat(PaymentFixture.of(a)).hasSize(1);
  }

  /**
   * PAY-10, FR-PAY-11: o histórico diz como, quanto, quando e como terminou. O código de um Pix que
   * ainda pode ser pago só está no endereço do pagamento dele, e nada aqui identifica a cobrança no
   * provedor nem quem a pediu.
   */
  @Test
  void theHistoryListsEveryPaymentAndNoCodeThatPays() throws SQLException {
    UUID card = PaymentFixture.declined(a, people.get("guilherme"));
    JsonNode pix = JSON.readTree(buy("guilherme", a, "compra-pix-do-historico", PIX).body());

    HttpResponse<String> response = browsers.get("guilherme").get(path(a));

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
    JsonNode page = JSON.readTree(response.body());
    assertThat(page.get("nextCursor").isNull()).isTrue();
    JsonNode items = page.get("items");
    assertThat(items.size()).isEqualTo(2);
    assertThat(items.get(1).get("id").asString()).isEqualTo(card.toString());
    assertThat(items.get(1).get("status").asString()).isEqualTo("DECLINED");
    assertThat(items.get(1).get("expiresAt").isNull()).isTrue();
    JsonNode open = items.get(0);
    assertThat(open.propertyNames())
        .containsExactlyInAnyOrder(
            "id",
            "plan",
            "method",
            "status",
            "amountCents",
            "currency",
            "periodDays",
            "createdAt",
            "expiresAt",
            "confirmedAt",
            "divergences",
            "reversals");
    for (String same :
        List.of(
            "id",
            "plan",
            "method",
            "status",
            "amountCents",
            "currency",
            "periodDays",
            "createdAt",
            "expiresAt",
            "confirmedAt")) {
      assertThat(open.get(same)).as(same).isEqualTo(pix.get(same));
    }
    assertThat(open.get("status").asString()).as("still payable").isEqualTo("AWAITING_PAYMENT");
    assertThat(open.get("divergences").isEmpty()).isTrue();
    assertThat(open.get("reversals").isEmpty()).isTrue();
    assertThat(response.body())
        .doesNotContain(pix.get("pixCode").asString())
        .doesNotContain("SIM")
        .doesNotContain("compra-");
  }

  /** O histórico em páginas de dois, e recusado todo cursor que não seja desta lista. */
  @Test
  void theHistoryIsReadInPages() throws SQLException {
    IdentityId owner = people.get("guilherme");
    Set<String> bought = new HashSet<>();
    for (int count = 0; count < 3; count++) {
      bought.add(PaymentFixture.declined(a, owner).toString());
    }
    BrowserSession browser = browsers.get("guilherme");

    JsonNode first = JSON.readTree(browser.get(path(a) + "?limit=2").body());
    String cursor = first.get("nextCursor").asString();
    JsonNode second = JSON.readTree(browser.get(path(a) + "?limit=2&cursor=" + cursor).body());

    assertThat(first.get("items").size()).isEqualTo(2);
    assertThat(second.get("items").size()).isEqualTo(1);
    assertThat(second.get("nextCursor").isNull()).isTrue();
    Set<String> read = new HashSet<>();
    first.get("items").forEach(item -> read.add(item.get("id").asString()));
    second.get("items").forEach(item -> read.add(item.get("id").asString()));
    assertThat(read).isEqualTo(bought);
    for (String refused : List.of("nao-e-um-cursor", cursor + "x", "")) {
      ProblemDocument problem =
          assertProblem(browser.get(path(a) + "?cursor=" + refused), 400, "payment.invalid_cursor");
      assertThat(problem.rawBody()).doesNotContain("nao-e-um-cursor").doesNotContain(cursor);
    }
    assertProblem(
        browsers.get("estranho").get(path(b) + "?cursor=" + cursor), 400, "payment.invalid_cursor");
    for (String limit : List.of("0", "101")) {
      assertProblem(browser.get(path(a) + "?limit=" + limit), 400, "request.validation_failed");
    }
  }

  /** A trilha geral, que um ADMIN também lê, não diz nada sobre isso, nem mesmo que existe. */
  @Test
  void theGeneralAuditTrailDoesNotTellAboutPayments() throws SQLException {
    buy("guilherme", a, "compra-fora-da-trilha", PIX);
    scenario.grant(a, signIn("clara"), MembershipRole.ADMIN);
    assertThat(PaymentFixture.audited(a)).hasSize(1);

    for (String reader : List.of("guilherme", "clara")) {
      for (String filter : List.of("", "?resourceType=payment", "?action=payment.created")) {
        HttpResponse<String> trail =
            browsers.get(reader).get("/app/api/v1/organizations/" + a + "/audit" + filter);
        assertThat(trail.statusCode()).isEqualTo(200);
        assertThat(trail.body()).as("%s %s", reader, filter).doesNotContain("payment");
      }
    }
  }

  /**
   * Um pagamento só é encontrado na própria organização, e em lugar nenhum se diz que ele existe.
   */
  @Test
  void aPaymentOfAnotherOrganizationDoesNotExist() throws SQLException {
    String payment =
        JSON.readTree(buy("guilherme", a, "compra-privada-da-a", PIX).body()).get("id").asString();
    BrowserSession stranger = browsers.get("estranho");

    assertProblem(stranger.get(path(a) + "/" + payment), 404, "tenant.not_found");
    assertProblem(stranger.get(path(a)), 404, "tenant.not_found");
    assertThat(stranger.get(path(b)).body()).doesNotContain(payment).contains("\"items\":[]");
    assertProblem(stranger.get(path(b) + "/" + payment), 404, "payment.not_found");
    assertProblem(stranger.get(path(b) + "/" + UUID.randomUUID()), 404, "payment.not_found");
    assertProblem(stranger.get(path(b) + "/nao-e-um-identificador"), 404, "payment.not_found");
    assertProblem(buy("estranho", a, "compra-em-nome-alheio", PIX), 404, "tenant.not_found");
    assertThat(PaymentFixture.of(a)).hasSize(1);
    assertThat(PaymentFixture.of(b)).isEmpty();
  }

  /** Uma organização suspensa não inicia compra; quem saiu dela nem sequer a vê. */
  @Test
  void aSuspendedOrganizationAndAFormerOwnerBuyNothing() throws SQLException {
    TenantAccessScenario.suspend(b);
    assertProblem(buy("estranho", b, "compra-com-suspensao", PIX), 403, "tenant.suspended");

    scenario.grant(a, signIn("segunda-dona"), MembershipRole.OWNER);
    TenantAccessScenario.revoke(a, people.get("guilherme"));
    assertProblem(buy("guilherme", a, "compra-de-quem-saiu", PIX), 404, "tenant.not_found");
    assertThat(PaymentFixture.of(a)).isEmpty();
    assertThat(PaymentFixture.of(b)).isEmpty();
  }

  /** Sem sessão, sem o token CSRF ou com o token de uma integração: nada. */
  @Test
  void onlyABrowserSessionWithItsTokenBuys() throws Exception {
    Map<String, String> withoutCsrf = headers("compra-sem-csrf-01");
    assertProblem(
        new BrowserSession(port).send("POST", path(a), withoutCsrf, PIX),
        403,
        "auth.csrf_rejected");
    assertProblem(
        browsers.get("guilherme").send("POST", path(a), withoutCsrf, PIX),
        403,
        "auth.csrf_rejected");

    String token = identityProvider.tokenWithScope("projects:read");
    for (String route : List.of(path(a), "/api/v1/organizations/" + a + "/payments")) {
      HttpResponse<String> response =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + route))
                      .POST(HttpRequest.BodyPublishers.ofString(PIX))
                      .header("Content-Type", "application/json")
                      .header(PaymentAPI.IDEMPOTENCY_KEY_HEADER, "compra-de-maquina")
                      .header("Authorization", "Bearer " + token)
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertThat(response.statusCode()).as(route).isBetween(400, 499);
    }
    assertThat(PaymentFixture.of(a)).isEmpty();
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private HttpResponse<String> buy(String person, TenantId tenant, String key, String body) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = headers(key);
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    return browser.send("POST", path(tenant), headers, body);
  }

  /** O corpo de uma compra com mais alguma coisa dentro. */
  private static String with(String purchase, String fields) {
    return purchase.replaceFirst("}$", "," + fields + "}");
  }

  private static Map<String, String> headers(String key) {
    Map<String, String> headers = new HashMap<>();
    headers.put("Content-Type", "application/json");
    if (key != null) {
      headers.put(PaymentAPI.IDEMPOTENCY_KEY_HEADER, key);
    }
    return headers;
  }

  private static String path(TenantId tenant) {
    return "/app/api/v1/organizations/" + tenant + "/payments";
  }

  private IdentityId signIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(browser.signIn(identityProvider, label + "-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    browsers.put(label, browser);
    people.put(label, identity);
    return identity;
  }

  private static ProblemDocument assertProblem(
      HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("payments_");
    return problem;
  }
}
