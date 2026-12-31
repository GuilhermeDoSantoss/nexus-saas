package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.LockedPayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link ConfirmPaymentUseCase} padrão: lê o pagamento, consulta o provedor sem nenhuma transação
 * aberta e aplica a resposta em uma transação (ADR-007, seção 7).
 *
 * <p><b>A ordem dentro dessa transação, e o motivo.</b>
 *
 * <ol>
 *   <li>O estado do plano da organização é bloqueado, e depois o pagamento (ADR-006: {@code usage}
 *       antes de {@code payments}). Confirmações do mesmo pagamento acontecem uma depois da outra,
 *       e o mesmo vale para as de dois pagamentos da mesma organização, para uma compra e para a
 *       criação de um projeto.
 *   <li>O relógio é lido, com todas as esperas já feitas: este é o instante da confirmação e o
 *       primeiro do período.
 *   <li>O pagamento, como está agora e não como estava quando o provedor foi consultado, diz o que
 *       a resposta faz com ele. Uma segunda confirmação o encontra confirmado e não faz nada.
 *   <li>O pagamento é gravado, o período começa, os eventos são registrados. Uma falha em qualquer
 *       um deles desfaz os outros, e o pagamento espera pela próxima vez em que alguém perguntar.
 * </ol>
 *
 * <p><b>Sobre o que se pergunta.</b> Também se pergunta sobre um pagamento que terminou sem
 * dinheiro: é assim que se encontra o dinheiro que chega atrasado. Sobre um confirmado, só quando o
 * próprio provedor anunciou alguma coisa ({@code PAY-05}): o que poderia mudá-lo, a saída do
 * dinheiro, não é automatizado ({@code GOV-39}), mas precisa ser notado. Sobre um pagamento de um
 * provedor que não é o deste ambiente não há como perguntar.
 *
 * <p><b>Um pagamento confirmado que o provedor passa a mostrar recusado ou cancelado</b> continua
 * confirmado, e o período que ele comprou continua valendo: a resposta pode ser antiga, e tirar o
 * plano de quem pagou é uma decisão de uma pessoa (ADR-012). O que acontece é o registro, que gera
 * um alerta até alguém apurar ({@link PaymentContradictionLog}).
 *
 * <p><b>Uma cobrança que outra pessoa nomeia</b>, um operador ou a notificação do provedor, é só
 * uma alegação: o provedor é consultado sobre ela, e o que vale é o pagamento a que a resposta diz
 * que ela pertence.
 *
 * <ul>
 *   <li>Este pagamento, que não conhece a própria cobrança porque a resposta à criação se perdeu: a
 *       referência é gravada, e a resposta se aplica como qualquer outra. Um cartão recusado libera
 *       a organização sem que ninguém precise olhar o painel do provedor.
 *   <li>Este pagamento, que já tem outra cobrança: a primeira fica, e o dinheiro da segunda é
 *       registrado como o que é. Enquanto a segunda ainda está sendo decidida, ainda não há
 *       resposta.
 *   <li>Outro pagamento: nada muda aqui, e outra alegação ainda pode estar certa.
 * </ul>
 *
 * <p><b>O que um Pix não pago precisa para expirar</b> ({@link Payment#unpaidFrom}), e a
 * organização poder comprar de novo. Nos dois casos o prazo já tinha acabado quando a pergunta foi
 * feita; do contrário, um pagamento feito enquanto a resposta viajava se perderia.
 *
 * <ul>
 *   <li>Com uma referência, o provedor precisa mostrá-lo como não pago. Nenhuma resposta não é uma
 *       resposta: o pagamento continua aberto e será consultado de novo.
 *   <li>Sem referência não há por onde perguntar, e o relógio basta: o código para pagar vinha na
 *       mesma resposta que se perdeu, então ninguém nunca o teve. Se mesmo assim aparecer dinheiro,
 *       a notificação traz a cobrança e o dinheiro é uma divergência. Enquanto o provedor não
 *       respondeu sobre uma cobrança que ele anunciou, há por onde perguntar, e o relógio não
 *       decide nada ({@link ConfirmPaymentCommand#mayHaveAnotherCharge}).
 * </ul>
 *
 * <p>Um cartão nunca expira: a cobrança acontece na hora, e pode ter sido paga (ADR-007, seção 3).
 *
 * <p><b>Uma cobrança que ainda está sendo decidida</b> não muda nada. Para um pagamento aberto isso
 * é uma resposta, porque ele será consultado de novo de qualquer forma. Para um que terminou sem
 * dinheiro não é, quando o provedor acabou de anunciar a cobrança: ninguém mais olharia para ela, e
 * o dinheiro pode estar a caminho.
 */
public final class DefaultConfirmPaymentUseCase implements ConfirmPaymentUseCase {

  private static final Logger LOG = LoggerFactory.getLogger(DefaultConfirmPaymentUseCase.class);

  private final TenantTransactionRunner transactions;
  private final PaymentStore store;
  private final PaymentDivergenceLog divergences;
  private final PaymentContradictionLog contradictions;
  private final Optional<PaymentGateway> gateway;
  private final LockProjectQuotaUseCase planState;
  private final ActivateSubscriptionUseCase activation;
  private final RecordAuditEventUseCase audit;

  /**
   * @param gateway o provedor deste ambiente; vazio onde as compras não estão disponíveis
   */
  public DefaultConfirmPaymentUseCase(
      TenantTransactionRunner transactions,
      PaymentStore store,
      PaymentDivergenceLog divergences,
      PaymentContradictionLog contradictions,
      Optional<PaymentGateway> gateway,
      LockProjectQuotaUseCase planState,
      ActivateSubscriptionUseCase activation,
      RecordAuditEventUseCase audit) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.store = Objects.requireNonNull(store, "store");
    this.divergences = Objects.requireNonNull(divergences, "divergences");
    this.contradictions = Objects.requireNonNull(contradictions, "contradictions");
    this.gateway = Objects.requireNonNull(gateway, "gateway");
    this.planState = Objects.requireNonNull(planState, "planState");
    this.activation = Objects.requireNonNull(activation, "activation");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public ConfirmationOutcome execute(ConfirmPaymentCommand command) {
    Objects.requireNonNull(command, "command");
    TenantContext context = command.context();
    PaymentId id = command.paymentId();
    Optional<ProviderReference> announced = command.notified();
    Known known = transactions.read(context, () -> read(context, id));
    Optional<ProviderReference> own = known.payment().providerReference();
    if (known.payment().status() == PaymentStatus.CONFIRMED && announced.isEmpty()) {
      return ConfirmationOutcome.UNCHANGED;
    }
    Optional<ProviderReference> charge = announced.or(() -> own).or(command::located);
    if (charge.isEmpty()) {
      return withNothingToAskBy(command, known);
    }
    ChargeObservation observed = ask(known, charge.get());
    if (observed instanceof ChargeObservation.Answer answer) {
      if (answer.payment().equals(id)) {
        return apply(command, known, charge.get(), answer);
      }
      if (charge.equals(own)) {
        throw new IllegalArgumentException("The provider shows the charge as of another payment");
      }
      // Não é um incidente da plataforma: alguém nomeou a cobrança de outro pagamento. Nada muda
      // aqui, e esta linha diz por quê.
      LOG.warn("The charge said to be of payment {} belongs to another payment", id);
    }
    if (own.isEmpty() && announced.isEmpty() && known.timeToPayIsOver()) {
      return withNothingToAskBy(command, known);
    }
    return observed instanceof ChargeObservation.Unknown
        ? ConfirmationOutcome.NOT_KNOWN
        : ConfirmationOutcome.UNCHANGED;
  }

  /** O pagamento antes de o provedor ser consultado, e a hora do banco naquele momento. */
  private record Known(StoredPayment stored, Instant at) {

    Payment payment() {
      return stored.payment();
    }

    /** Se um Pix aberto pode ser dado como não pago, caso nada o mostre pago. */
    boolean timeToPayIsOver() {
      return !payment().status().isTerminal() && canBeUnpaid(payment(), at);
    }
  }

  private Known read(TenantContext context, PaymentId id) {
    StoredPayment stored =
        store.find(context.tenantId(), id).orElseThrow(PaymentNotFoundException::new);
    return new Known(stored, store.now());
  }

  /** Nenhuma transação está aberta aqui. O que não pode ser consultado não se sabe. */
  private ChargeObservation ask(Known known, ProviderReference charge) {
    return gateway
        .filter(provider -> provider.provider() == known.stored().provider())
        .map(provider -> provider.findCharge(charge))
        .orElseGet(ChargeObservation.Unknown::new);
  }

  /** Ninguém sabe sobre qual cobrança perguntar: só o prazo para pagar um Pix pode decidir algo. */
  private ConfirmationOutcome withNothingToAskBy(ConfirmPaymentCommand command, Known known) {
    TenantContext context = command.context();
    return known.timeToPayIsOver() && !command.mayHaveAnotherCharge()
        ? onLocked(context, known.payment().id(), locked -> expireWithoutAsking(context, locked))
        : ConfirmationOutcome.NOT_KNOWN;
  }

  /** Aplica o que o provedor mostra sobre uma cobrança que ele diz ser deste pagamento. */
  private ConfirmationOutcome apply(
      ConfirmPaymentCommand command,
      Known known,
      ProviderReference charge,
      ChargeObservation.Answer answer) {
    boolean itsOwn = known.payment().providerReference().filter(charge::equals).isPresent();
    if (itsOwn && answer instanceof ChargeObservation.Pending && !known.timeToPayIsOver()) {
      // O que a reconciliação ouve na maioria das vezes: nada a gravar, então nada a bloquear.
      return undecided(command, known.payment());
    }
    return onLocked(
        command.context(),
        known.payment().id(),
        locked -> {
          LockedPayment tied = tie(locked, charge);
          return isTheChargeOf(tied, charge)
              ? applyToIts(command, known, tied, answer)
              : applyToASecond(command.context(), tied, answer);
        });
  }

  /** O provedor ainda não decidiu, e importa saber se há dinheiro por que esperar. */
  private static ConfirmationOutcome undecided(ConfirmPaymentCommand command, Payment payment) {
    PaymentStatus status = payment.status();
    boolean endedWithoutMoney = status.isTerminal() && status != PaymentStatus.CONFIRMED;
    return command.notified().isPresent() && endedWithoutMoney
        ? ConfirmationOutcome.NOT_KNOWN
        : ConfirmationOutcome.UNCHANGED;
  }

  private ConfirmationOutcome applyToIts(
      ConfirmPaymentCommand command,
      Known known,
      LockedPayment locked,
      ChargeObservation.Answer answer) {
    TenantContext context = command.context();
    return switch (answer) {
      case ChargeObservation.Paid paid -> settle(context, locked, paid.received());
      case ChargeObservation.Declined declined ->
          close(context, locked, PaymentContradictionLog.Answer.DECLINED, Payment::decline);
      case ChargeObservation.Canceled canceled ->
          close(
              context,
              locked,
              PaymentContradictionLog.Answer.CANCELED,
              payment -> canceled(payment, locked.lockedAt()));
      case ChargeObservation.Pending pending ->
          known.timeToPayIsOver()
              ? expire(context, locked)
              : undecided(command, locked.stored().payment());
    };
  }

  /**
   * Uma segunda cobrança de um pagamento que segue outra. Só o dinheiro dela importa aqui: recusada
   * ou cancelada, ela não diz nada sobre o pagamento. Enquanto ainda pode ser paga não há resposta,
   * e é preciso perguntar de novo: nada mais olharia para ela.
   */
  private ConfirmationOutcome applyToASecond(
      TenantContext context, LockedPayment locked, ChargeObservation.Answer answer) {
    return switch (answer) {
      case ChargeObservation.Paid paid -> settle(context, locked, paid.received());
      case ChargeObservation.Declined declined -> ConfirmationOutcome.UNCHANGED;
      case ChargeObservation.Canceled canceled -> ConfirmationOutcome.UNCHANGED;
      case ChargeObservation.Pending pending -> ConfirmationOutcome.NOT_KNOWN;
    };
  }

  /**
   * O pagamento com a cobrança que o provedor mostra como sendo dele. Se ele já tem uma, ou ficou
   * sabendo dela enquanto perguntávamos, continua com aquela.
   */
  private LockedPayment tie(LockedPayment locked, ProviderReference charge) {
    Payment payment = locked.stored().payment();
    if (payment.providerReference().isPresent()) {
      return locked;
    }
    Payment identified = payment.identifyAs(charge).orElseThrow();
    return new LockedPayment(store(identified, locked.stored()), locked.lockedAt());
  }

  private static boolean isTheChargeOf(LockedPayment locked, ProviderReference charge) {
    return locked.stored().payment().providerReference().filter(charge::equals).isPresent();
  }

  private ConfirmationOutcome onLocked(
      TenantContext context, PaymentId id, Function<LockedPayment, ConfirmationOutcome> work) {
    return transactions.execute(
        context,
        () -> {
          planState.execute(context);
          LockedPayment locked =
              store
                  .lock(context.tenantId(), id)
                  .orElseThrow(() -> new IllegalStateException("The payment is gone"));
          return work.apply(heard(locked));
        });
  }

  /**
   * Um pagamento que ainda está {@code CREATED} é um cuja criação nunca foi respondida. Ele sai
   * desse estado aqui porque a cobrança dele ficou conhecida por outro caminho, ou porque é um Pix
   * cujo prazo acabou. Antes de qualquer outra coisa, é gravado como em andamento: um pagamento não
   * é confirmado nem expira direto da criação, e o histórico guarda cada passo.
   */
  private LockedPayment heard(LockedPayment locked) {
    StoredPayment stored = locked.stored();
    if (stored.payment().status() != PaymentStatus.CREATED) {
      return locked;
    }
    Payment processing = stored.payment().startProcessing().orElseThrow();
    return new LockedPayment(store(processing, stored), locked.lockedAt());
  }

  private ConfirmationOutcome settle(
      TenantContext context, LockedPayment locked, ReceivedMoney received) {
    return switch (locked.stored().payment().settle(received, locked.lockedAt())) {
      case Settlement.Confirmed confirmed -> {
        store(confirmed.payment(), locked.stored());
        yield activate(context, confirmed.payment(), received);
      }
      case Settlement.AlreadyConfirmed repeated -> ConfirmationOutcome.UNCHANGED;
      case Settlement.Divergent divergent ->
          register(context, divergent)
              ? ConfirmationOutcome.DIVERGENCE_RECORDED
              : ConfirmationOutcome.UNCHANGED;
    };
  }

  private ConfirmationOutcome activate(
      TenantContext context, Payment confirmed, ReceivedMoney received) {
    boolean activated =
        activation.execute(
            new ActivateSubscriptionCommand(
                context,
                confirmed.id().value(),
                confirmed.confirmedAt().orElseThrow(),
                confirmed.terms().periodDays()));
    record(context, AuditAction.PAYMENT_CONFIRMED, confirmed.id());
    if (activated) {
      return ConfirmationOutcome.ACTIVATED;
    }
    register(context, new Settlement.Divergent(DivergenceReason.DUPLICATE_PAYMENT, received));
    return ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD;
  }

  /**
   * O provedor mostra o mesmo dinheiro toda vez que é consultado, então só a primeira vez é um
   * evento.
   *
   * @return se é a primeira vez
   */
  private boolean register(TenantContext context, Settlement.Divergent divergent) {
    boolean isNew = divergences.register(context.tenantId(), divergent);
    if (isNew) {
      record(context, AuditAction.PAYMENT_DIVERGENCE_DETECTED, divergent.received().payment());
    }
    return isNew;
  }

  /** O provedor mostra a cobrança do pagamento como recusada ou cancelada. */
  private ConfirmationOutcome close(
      TenantContext context,
      LockedPayment locked,
      PaymentContradictionLog.Answer answer,
      Function<Payment, Optional<Payment>> observation) {
    Payment payment = locked.stored().payment();
    return payment.status() == PaymentStatus.CONFIRMED
        ? contradict(context, payment.id(), answer)
        : finish(context, locked, observation.apply(payment));
  }

  /**
   * O dinheiro pode estar saindo, e nada mais avisa ninguém. O registro é feito aqui, na transação
   * que ouviu a resposta, e não por quem recebe o resultado: até lá a pergunta pode já estar
   * marcada como respondida, e uma falha no meio não deixaria rastro da única resposta.
   */
  private ConfirmationOutcome contradict(
      TenantContext context, PaymentId payment, PaymentContradictionLog.Answer answer) {
    if (!contradictions.register(context.tenantId(), payment, answer)) {
      return ConfirmationOutcome.UNCHANGED;
    }
    record(context, AuditAction.PAYMENT_CONTRADICTION_DETECTED, payment);
    return ConfirmationOutcome.CONTRADICTED;
  }

  /** Grava o pagamento que terminou sem dinheiro; vazio quando ele já tinha terminado. */
  private ConfirmationOutcome finish(
      TenantContext context, LockedPayment locked, Optional<Payment> closed) {
    if (closed.isEmpty()) {
      return ConfirmationOutcome.UNCHANGED;
    }
    store(closed.get(), locked.stored());
    record(context, eventOf(closed.get().status()), closed.get().id());
    return ConfirmationOutcome.CLOSED_UNPAID;
  }

  /** Um Pix não pago também termina como cancelado no provedor. Depois do prazo, ele expirou. */
  private static Optional<Payment> canceled(Payment payment, Instant now) {
    boolean deadlinePassed =
        payment.expiresAt().filter(deadline -> !now.isBefore(deadline)).isPresent();
    return deadlinePassed ? payment.expire(now) : payment.cancelVerified();
  }

  /** A referência pode ter sido gravada enquanto decidíamos, e então há sobre o que perguntar. */
  private ConfirmationOutcome expireWithoutAsking(TenantContext context, LockedPayment locked) {
    return locked.stored().payment().providerReference().isPresent()
        ? ConfirmationOutcome.NOT_KNOWN
        : expire(context, locked);
  }

  /**
   * Dá um Pix como não pago, se isso ainda vale para o pagamento como está agora: o prazo dele pode
   * ter sido trocado, e ele pode até ter sido confirmado, por uma resposta mais nova que a nossa.
   */
  private ConfirmationOutcome expire(TenantContext context, LockedPayment locked) {
    Payment payment = locked.stored().payment();
    return finish(
        context,
        locked,
        canBeUnpaid(payment, locked.lockedAt())
            ? payment.expire(locked.lockedAt())
            : Optional.empty());
  }

  private static boolean canBeUnpaid(Payment payment, Instant now) {
    return payment.unpaidFrom().filter(moment -> !now.isBefore(moment)).isPresent();
  }

  private static AuditAction eventOf(PaymentStatus unpaid) {
    return switch (unpaid) {
      case DECLINED -> AuditAction.PAYMENT_DECLINED;
      case EXPIRED -> AuditAction.PAYMENT_EXPIRED;
      case CANCELED -> AuditAction.PAYMENT_CANCELED;
      case CREATED, AWAITING_PAYMENT, PROCESSING, CONFIRMED ->
          throw new IllegalStateException("The payment did not end without money");
    };
  }

  private StoredPayment store(Payment changed, StoredPayment read) {
    return store
        .update(changed, Optional.empty(), read.version())
        .orElseThrow(() -> new IllegalStateException("A locked payment was changed by another"));
  }

  private void record(TenantContext context, AuditAction action, PaymentId payment) {
    audit.execute(AuditRecord.bySystem(context, action, payment.toString()));
  }
}
