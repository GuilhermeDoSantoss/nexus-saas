package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.ControlledPaymentGateway;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Uma organização que compra, e o tempo que passa para os pagamentos dela, no PostgreSQL e com a
 * role de runtime: o que os testes da reconciliação e do tratamento por uma pessoa têm em comum.
 * Tudo é real, menos o provedor, que o teste controla. A rotina que reconcilia sozinha está
 * desligada neste contexto: cada teste diz quando um pagamento é reconciliado.
 */
abstract class PaymentJourney {

  @Autowired PermissionGuard guard;
  @Autowired SystemTenantAccess systemAccess;
  @Autowired TenantTransactionRunner transactions;
  @Autowired LockProPlanOfferUseCase planOffer;
  @Autowired IsPaidPlanInForceUseCase paidPlanInForce;
  @Autowired RecordEndedPeriodsUseCase endedPeriods;
  @Autowired LockMembershipRoleUseCase membershipRole;
  @Autowired LockProjectQuotaUseCase planState;
  @Autowired ActivateSubscriptionUseCase activation;
  @Autowired PaymentStore store;
  @Autowired PaymentCheckQueue checks;
  @Autowired NotifiedCharges announcements;
  @Autowired PaymentDivergenceLog divergences;
  @Autowired PaymentContradictionLog contradictions;
  @Autowired RecordAuditEventUseCase audit;
  @Autowired TenantAccessResolver resolver;
  @Autowired StartFreePlanUseCase startFreePlan;
  @Autowired OrganizationRepository organizations;
  @Autowired MembershipRepository memberships;
  @Autowired IdentityRegistry identities;

  final ControlledPaymentGateway provider;
  final AtomicInteger asked = new AtomicInteger();

  TenantAccessScenario scenario;
  ProjectQuotaScenario plans;
  ConfirmPaymentUseCase confirmation;
  CreatePaymentUseCase create;
  ReconcilePaymentUseCase reconcile;
  TenantId a;
  TenantAccess owner;

  PaymentJourney() {
    this(PaymentProvider.SIMULATED);
  }

  /** Para o que depende do provedor com que os pagamentos foram feitos. */
  PaymentJourney(PaymentProvider name) {
    this.provider = new ControlledPaymentGateway(name);
  }

