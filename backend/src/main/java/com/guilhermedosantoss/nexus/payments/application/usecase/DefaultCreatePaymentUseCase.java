package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.EncryptedCard;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentCheck;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 *       resultado. Se uma notificação já trouxe outra cobrança deste pagamento, ele fica com a
 *       primeira, e a da resposta é anotada para a reconciliação perguntar por ela: as duas podem
 *       receber dinheiro.
 * </ol>
 *
 * <p><b>A ordem dentro da primeira transação, e o motivo.</b>
 *
 * <ol>
 *   <li>O estado do plano da organização é bloqueado e o preço é lido ({@code entitlements}). Daqui
 *       em diante, as compras da mesma organização acontecem uma depois da outra.
 *   <li>A chave e, depois, a cobrança aberta: o que já existe é respondido, ou está no caminho. Uma
 *       compra nova que o provedor não faria, por outro meio, sem o cartão ou sem a autenticação
 *       dele, é recusada aqui.
 *   <li>O novo pagamento é guardado.
 *   <li>Só agora: há um período pago em vigor? Toda espera que uma confirmação poderia encerrar já
 *       ficou para trás, então a resposta não está velha quando é usada ({@link
 *       PaymentStore#insert}). Se houver, tudo é desfeito.
 *   <li>Não há, então o anterior, se existiu, terminou: o fim dele vai para a trilha agora, caso a
 *       rotina da plataforma ainda não o tenha escrito. O período que está sendo comprado começa
 *       depois, em outra transação ({@link RecordEndedPeriodsUseCase}).
 *   <li>O vínculo de quem pede é bloqueado e a permissão é decidida de novo com o papel que a
 *       pessoa tem agora: quem o perdeu enquanto a requisição estava a caminho não compra nada.
 *   <li>O provedor anunciou alguma cobrança pela qual ainda não respondeu? Se sim, tudo é desfeito.
 *   <li>Por último, o evento de auditoria do novo pagamento.
 * </ol>
 *
 * <p><b>Uma cobrança aberta por outro método está no caminho</b> ({@code R-20}, ADR-007, seção 5).
 * Ela não é cancelada aqui: o código de um Pix continua podendo ser pago no provedor, que não
 * documenta uma forma de invalidá-lo, e cancelar só deste lado deixaria a organização pagar duas
 * vezes. O que se faz é perguntar ao provedor por ela, sem transação aberta, pelo mesmo caminho que
 * confirma qualquer pagamento ({@link ConfirmPaymentUseCase}), e decidir a compra de novo, uma
 * única vez, sobre o que ficou gravado:
 *
 * <ul>
 *   <li>foi paga: o plano dela foi ativado, e a nova compra encontra um período em vigor;
 *   <li>o provedor a mostra encerrada sem dinheiro: a nova cobrança é feita;
 *   <li>ainda espera, ou ninguém sabe: a nova compra é recusada. <strong>"Pendente" não garante que
 *       ela nunca será paga.</strong> A reconciliação continua perguntando, e a organização fica
 *       livre quando a cobrança terminar.
 * </ul>
 *
 * <p><b>Uma cobrança que o provedor anunciou e pela qual ainda não respondeu</b> também impede a
 * nova, mesmo que o pagamento dela já tenha terminado aqui ({@link NotifiedCharges#unsettled}): um
 * pagamento pode ter mais de uma cobrança no provedor, e a que se conhece ter sido recusada nada
 * diz sobre a outra. A reconciliação pergunta por ela em segundos; se o provedor nunca responder, a
 * espera termina com a do dinheiro atrasado ({@link PaymentCheck#mayBringMoney}).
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

  private static final Logger LOG = LoggerFactory.getLogger(DefaultCreatePaymentUseCase.class);

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final LockProPlanOfferUseCase planOffer;
  private final IsPaidPlanInForceUseCase paidPlanInForce;
  private final RecordEndedPeriodsUseCase endedPeriods;
  private final LockMembershipRoleUseCase membershipRole;
  private final PaymentStore store;
  private final NotifiedCharges announcements;
  private final PaymentCheckQueue checks;
  private final Optional<PaymentGateway> gateway;
  private final RecordAuditEventUseCase audit;
  private final ConfirmPaymentUseCase confirmation;

  /**
   * @param gateway o provedor deste ambiente; vazio onde não há compra disponível
   * @param confirmation o único caminho que pergunta ao provedor e muda um pagamento pela resposta
   */
  public DefaultCreatePaymentUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      LockProPlanOfferUseCase planOffer,
      IsPaidPlanInForceUseCase paidPlanInForce,
      RecordEndedPeriodsUseCase endedPeriods,
      LockMembershipRoleUseCase membershipRole,
      PaymentStore store,
      NotifiedCharges announcements,
      PaymentCheckQueue checks,
      Optional<PaymentGateway> gateway,
      RecordAuditEventUseCase audit,
      ConfirmPaymentUseCase confirmation) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.planOffer = Objects.requireNonNull(planOffer, "planOffer");
    this.paidPlanInForce = Objects.requireNonNull(paidPlanInForce, "paidPlanInForce");
    this.endedPeriods = Objects.requireNonNull(endedPeriods, "endedPeriods");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
    this.store = Objects.requireNonNull(store, "store");
    this.announcements = Objects.requireNonNull(announcements, "announcements");
    this.checks = Objects.requireNonNull(checks, "checks");
    this.gateway = Objects.requireNonNull(gateway, "gateway");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.confirmation = Objects.requireNonNull(confirmation, "confirmation");
  }

  @Override
  public PaymentDetails execute(CreatePaymentCommand command) {
    Objects.requireNonNull(command, "command");
    guard.require(command.access(), Permission.PLAN_SUBSCRIBE, ResourceFacts.none());
    IdempotencyKey key = IdempotencyKey.of(command.idempotencyKey());
    PaymentGateway provider = gateway.orElseThrow(PurchasesUnavailableException::new);
    TenantContext context = command.access().context();
    Supplier<Purchase> decision =
        () -> transactions.execute(context, () -> start(command, key, provider));
    Purchase purchase = decision.get();
    if (purchase.standing() == Standing.IN_THE_WAY) {
      askAbout(context, purchase.payment());
      purchase = afterAsking(decision);
    }
    return StoredPaymentDetails.of(
        switch (purchase.standing()) {
          case NEW -> charge(command, provider, purchase.payment());
          case RESUMED -> purchase.payment();
          case IN_THE_WAY -> throw new PaymentInProgressException();
        });
  }

  /** O que a primeira transação encontrou ou guardou, e o que isso é para esta compra. */
  private record Purchase(StoredPayment payment, Standing standing) {}

  private enum Standing {
    /** Guardado agora: é o único que se pede ao provedor. */
    NEW,
    /** Já existia e responde a esta requisição. */
    RESUMED,
    /** É de outro método, e impede a compra enquanto não terminar. */
    IN_THE_WAY
  }

  /**
   * Uma pergunta por requisição. O resultado não é lido daqui: quem decide é o que ficou gravado,
   * que a compra relê sob o lock do plano.
   *
   * <p>Sem a referência da cobrança não há por que perguntar, e o prazo sozinho não decide nada:
   * esse caso é da reconciliação, que sabe se o provedor anunciou alguma cobrança.
   *
   * <p>O resultado vai para o log porque a métrica das consultas é da reconciliação, e um pagamento
   * que muda aqui não passa por ela.
   */
  private void askAbout(TenantContext context, StoredPayment open) {
    boolean mayHaveAnotherCharge = true;
    ConfirmationOutcome outcome =
        confirmation.execute(
            ConfirmPaymentCommand.aboutItsCharge(
                context, open.payment().id(), Optional.empty(), mayHaveAnotherCharge));
    LOG.info(
        "Payment {} was asked about before a purchase by another method: {}",
        open.payment().id(),
        outcome);
  }

  /**
   * A mesma decisão, com outra promessa em caso de falha: a consulta que acabou de ser feita pode
   * ter mudado o pagamento anterior, então a resposta geral, "nada foi alterado", não vale mais. As
   * recusas não mudam: cada uma diz o que é.
   */
  private static Purchase afterAsking(Supplier<Purchase> decision) {
    try {
      return decision.get();
    } catch (NexusException refusal) {
      throw refusal;
    } catch (RuntimeException failure) {
      throw new PurchaseNotDecidedException(failure);
    }
  }

  private Purchase start(CreatePaymentCommand command, IdempotencyKey key, PaymentGateway from) {
    TenantContext context = command.access().context();
    PlanOffer offer = planOffer.execute(context);
    RequestFingerprint fingerprint = PurchaseFingerprint.of(command.plan(), command.method());

    Optional<StoredPayment> repeated = store.findByKey(context.tenantId(), key);
    if (repeated.isPresent()) {
      requireStillAllowed(context);
      if (!repeated.get().fingerprint().equals(fingerprint)) {
        throw new PaymentKeyReusedException();
      }
      return new Purchase(repeated.get(), Standing.RESUMED);
    }

    Optional<StoredPayment> open = store.findOpen(context.tenantId());
    boolean sameMethod =
        open.filter(charge -> charge.payment().method() == command.method()).isPresent();
    // Uma compra que já existe continua, mesmo se o meio deixou de ser oferecido. Uma nova é
    // recusada antes de se perguntar por outra cobrança por causa de uma que não será feita.
    if (!sameMethod && !from.methods().contains(command.method())) {
      throw new PaymentMethodUnavailableException();
    }
    // Pelo mesmo motivo. A que já existe não precisa do cartão, que a página perdeu ao recarregar.
    if (!sameMethod && from.needsCard(command.method())) {
      requireCard(command);
    }
    if (open.isPresent()) {
      // Antes de qualquer resposta sobre a cobrança, e antes de se perguntar por ela ao provedor.
      requireStillAllowed(context);
      return new Purchase(open.get(), sameMethod ? Standing.RESUMED : Standing.IN_THE_WAY);
    }

    // Ninguém mais cria um pagamento enquanto o estado do plano está bloqueado, então nada pode
    // estar no caminho. As constraints do banco continuam com a última palavra.
    StoredPayment created =
        store
            .insert(newPayment(command, offer), from.provider(), key, fingerprint)
            .orElseThrow(PaymentInProgressException::new);
    if (paidPlanInForce.execute(context)) {
      throw new PaidPlanInForceException();
    }
    endedPeriods.execute(context);
    requireStillAllowed(context);
    if (anotherChargeMayBringMoney(context.tenantId(), offer.offeredAt())) {
      throw new PaymentInProgressException();
    }
    record(context, AuditAction.PAYMENT_CREATED, created);
    return new Purchase(created, Standing.NEW);
  }

  /** O cartão, e a autenticação de quem o porta quando o meio a exige. */
  private static void requireCard(CreatePaymentCommand command) {
    EncryptedCard card = command.payer().card().orElseThrow(CardRequiredException::new);
    if (command.method().needsCardAuthentication() && card.authentication().isEmpty()) {
      throw new CardAuthenticationRequiredException();
    }
  }

  private boolean anotherChargeMayBringMoney(TenantId tenantId, Instant now) {
    return announcements.unsettled(tenantId).stream()
        .anyMatch(charge -> PaymentCheck.mayBringMoney(charge.announcedAt(), now));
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

  /** Os passos dois e três. */
  private StoredPayment charge(
      CreatePaymentCommand command, PaymentGateway provider, StoredPayment created) {
    TenantContext context = command.access().context();
    ChargeOutcome outcome;
    try {
      outcome = provider.requestCharge(created.payment(), command.payer());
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
            Optional<ProviderReference> second = secondCharge(outcome, current.payment());
            if (second.isPresent()) {
              follow(context, current.payment(), second.get());
              return current;
            }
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
   * A cobrança da resposta, quando o pagamento já é conhecido por outra: o provedor fez duas, e
   * anunciou a primeira antes de responder com a segunda.
   */
  private static Optional<ProviderReference> secondCharge(ChargeOutcome outcome, Payment payment) {
    return outcome
        .chargeReference()
        .filter(
            charge -> payment.providerReference().filter(own -> !own.equals(charge)).isPresent());
  }

  /**
   * O pagamento continua com a primeira cobrança, e o código da segunda não é entregue a ninguém.
   * Mas ela existe no provedor e pode receber dinheiro: entra na fila das anunciadas, e o que se
   * souber dela segue o caminho de qualquer outra ({@link ConfirmPaymentUseCase}).
   */
  private void follow(TenantContext context, Payment payment, ProviderReference second) {
    boolean waiting =
        announcements.announce(
            context.tenantId(),
            payment.id(),
            second,
            DefaultReceivePaymentNotificationUseCase.MOST_WAITING_CHARGES);
    checks.reopen(context.tenantId(), payment.id(), DefaultReceivePaymentNotificationUseCase.PAUSE);
    LOG.warn(
        "The provider answered the purchase of payment {} with a second charge {}, {}",
        payment.id(),
        second.value(),
        waiting ? "which will be asked about" : "which is not followed: too many wait already");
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
