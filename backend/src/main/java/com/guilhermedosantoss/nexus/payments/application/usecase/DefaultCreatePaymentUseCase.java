package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link CreatePaymentUseCase} padrão: três passos, e nenhuma transação de banco aberta durante o
 * segundo (ADR-007, seção 3).
 *
 * <ol>
 *   <li><b>Guardar a intenção.</b> Uma transação decide se há algo a cobrar e grava o pagamento
 *       como {@code CREATED}. Se a aplicação cair depois disso, o pagamento está aqui, e nenhuma
 *       cobrança pode existir no provedor sem um pagamento que a explique.
 *   <li><b>Pedir ao provedor.</b> Pode levar segundos. Nenhuma conexão, nenhum lock e nenhuma outra
 *       requisição da organização espera por ele.
 *   <li><b>Guardar a resposta.</b> Uma segunda transação move o pagamento. A resposta que não veio
 *       também é guardada, como {@code PROCESSING}, e bloqueia outra cobrança até que se saiba o
 *       resultado.
 * </ol>
 *
 * <p><b>A ordem dentro da primeira transação, e o motivo.</b>
 *
 * <ol>
 *   <li>O estado do plano da organização é bloqueado e o preço é lido ({@code entitlements}). Daqui
 *       em diante, as compras da mesma organização acontecem uma depois da outra.
 *   <li>A chave e, depois, a cobrança aberta: o que já existe é respondido ou abandonado.
 *   <li>O novo pagamento é guardado.
 *   <li>Só agora: há um período pago em vigor? Toda espera que uma confirmação poderia encerrar já
 *       ficou para trás, então a resposta não está velha quando é usada ({@link
 *       PaymentStore#insert}). Se houver, tudo é desfeito.
 *   <li>Não há, então o anterior, se existiu, terminou: o fim dele vai para a trilha agora, caso a
 *       rotina da plataforma ainda não o tenha escrito. O período que está sendo comprado começa
 *       depois, em outra transação ({@link RecordEndedPeriodsUseCase}).
 *   <li>O vínculo de quem pede é bloqueado e a permissão é decidida de novo com o papel que a
 *       pessoa tem agora: quem o perdeu enquanto a requisição estava a caminho não compra nada.
 *   <li>Por último, os eventos de auditoria dos pagamentos: a cobrança abandonada, se houve uma, e
 *       a nova.
 * </ol>
 *
 * <p>Os locks seguem o ADR-006: {@code usage}, {@code payments}, a linha de um período que
 * terminou, {@code memberships}. A segunda transação bloqueia um único pagamento.
 *
 * <p><b>A segunda transação não pergunta de novo pela permissão.</b> A cobrança já foi pedida:
 * mesmo que a pessoa tenha perdido o papel nesse meio-tempo, a plataforma ainda precisa saber o que
 * o provedor respondeu.
 */
public final class DefaultCreatePaymentUseCase implements CreatePaymentUseCase {

  /**
   * Por quanto tempo um Pix pode ser pago ({@code GOV-38}). O provedor pode responder outro prazo.
   */
  static final Duration PIX_VALIDITY = Duration.ofMinutes(30);

  /**
   * Quantas vezes a resposta é aplicada de novo depois que outra transação mudou o pagamento
   * primeiro. Um pagamento aberto muda poucas vezes em toda a sua vida, então a terceira perda
   * seguida é um defeito.
   */
  private static final int STORE_ATTEMPTS = 3;

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final LockProPlanOfferUseCase planOffer;
  private final IsPaidPlanInForceUseCase paidPlanInForce;
  private final RecordEndedPeriodsUseCase endedPeriods;
  private final LockMembershipRoleUseCase membershipRole;
  private final PaymentStore store;
  private final Optional<PaymentGateway> gateway;
  private final RecordAuditEventUseCase audit;

  /**
   * @param gateway o provedor deste ambiente; vazio onde não há compra disponível
   */
  public DefaultCreatePaymentUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      LockProPlanOfferUseCase planOffer,
      IsPaidPlanInForceUseCase paidPlanInForce,
      RecordEndedPeriodsUseCase endedPeriods,
      LockMembershipRoleUseCase membershipRole,
      PaymentStore store,
      Optional<PaymentGateway> gateway,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.planOffer = Objects.requireNonNull(planOffer, "planOffer");
    this.paidPlanInForce = Objects.requireNonNull(paidPlanInForce, "paidPlanInForce");
    this.endedPeriods = Objects.requireNonNull(endedPeriods, "endedPeriods");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
    this.store = Objects.requireNonNull(store, "store");
    this.gateway = Objects.requireNonNull(gateway, "gateway");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public PaymentDetails execute(CreatePaymentCommand command) {
    Objects.requireNonNull(command, "command");
    guard.require(command.access(), Permission.PLAN_SUBSCRIBE, ResourceFacts.none());
    IdempotencyKey key = IdempotencyKey.of(command.idempotencyKey());
    PaymentGateway provider = gateway.orElseThrow(PurchasesUnavailableException::new);

    TenantContext context = command.access().context();
    Purchase purchase =
        transactions.execute(context, () -> start(command, key, provider.provider()));
    StoredPayment current =
        purchase.isNew() ? charge(context, provider, purchase.payment()) : purchase.payment();
    return StoredPaymentDetails.of(current);
  }

  /** O que a primeira transação encontrou ou guardou. Só um pagamento novo é pedido ao provedor. */
  private record Purchase(StoredPayment payment, boolean isNew) {}

  private Purchase start(CreatePaymentCommand command, IdempotencyKey key, PaymentProvider from) {
    TenantContext context = command.access().context();
    PlanOffer offer = planOffer.execute(context);
    RequestFingerprint fingerprint = PurchaseFingerprint.of(command.plan(), command.method());

    Optional<StoredPayment> repeated = store.findByKey(context.tenantId(), key);
    if (repeated.isPresent()) {
      requireStillAllowed(context);
      if (!repeated.get().fingerprint().equals(fingerprint)) {
        throw new PaymentKeyReusedException();
      }
      return new Purchase(repeated.get(), false);
    }

    Optional<StoredPayment> open = store.findOpen(context.tenantId());
    if (open.isPresent() && open.get().payment().method() == command.method()) {
      requireStillAllowed(context);
      return new Purchase(open.get(), false);
    }
    Optional<StoredPayment> givenUp = open.map(this::giveUp);

    // Ninguém mais cria um pagamento enquanto o estado do plano está bloqueado, então nada pode
    // estar no caminho. As constraints do banco continuam com a última palavra.
    StoredPayment created =
        store
            .insert(newPayment(command, offer), from, key, fingerprint)
            .orElseThrow(PaymentInProgressException::new);
    if (paidPlanInForce.execute(context)) {
      throw new PaidPlanInForceException();
    }
    endedPeriods.execute(context);
    requireStillAllowed(context);
    givenUp.ifPresent(canceled -> record(context, AuditAction.PAYMENT_CANCELED, canceled));
    record(context, AuditAction.PAYMENT_CREATED, created);
    return new Purchase(created, true);
  }

  private static Payment newPayment(CreatePaymentCommand command, PlanOffer offer) {
    TenantContext context = command.access().context();
    Optional<Instant> deadline =
        command.method().waitsForPayer()
            ? Optional.of(offer.offeredAt().plus(PIX_VALIDITY))
            : Optional.empty();
    return Payment.create(
        context.tenantId(),
        context.identityId(),
        new PurchaseTerms(command.plan(), offer.price(), offer.periodDays()),
        command.method(),
        deadline);
  }

  /**
   * Fecha a cobrança aberta porque a organização escolheu outro método. Só um Pix que espera por
   * quem paga: qualquer outra pode já ter levado o dinheiro. O código do Pix ainda pode ser pago no
   * provedor, e o dinheiro seria então uma divergência, nunca um segundo período ({@code GOV-39}).
   */
  private StoredPayment giveUp(StoredPayment open) {
    if (open.payment().status() != PaymentStatus.AWAITING_PAYMENT) {
      throw new PaymentInProgressException();
    }
    Payment canceled = open.payment().giveUp().orElseThrow();
    return store
        .update(canceled, Optional.empty(), open.version())
        // Mudou enquanto esta requisição lia: pode ter acabado de ser paga.
        .orElseThrow(PaymentInProgressException::new);
  }

  /** Os passos dois e três. */
  private StoredPayment charge(
      TenantContext context, PaymentGateway provider, StoredPayment created) {
    ChargeOutcome outcome;
    try {
      outcome = provider.requestCharge(created.payment());
    } catch (RuntimeException defect) {
      // O gateway responde com um valor aconteça o que acontecer no provedor, então isto é um
      // defeito nosso, e a requisição falha. Mas ele pode ter ocorrido depois de a cobrança ser
      // feita: o pagamento fica em dúvida, como quando a resposta não chega.
      try {
        store(context, created, new ChargeOutcome.Unknown());
      } catch (RuntimeException another) {
        defect.addSuppressed(another);
      }
      throw defect;
    }
    try {
      return store(context, created, outcome);
    } catch (RuntimeException failure) {
      // As respostas gerais da plataforma para uma falha do banco dizem que nada mudou. Aqui algo
      // mudou, no provedor.
      throw new ChargeResultNotStoredException(failure);
    }
  }

  /**
   * Guarda o que o provedor respondeu. Uma notificação ou a reconciliação pode mudar o pagamento
   * entre a leitura e a escrita; a resposta é então aplicada ao pagamento como ele está agora,
   * porque pode trazer uma referência que ninguém mais tem.
   */
  private StoredPayment store(TenantContext context, StoredPayment created, ChargeOutcome outcome) {
    Optional<PixCode> code =
        outcome instanceof ChargeOutcome.AwaitingPayer waiting
            ? Optional.of(waiting.code())
            : Optional.empty();
    return transactions.execute(
        context,
        () -> {
          for (int attempt = 0; attempt < STORE_ATTEMPTS; attempt++) {
            StoredPayment current =
                store
                    .find(context.tenantId(), created.payment().id())
                    .orElseThrow(() -> new IllegalStateException("The payment is gone"));
            Payment changed = apply(outcome, current.payment());
            boolean codeIsNews =
                code.isPresent() && current.pixCode().isEmpty() && !changed.status().isTerminal();
            if (changed == current.payment() && !codeIsNews) {
              return current;
            }
            Optional<StoredPayment> stored = store.update(changed, code, current.version());
            if (stored.isPresent()) {
              recordOutcome(context, current.payment().status(), stored.get());
              return stored.get();
            }
          }
          throw new IllegalStateException("The payment kept changing while its answer was stored");
        });
  }

  /**
   * O pagamento depois da resposta; a mesma instância quando ela não traz nada novo.
   *
   * <p>A resposta é a informação mais antiga que se pode ter sobre a cobrança. O que se soube
   * enquanto ela viajava veio de perguntar ao provedor pela própria cobrança; por isso uma resposta
   * que só diz "ainda não sei", ou "nunca foi feita", move um pagamento de que ninguém tinha
   * notícia, e nenhum outro. A referência vale a pena guardar em qualquer caso.
   */
  private static Payment apply(ChargeOutcome outcome, Payment payment) {
    Payment known = outcome.chargeReference().flatMap(payment::identifyAs).orElse(payment);
    if (known.status().isTerminal()) {
      return known;
    }
    boolean unheardOf = known.status() == PaymentStatus.CREATED;
    Optional<Payment> moved =
        switch (outcome) {
          case ChargeOutcome.AwaitingPayer waiting -> known.awaitPayer(waiting.deadline());
          case ChargeOutcome.Declined declined -> known.decline();
          case ChargeOutcome.InProgress progress ->
              unheardOf ? known.startProcessing() : Optional.empty();
          case ChargeOutcome.Unknown doubt ->
              unheardOf ? known.startProcessing() : Optional.empty();
          case ChargeOutcome.NotCreated none ->
              unheardOf ? known.cancelVerified() : Optional.empty();
        };
    return moved.orElse(known);
  }

  /**
   * A resposta que encerrou o pagamento é um evento da organização; a que o deixou aberto não é, e
   * o histórico de estados já a registra.
   */
  private void recordOutcome(TenantContext context, PaymentStatus before, StoredPayment stored) {
    PaymentStatus now = stored.payment().status();
    if (now == before) {
      return;
    }
    if (now == PaymentStatus.DECLINED) {
      record(context, AuditAction.PAYMENT_DECLINED, stored);
    } else if (now == PaymentStatus.CANCELED) {
      record(context, AuditAction.PAYMENT_CANCELED, stored);
    }
  }

  private void record(TenantContext context, AuditAction action, StoredPayment payment) {
    audit.execute(new AuditRecord(context, action, payment.payment().id().toString()));
  }

  // O papel que a pessoa tem agora, sob um lock mantido até o commit, submetido de novo à matriz.
  private void requireStillAllowed(TenantContext context) {
    TenantRole role = membershipRole.execute(context).orElseThrow(TenantNotFoundException::new);
    if (!guard.decideForRole(role, Permission.PLAN_SUBSCRIBE, ResourceFacts.none()).allowed()) {
      throw new PermissionDeniedException();
    }
  }
}
