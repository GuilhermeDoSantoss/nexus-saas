package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.await;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiter;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.result;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Início de uma compra no PostgreSQL, com a role de runtime (PAY-03): o lock do plano, o lock do
 * vínculo, o repositório e a trilha reais, com um provedor que o teste controla. Aqui se prova o
 * que o teste unitário não consegue: que nada fica preso enquanto o provedor responde, que compras
 * simultâneas fazem uma cobrança e que uma compra que falha não deixa nada.
 *
 * <p>Toda leitura do resultado é feita pelo superusuário. O pool de runtime deste contexto tem
 * quatro conexões, e um teste depende de ele ser menor do que as compras que inicia.
 */
@IntegrationTest
class PaymentCreationIntegrationTest {

  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private LockProPlanOfferUseCase planOffer;
  @Autowired private IsPaidPlanInForceUseCase paidPlanInForce;
  @Autowired private RecordEndedPeriodsUseCase endedPeriods;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private PaymentStore store;
  @Autowired private NotifiedCharges announcements;
  @Autowired private PaymentCheckQueue checks;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private ConfirmPaymentUseCase confirmation;
  @Autowired private CreateProjectUseCase createProject;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private HikariDataSource pool;

  private final ControlledGateway provider = new ControlledGateway();

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario plans;
  private CreatePaymentUseCase create;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private TenantAccess access;