  /**
   * O banco é compartilhado, e a lista do que está vencido tem um limite próprio, peça quem chama o
   * que pedir. Pagamentos demais deixados por outros testes a encheriam: o pagamento de um teste
   * ficaria de fora, e um pagamento que não pode estar lá ficaria de fora por acaso.
   */
  @BeforeEach
  void nothingElseIsDue() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        var statement = superuser.createStatement()) {
      statement.execute(
          "update public.payment_checks set next_check_at = null where next_check_at is not null");
    }
  }

  @BeforeEach
  void anOrganizationOnFree() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    plans = new ProjectQuotaScenario(scenario, startFreePlan);
    confirmation =
        new DefaultConfirmPaymentUseCase(
            transactions,
            store,
            divergences,
            contradictions,
            Optional.of(provider),
            planState,
            activation,
            audit);
    create = purchasing(confirmation);
    reconcile =
        new DefaultReconcilePaymentUseCase(
            systemAccess, transactions, checks, announcements, store, confirmation);
    theProviderAnswersByItself();
    a = plans.organizationOnFree("Reconciliação");
    owner = owner(a);
  }

  // ------------------------------------------------------------------------------------- o cenário

  /** A compra de verdade, que consulta a cobrança aberta por {@code asking}. */
  CreatePaymentUseCase purchasing(ConfirmPaymentUseCase asking) {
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
        audit,
        asking);
  }

  static DuePayment due(TenantId tenant, PaymentId payment) {
    return new DuePayment(tenant, payment);
  }

  /** O provedor simulado responde por conta própria, e cada pergunta é contada. */
  void theProviderAnswersByItself() {
    provider.whenAsked(reference -> {
      asked.incrementAndGet();
      return provider.simulated(reference);
    });
  }

  /** O provedor tem algo a dizer sobre {@code charge}, que ele mostra como sendo do pagamento. */
  void theProviderAnnounces(PaymentId payment, ProviderReference charge) {
    transactions.run(
        new TenantContext(a, Optional.empty()),
        () -> assertThat(announcements.announce(a, payment, charge, 5)).isTrue());
  }

  void bringForward(PaymentId payment) {
    transactions.run(
        new TenantContext(a, Optional.empty()),
        () -> checks.bringForward(a, payment, DefaultGetPaymentUseCase.PAUSE));
  }

  PaymentId buy(PaymentMethod method) {
    return buy(owner, method);
  }

  PaymentId buy(TenantAccess buyer, PaymentMethod method) {
    return create
        .execute(
            new CreatePaymentCommand(
                buyer,
                "compra-" + UUID.randomUUID(),
                PaidPlan.PRO,
                method,
                SyntheticPayer.DOCUMENT))
        .id();
  }

  TenantAccess owner(TenantId tenant) {
    String subject = "proprietaria-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return resolver.resolve(
        new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject), tenant);
  }

  /** O tempo passa para o pagamento, que depois disso está vencido. */
  static void passed(PaymentId payment, Duration time) throws SQLException {
    asIfReplicated(
        "update public.payments set created_at = created_at - make_interval(secs => ?),"
            + " expires_at = expires_at - make_interval(secs => ?) where id = ?",
        (double) time.toSeconds(),
        (double) time.toSeconds(),
        payment.value());
    isDue(payment);
  }

  /**
   * Uma mudança com os triggers desligados, para pôr um registro no passado: eles recusam, com
   * razão, mover as datas do que está guardado sobre um pagamento. Só em testes.
   */
  static void asIfReplicated(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      try (var statement = superuser.createStatement()) {
        statement.execute("set session_replication_role = replica");
      }
      execute(superuser, sql, parameters);
    }
  }

  /** Vencido há tanto tempo que vem antes de qualquer outro pagamento do teste. */
  static void isDue(PaymentId payment) throws SQLException {
    update(
        "update public.payment_checks set next_check_at = timestamptz '2001-01-01 UTC'"
            + " where payment_id = ?",
        payment.value());
  }

  static void update(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(superuser, sql, parameters);
    }
  }

  /** Algo precisa mudar: um comando que não encontra nada é um erro do teste. */
  private static void execute(Connection superuser, String sql, Object... parameters)
      throws SQLException {
    try (PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isPositive();
    }
  }

  /** Comprado, pago e ativo, com o provedor simulado respondendo por conta própria. */
  PaymentId paid() throws SQLException {
    provider.follow(SimulatedScenario.APPROVED);
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    passed(payment, Duration.ofMinutes(1));
    assertThat(reconcile.execute(due(a, payment))).contains(ConfirmationOutcome.ACTIVATED);
    return payment;
  }

  /**
   * Um Pix que o provedor mostrou cancelado, e que por isso deu lugar a um cartão, recusado. Se
   * alguém perguntar por ele de novo, o provedor o mostra pago.
   */
  PaymentId canceledPixThatWillShowMoney() {
    provider.follow(SimulatedScenario.APPROVED);
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(ChargeObservation.Canceled::new);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);
    theProviderAnswersByItself();
    return pix;
  }

  /** O mesmo Pix, depois de a plataforma perguntar de novo e encontrar o dinheiro. */
  PaymentId latePix() throws SQLException {
    PaymentId pix = canceledPixThatWillShowMoney();
    passed(pix, Duration.ofMinutes(10));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    return pix;
  }

  /** Um cartão cuja criação nunca foi respondida, horas atrás; o provedor continua fora. */
  PaymentId lostCard() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    passed(card, Duration.ofHours(5));
    return card;
  }

  // -------------------------------------------------------------------------- leitura do resultado

  static Optional<Instant> nextCheck(PaymentId payment) throws SQLException {
    return instant("select next_check_at from public.payment_checks where payment_id = ?", payment);
  }

  static Optional<Instant> lastCheck(PaymentId payment) throws SQLException {
    return instant("select checked_at from public.payment_checks where payment_id = ?", payment);
  }

  static Instant createdAt(PaymentId payment) throws SQLException {
    return instant("select created_at from public.payments where id = ?", payment).orElseThrow();
  }

  static Instant deadline(PaymentId payment) throws SQLException {
    return instant("select expires_at from public.payments where id = ?", payment).orElseThrow();
  }

  static Optional<Instant> instant(String sql, PaymentId payment) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, payment.value());
      try (var rows = statement.executeQuery()) {
        assertThat(rows.next()).isTrue();
        return Optional.ofNullable(rows.getObject(1, OffsetDateTime.class))
            .map(OffsetDateTime::toInstant);
      }
    }
  }

  static UUID divergenceOf(PaymentId payment) throws SQLException {
    return UUID.fromString(divergencesOf(payment).getFirst());
  }

  static List<String> divergencesOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select id from public.payment_divergences where payment_id = ? order by detected_at",
        payment.value());
  }

  static List<String> historyOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select to_status from public.payment_status_changes where payment_id = ? order by version",
        payment.value());
  }

  /** Os pagamentos dos períodos PRO de {@code tenant}. */
  static List<String> paidPeriods(TenantId tenant) throws SQLException {
    return PaymentFixture.texts(
        "select payment_id from public.subscriptions where tenant_id = ? and plan_code = 'PRO'",
        tenant.value());
  }

  /** O que foi registrado em A sobre pagamentos e planos, e por quem. */
  List<String> events() throws SQLException {
    return PaymentFixture.texts(
        "select concat_ws(' ', action, actor_kind) from public.audit_events"
            + " where tenant_id = ? and resource_type in ('payment', 'subscription')"
            + " order by occurred_at, action",
        a.value());
  }
}
