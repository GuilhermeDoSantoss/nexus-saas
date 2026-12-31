package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.DatabaseLink;
import com.guilhermedosantoss.nexus.testsupport.DatabaseLink.Cut;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A notificação do PagBank cuja gravação ficou sem resposta do banco (R-19).
 *
 * <p>Quem envia é um programa, e só esquece a mensagem quando ouve que ela foi recebida. A dúvida
 * precisa virar uma recusa, para ele enviar de novo, e a segunda entrega não pode anotar a cobrança
 * duas vezes. Fica fora de {@link PagBankNotificationHttpIntegrationTest} porque a aplicação daqui
 * fala com o banco por uma ligação que o teste corta.
 */
@IntegrationTest
class PagBankNotificationOutcomeHttpIntegrationTest {

  private static final String DIGEST = "x-authenticity-token";
  private static final PagBankSender PROVIDER = new PagBankSender();
  private static final DatabaseLink LINK = DatabaseLink.to(PostgresTestDatabase.shared().jdbcUrl());

  private final HttpProbe http;

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  PagBankNotificationOutcomeHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @DynamicPropertySource
  static void theAccountAtTheProviderAndTheLink(DynamicPropertyRegistry properties) {
    properties.add("nexus.payments.pagbank.notification-proof", () -> DIGEST);
    properties.add("nexus.payments.pagbank.token", PROVIDER::accountToken);
    properties.add("spring.datasource.url", () -> LINK.jdbcUrl("nexus"));
  }

  @AfterAll
  static void closeTheLink() {
    LINK.close();
  }

  @AfterEach
  void noCutIsLeftForTheNextTest() {
    LINK.disarm();
  }

  @ParameterizedTest
  @EnumSource(
      value = Cut.class,
      names = {"BEFORE_THE_COMMIT_ARRIVES", "AFTER_THE_COMMIT_IS_APPLIED"})
  void aNotificationInDoubtIsRefusedAndTheNextDeliveryIsWrittenDownOnce(Cut cut)
      throws SQLException {
    UUID payment = PaymentFixture.withoutItsCharge(anOrganizationWithAnOwner());
    String order = "ORDE_" + UUID.randomUUID();
    byte[] message = PagBankSender.orderPaid(order, payment.toString());

    LINK.cutNextWrite(cut);
    HttpResponse<String> doubtful = deliver(message);

    assertThat(LINK.cuts()).isEqualTo(1);
    assertThat(doubtful.statusCode()).as(doubtful.body()).isEqualTo(500);
    assertThat(ProblemDocument.of(doubtful).code()).isEqualTo("platform.outcome_unknown");
    assertThat(announced(payment))
        .isEqualTo(cut == Cut.AFTER_THE_COMMIT_IS_APPLIED ? List.of(order) : List.of());

    HttpResponse<String> again = deliver(message);

    assertThat(again.statusCode()).as(again.body()).isEqualTo(204);
    assertThat(announced(payment)).containsExactly(order);
  }

  private TenantId anOrganizationWithAnOwner() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    TenantId tenant = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Aviso");
    ExternalIdentity owner =
        new ExternalIdentity(TestIdentityProvider.ISSUER, "dona-" + UUID.randomUUID());
    scenario.grant(tenant, identities.register(owner).identityId(), MembershipRole.OWNER);
    return tenant;
  }

  private HttpResponse<String> deliver(byte[] message) {
    return http.exchange(
        "POST",
        "/webhooks/payments/pagbank",
        Map.of("Content-Type", "application/json", DIGEST, PROVIDER.digest(message)),
        new String(message, StandardCharsets.UTF_8));
  }

  private static List<String> announced(UUID payment) throws SQLException {
    return PaymentFixture.texts(
        "select provider_reference from public.payment_notifications where payment_id = ?",
        payment);
  }
}