  @BeforeEach
  void anOrganizationOnFree() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    plans = new ProjectQuotaScenario(scenario, startFreePlan);
    create = useCase(audit);
    a = plans.organizationOnFree("Contratação");
    owner = owner(a);
    access = resolver.resolve(owner, a);
  }

  // -------------------------------------------------------------------------------- os três passos

  /**
   * No momento em que o provedor é chamado: o pagamento já está lá para todos, nenhuma transação
   * está aberta nesta thread e o estado do plano da organização não está bloqueado.
   */
  @Test
  void theProviderIsCalledWithThePaymentStoredAndNothingLocked() throws SQLException {
    List<String> seen = new ArrayList<>();
    provider.whenAsked(payment -> {
      seen.add(
          "transaction open: " + TransactionSynchronizationManager.isActualTransactionActive());
      seen.addAll(read(() -> PaymentFixture.of(a)));
      // Recusado na hora se alguém segurasse a linha.
      seen.addAll(
          read(() ->
              PaymentFixture.texts(
                  "select 'plan state is free' from public.usage where tenant_id = ?"
                      + " for update nowait",
                  a.value())));
      return provider.simulated(payment);
    });

    PaymentDetails pix = create.execute(command(PaymentMethod.PIX));

    assertThat(seen)
        .containsExactly("transaction open: false", "PIX CREATED 4990 0", "plan state is free");
    assertThat(pix.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(pix.pixCode()).isPresent();
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(PaymentFixture.audited(a)).containsExactly(event("payment.created", pix));
    assertThat(
            PaymentFixture.texts(
                "select provider from public.payments where tenant_id = ?", a.value()))
        .containsExactly("SIMULATED");
  }

  /**
   * Mais compras do que conexões, todas esperando o provedor ao mesmo tempo, e a aplicação continua
   * atendendo todos os demais. Com uma conexão presa em cada uma, isto não terminaria.
   */
  @Test
  void aSlowProviderHoldsNoConnection() throws Exception {
    int purchases = pool.getMaximumPoolSize() + 2;
    List<TenantAccess> buyers = new ArrayList<>();
    for (int i = 0; i < purchases; i++) {
      TenantId tenant = plans.organizationOnFree("Provedor lento");
      buyers.add(resolver.resolve(owner(tenant), tenant));
    }
    CountDownLatch allWaiting = new CountDownLatch(purchases);
    CountDownLatch answer = new CountDownLatch(1);
    provider.whenAsked(payment -> {
      allWaiting.countDown();
      await(answer);
      return provider.simulated(payment);
    });
    ExecutorService threads = Executors.newFixedThreadPool(purchases);
    try {
      List<Future<PaymentDetails>> pending =
          buyers.stream()
              .map(buyer -> threads.submit(() -> create.execute(command(buyer, PaymentMethod.PIX))))
              .toList();
      await(allWaiting);

      // A mesma organização continua trabalhando enquanto a própria compra espera.
      createProject.execute(new CreateProjectCommand(buyers.getFirst(), "Enquanto espera", null));

      answer.countDown();
      for (Future<PaymentDetails> purchase : pending) {
        assertThat(result(purchase).status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
      }
    } finally {
      answer.countDown();
      threads.shutdownNow();
    }
  }

  /** Cada resposta do provedor, até a linha, o histórico e a trilha. */
  @ParameterizedTest
  @CsvSource({
    "APPROVED,     PIX,         AWAITING_PAYMENT, 'CREATED,AWAITING_PAYMENT', ",
    "APPROVED,     CREDIT_CARD, PROCESSING,       'CREATED,PROCESSING',       ",
    "DECLINED,     DEBIT_CARD,  DECLINED,         'CREATED,DECLINED',         payment.declined",
    "UNRECOGNIZED, PIX,         PROCESSING,       'CREATED,PROCESSING',       ",
    "TIMEOUT,      CREDIT_CARD, PROCESSING,       'CREATED,PROCESSING',       ",
    "UNAVAILABLE,  PIX,         CANCELED,         'CREATED,CANCELED',         payment.canceled"
  })
  void eachAnswerOfTheProviderIsStored(
      SimulatedScenario answer,
      PaymentMethod method,
      PaymentStatus status,
      String history,
      String finalEvent)
      throws SQLException {
    provider.scenario = answer;

    PaymentDetails payment = create.execute(command(method));

    assertThat(payment.status()).isEqualTo(status);
    assertThat(
            PaymentFixture.texts(
                "select string_agg(to_status, ',' order by version)"
                    + " from public.payment_status_changes where tenant_id = ?",
                a.value()))
        .containsExactly(history);
    assertThat(PaymentFixture.audited(a))
        .isEqualTo(
            finalEvent == null
                ? List.of(event("payment.created", payment))
                : List.of(event("payment.created", payment), event(finalEvent, payment)));
  }

  /**
   * Uma notificação moveu o pagamento enquanto a resposta estava a caminho: o código, que só existe
   * na resposta, é guardado mesmo assim.
   */
  @Test
  void anAnswerOvertakenByANotificationStillBringsItsCode() throws SQLException {
    provider.whenAsked(payment -> {
      ChargeOutcome.AwaitingPayer answer =
          (ChargeOutcome.AwaitingPayer) provider.simulated(payment);
      Payment notified =
          payment
              .identifyAs(answer.reference())
              .orElseThrow()
              .awaitPayer(answer.deadline())
              .orElseThrow();
      transactions.run(
          access.context(),
          () -> assertThat(store.update(notified, Optional.empty(), 0)).isPresent());
      return answer;
    });

    PaymentDetails pix = create.execute(command(PaymentMethod.PIX));

    assertThat(pix.pixCode()).isPresent();
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 2");
  }

  /**
   * O provedor fez duas cobranças para a compra, e anunciou a primeira antes de responder com a
   * segunda. A segunda entra na fila das que se pergunta, agora, e o pagamento não muda de
   * cobrança.
   */
  @Test
  void aSecondChargeInTheAnswerWaitsToBeAskedAbout() throws SQLException {
    ProviderReference first = new ProviderReference("FIRST-" + UUID.randomUUID());
    provider.whenAsked(payment -> {
      ChargeOutcome.AwaitingPayer answer =
          (ChargeOutcome.AwaitingPayer) provider.simulated(payment);
      Payment notified =
          payment.identifyAs(first).orElseThrow().awaitPayer(answer.deadline()).orElseThrow();
      transactions.run(
          access.context(),
          () -> assertThat(store.update(notified, Optional.empty(), 0)).isPresent());
      return answer;
    });

    PaymentDetails pix = create.execute(command(PaymentMethod.PIX));

    assertThat(pix.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(pix.pixCode()).isEmpty();
    assertThat(
            PaymentFixture.texts(
                "select p.provider_reference || ' ' || (n.provider_reference like 'SIM-%')"
                    + " || ' ' || (c.next_check_at <= clock_timestamp())"
                    + " from public.payments p"
                    + " join public.payment_notifications n on n.payment_id = p.id"
                    + " join public.payment_checks c on c.payment_id = p.id"
                    + " where p.id = ?",
                pix.id().value()))
        .containsExactly(first.value() + " true true");
  }

  /**
   * Alguém segura o pagamento por mais tempo do que a espera limitada do banco, então a resposta
   * não pode ser guardada. A requisição não diz que nada aconteceu, e o pagamento continua
   * bloqueando outra cobrança.
   */
  @Test
  void anAnswerThatCannotBeStoredLeavesThePurchaseBlocked() throws SQLException {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      provider.whenAsked(payment -> {
        lock(holder, "select 1 from public.payments where tenant_id = ? for update");
        return provider.simulated(payment);
      });

      assertThatThrownBy(() -> create.execute(command(PaymentMethod.CREDIT_CARD)))
          .isInstanceOf(ChargeResultNotStoredException.class);
      holder.rollback();
    }

    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD CREATED 4990 0");
    assertThatThrownBy(() -> create.execute(command(PaymentMethod.PIX)))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(create.execute(command(PaymentMethod.CREDIT_CARD)).resultPending()).isTrue();
    assertThat(provider.charges()).isEqualTo(1);
  }

  // -------------------------------------------------------------------------- uma cobrança por vez

  /**
   * O duplo clique, a repetição de um proxy: uma chave, oito vezes ao mesmo tempo, uma cobrança.
   */
  @RepeatedTest(3)
  void oneRequestSentEightTimesAtOnceIsOneCharge() throws Exception {
    CreatePaymentCommand same = command(PaymentMethod.PIX);

    List<PaymentDetails> answers = simultaneously(8, i -> create.execute(same));

    assertThat(answers).extracting(PaymentDetails::id).containsOnly(answers.getFirst().id());
    assertThat(provider.charges()).isEqualTo(1);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(PaymentFixture.audited(a)).hasSize(1);
  }

  /**
   * Duas abas, dois proprietários: cada um com a própria chave, e a organização ainda paga uma vez.
   */
  @RepeatedTest(3)
  void eightPurchasesOfTheSameMethodAtOnceAreOneCharge() throws Exception {
    AuthenticatedIdentity second = owner(a);
    List<TenantAccess> owners = List.of(access, resolver.resolve(second, a));

    List<PaymentDetails> answers =
        simultaneously(
            8, i -> create.execute(command(owners.get(i % 2), PaymentMethod.CREDIT_CARD)));

    assertThat(answers).extracting(PaymentDetails::id).containsOnly(answers.getFirst().id());
    assertThat(provider.charges()).isEqualTo(1);
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD PROCESSING 4990 1");
  }

  /** A outra organização não espera, e a cobrança dela é só dela. */
  @Test
  void twoOrganizationsBuyAtTheSameTime() throws Exception {
    TenantId b = plans.organizationOnFree("Outra compradora");
    TenantAccess ownerOfB = resolver.resolve(owner(b), b);

    List<PaymentDetails> answers =
        simultaneously(
            2, i -> create.execute(command(i == 0 ? access : ownerOfB, PaymentMethod.PIX)));

    assertThat(answers).extracting(PaymentDetails::id).doesNotHaveDuplicates();
    assertThat(PaymentFixture.of(a)).hasSize(1);
    assertThat(PaymentFixture.of(b)).hasSize(1);
  }

  // --------------------------------------------------------------------------- nada fica para trás

  /**
   * A confirmação de um pagamento anterior, que bloqueia primeiro o estado do plano como a compra
   * faz, é gravada enquanto a compra espera: ela é vista, e ninguém é cobrado por um segundo
   * período.
   */
  @Test
  void aPurchaseThatWaitedForAConfirmationSeesTheNewPeriod() throws Exception {
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection confirmation = PostgresTestDatabase.shared().connectAsSuperuser()) {
      confirmation.setAutoCommit(false);
      lock(confirmation, "select 1 from public.usage where tenant_id = ? for update");
      Future<PaymentDetails> purchase =
          thread.submit(() -> create.execute(command(PaymentMethod.PIX)));
      awaitLockWaiter("%from public.usage%for update%");
      try (PreparedStatement period =
          confirmation.prepareStatement(
              "insert into public.subscriptions (tenant_id, id, plan_code, starts_at, ends_at,"
                  + " payment_id) values (?, gen_random_uuid(), 'PRO', now(),"
                  + " now() + interval '30 days', ?)")) {
        period.setObject(1, a.value());
        period.setObject(2, PaymentFixture.confirmed(a, Instant.now()));
        period.executeUpdate();
      }
      confirmation.commit();

      assertThatThrownBy(() -> result(purchase)).hasCauseInstanceOf(PaidPlanInForceException.class);
    } finally {
      thread.shutdownNow();
    }
    assertThat(provider.charges()).isZero();
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD CONFIRMED 4990 0");
    assertThat(PaymentFixture.audited(a)).isEmpty();
  }

  /** Reconhecido como OWNER, e não mais quando a compra é guardada. */
  @Test
  void whoLostTheRoleMeanwhileBuysNothing() throws SQLException {
    owner(a);
    TenantAccessScenario.changeRole(a, owner.identityId(), "ADMIN");
    assertThatThrownBy(() -> create.execute(command(PaymentMethod.PIX)))
        .isInstanceOf(PermissionDeniedException.class);

    TenantAccessScenario.revoke(a, owner.identityId());
    assertThatThrownBy(() -> create.execute(command(PaymentMethod.PIX)))
        .isInstanceOf(TenantNotFoundException.class);
    assertNothingHappened();
  }

  /** A trilha e o pagamento são guardados juntos ou não são, e ninguém é cobrado. */
  @Test
  void aFailingAuditLeavesNoPaymentAndARetryWorks() throws SQLException {
    CreatePaymentCommand command = command(PaymentMethod.PIX);
    CreatePaymentUseCase failing =
        useCase(record -> {
          audit.execute(record);
          throw new IllegalStateException("audit failure injected after the insert");
        });

    assertThatThrownBy(() -> failing.execute(command)).isInstanceOf(IllegalStateException.class);
    assertNothingHappened();

    assertThat(create.execute(command).status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  // ------------------------------------------------------------------------------------ o provedor

  /** O provedor simulado, com o que o teste fizer enquanto ele responde. */
  private static final class ControlledGateway implements PaymentGateway {

    private final AtomicInteger charges = new AtomicInteger();
    private volatile SimulatedScenario scenario = SimulatedScenario.APPROVED;
    private volatile Function<Payment, ChargeOutcome> answer = this::simulated;

    void whenAsked(Function<Payment, ChargeOutcome> answer) {
      this.answer = answer;
    }

    ChargeOutcome simulated(Payment payment) {
      return new SimulatedPaymentGateway(scenario, Clock.systemUTC())
          .requestCharge(payment, SyntheticPayer.PAYER);
    }

    int charges() {
      return charges.get();
    }

    @Override
    public PaymentEnvironment environment() {
      return PaymentEnvironment.SIMULATED;
    }

    @Override
    public PaymentProvider provider() {
      return PaymentProvider.SIMULATED;
    }

    @Override
    public Set<PaymentMethod> methods() {
      return EnumSet.allOf(PaymentMethod.class);
    }

    @Override
    public boolean needsCard(PaymentMethod method) {
      return false;
    }

    @Override
    public Optional<CardAuthenticationSession> openCardAuthentication() {
      return Optional.empty();
    }

    @Override
    public Optional<CardPublicKey> cardPublicKey() {
      return Optional.empty();
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment, Payer payer) {
      charges.incrementAndGet();
      return answer.apply(payment);
    }

    @Override
    public ChargeObservation findCharge(ProviderReference reference) {
      throw new AssertionError("Nothing in this test asks what happened to a charge");
    }
  }

  private CreatePaymentUseCase useCase(RecordAuditEventUseCase trail) {
    return new DefaultCreatePaymentUseCase(
        guard,
        transactions,
        planOffer,
        paidPlanInForce,
        endedPeriods,
        membershipRole,
        store,
        announcements,
        checks,
        Optional.of(provider),
        trail,
        confirmation);
  }

  private CreatePaymentCommand command(PaymentMethod method) {
    return command(access, method);
  }

  private static CreatePaymentCommand command(TenantAccess buyer, PaymentMethod method) {
    return new CreatePaymentCommand(
        buyer, "compra-" + UUID.randomUUID(), PaidPlan.PRO, method, SyntheticPayer.PAYER);
  }

  private AuthenticatedIdentity owner(TenantId tenant) {
    String subject = "compradora-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private String event(String action, PaymentDetails payment) {
    PaymentId id = payment.id();
    return action + " " + id + " " + owner.identityId();
  }

  private void assertNothingHappened() throws SQLException {
    assertThat(provider.charges()).isZero();
    assertThat(PaymentFixture.of(a)).isEmpty();
    assertThat(PaymentFixture.audited(a)).isEmpty();
  }

  // ---------------------------------------------------------------------------------- concorrência

  private void lock(Connection connection, String query) {
    try (PreparedStatement statement = connection.prepareStatement(query)) {
      statement.setObject(1, a.value());
      statement.executeQuery().close();
    } catch (SQLException failure) {
      throw new AssertionError(failure);
    }
  }

  /**
   * Uma leitura do teste dentro da resposta do provedor, onde nenhuma exceção verificada pode sair.
   */
  private static <T> T read(Callable<T> reading) {
    try {
      return reading.call();
    } catch (Exception failure) {
      throw new AssertionError(failure);
    }
  }
}
