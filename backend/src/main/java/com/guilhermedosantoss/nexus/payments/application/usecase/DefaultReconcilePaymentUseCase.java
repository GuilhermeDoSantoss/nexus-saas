package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges.AnnouncedCharge;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.LocatedCharge;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.TakenCheck;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentCheck;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Implementação padrão de {@link ReconcilePaymentUseCase}: pega a consulta, pergunta o que há para
 * perguntar, e mais nada.
 *
 * <p><b>A próxima consulta é anotada antes de perguntar ao provedor</b>, numa transação curta só
 * dela. Aconteça o que acontecer depois (a aplicação para, o provedor não responde, o banco recusa
 * o resultado), o pagamento volta a ser perguntado naquela hora, e ninguém precisa liberar nada. A
 * ordem contrária deixaria um pagamento que sempre falha sendo perguntado sem pausa, na frente de
 * todos os outros.
 *
 * <p>Quando essa própria transação falha, por exemplo porque o pagamento gravado não pode ser lido,
 * nada foi anotado, e o pagamento viria primeiro em toda rodada. Ele é adiado por {@link
 * #PAUSE_AFTER_FAILURE} sem ser lido, e a falha ainda chega a quem chamou.
 *
 * <p>Isso também limita o que dois workers podem fazer: o que chega depois encontra a consulta já
 * movida. Um worker que ainda espera a resposta quando chega a próxima consulta não impede outro de
 * perguntar também: as duas respostas são aplicadas sob os locks da confirmação, e um período só
 * começa ({@link ConfirmPaymentUseCase}).
 *
 * <p><b>Uma consulta, mais de uma pergunta.</b> Cada cobrança que o provedor anunciou ({@code
 * PAY-05}) é perguntada, e depois a do próprio pagamento. As anunciadas vêm primeiro por causa de
 * um pagamento que não conhece a própria cobrança: uma delas pode ser a que se perdeu, e perguntar
 * sobre o pagamento sem ela poderia dar como expirado um Pix com o dinheiro a caminho. Pelo mesmo
 * motivo, enquanto um pagamento assim tem uma cobrança anunciada sem resposta, a pergunta dele só é
 * feita se uma pessoa disse sobre qual cobrança perguntar, e o relógio sozinho não decide nada.
 * Isso dura um dia ({@link PaymentCheck#mayBringMoney}).
 *
 * <p><b>Uma pergunta que falha não cala as que vêm depois</b>: elas são sobre outro dinheiro. A
 * primeira falha chega a quem chamou quando todas foram feitas, e a consulta não é encerrada.
 *
 * <p><b>O que é gravado depois das respostas</b>, e se perde sem prejuízo, porque o pagamento é
 * olhado mais uma vez:
 *
 * <ul>
 *   <li>que uma cobrança anunciada foi respondida, a não ser que tenha sido anunciada de novo nesse
 *       meio tempo;
 *   <li>que não resta nada a descobrir, para um pagamento terminado cuja última consulta foi
 *       respondida. Isso não é gravado por cima de uma consulta que alguém pediu enquanto
 *       esperávamos: uma pessoa pode ter acabado de dizer onde está a cobrança perdida, ou o
 *       provedor anunciou algo.
 * </ul>
 */
public final class DefaultReconcilePaymentUseCase implements ReconcilePaymentUseCase {

  /**
   * Quanto espera um pagamento cuja consulta não pôde ser pega. É curto, porque a causa pode ter
   * sido um instante do banco; e longo o bastante para os pagamentos atrás dele terem a vez.
   */
  static final Duration PAUSE_AFTER_FAILURE = Duration.ofMinutes(1);

  private final SystemTenantAccess access;
  private final TenantTransactionRunner transactions;
  private final PaymentCheckQueue checks;
  private final NotifiedCharges announcements;
  private final PaymentStore store;
  private final ConfirmPaymentUseCase confirmation;

  public DefaultReconcilePaymentUseCase(
      SystemTenantAccess access,
      TenantTransactionRunner transactions,
      PaymentCheckQueue checks,
      NotifiedCharges announcements,
      PaymentStore store,
      ConfirmPaymentUseCase confirmation) {
    this.access = Objects.requireNonNull(access, "access");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.checks = Objects.requireNonNull(checks, "checks");
    this.announcements = Objects.requireNonNull(announcements, "announcements");
    this.store = Objects.requireNonNull(store, "store");
    this.confirmation = Objects.requireNonNull(confirmation, "confirmation");
  }

  @Override
  public List<ConfirmationOutcome> execute(DuePayment due) {
    Objects.requireNonNull(due, "due");
    TenantContext context = access.contextOf(due.tenantId());
    return take(context, due).map(questions -> ask(context, due, questions)).orElseGet(List::of);
  }

  /**
   * O que está para ser perguntado.
   *
   * @param at quando a consulta foi pega: o que for anunciado depois não faz parte desta
   * @param check quando se pergunta de novo
   * @param announced as cobranças que o provedor anunciou e sobre as quais ainda não respondeu
   * @param itsOwnToo se a cobrança do próprio pagamento precisa ser perguntada depois dessas
   * @param knowsItsCharge se o pagamento sabe qual cobrança é a dele
   * @param located qual delas uma pessoa disse que é, para um pagamento que não sabe
   */
  private record Questions(
      Instant at,
      PaymentCheck check,
      List<AnnouncedCharge> announced,
      boolean itsOwnToo,
      boolean knowsItsCharge,
      Optional<ProviderReference> located) {}

  private List<ConfirmationOutcome> ask(
      TenantContext context, DuePayment due, Questions questions) {
    Heard heard = new Heard();
    boolean mayHaveAnotherCharge = false;
    for (AnnouncedCharge announced : questions.announced()) {
      boolean answered =
          heard.answerTo(
              () -> askAboutTheAnnounced(context, due, announced.charge(), questions.at()));
      mayHaveAnotherCharge |=
          !answered
              && !questions.knowsItsCharge()
              && PaymentCheck.mayBringMoney(announced.announcedAt(), questions.at());
    }
    if (questions.itsOwnToo() && (questions.located().isPresent() || !mayHaveAnotherCharge)) {
      ConfirmPaymentCommand itsOwn =
          ConfirmPaymentCommand.aboutItsCharge(
              context, due.paymentId(), questions.located(), mayHaveAnotherCharge);
      heard.answerTo(() -> confirmation.execute(itsOwn));
    }
    List<ConfirmationOutcome> outcomes = heard.outcomes();
    PaymentCheck check = questions.check();
    if (check.last() && !outcomes.contains(ConfirmationOutcome.NOT_KNOWN)) {
      transactions.run(context, () -> checks.finish(due.tenantId(), due.paymentId(), check.next()));
    }
    return outcomes;
  }

  /** As respostas de uma consulta, e a primeira falha entre as perguntas dela. */
  private static final class Heard {

    private final List<ConfirmationOutcome> outcomes = new ArrayList<>();
    private RuntimeException failure;

    /**
     * @return se o provedor disse algo sobre o que foi perguntado
     */
    boolean answerTo(Supplier<ConfirmationOutcome> question) {
      try {
        ConfirmationOutcome outcome = question.get();
        outcomes.add(outcome);
        return outcome != ConfirmationOutcome.NOT_KNOWN;
      } catch (RuntimeException another) {
        if (failure == null) {
          failure = another;
        } else if (failure != another) {
          failure.addSuppressed(another);
        }
        return false;
      }
    }

    /** O que cada pergunta mudou. Falha se uma delas falhou. */
    List<ConfirmationOutcome> outcomes() {
      if (failure != null) {
        throw failure;
      }
      return List.copyOf(outcomes);
    }
  }

  private ConfirmationOutcome askAboutTheAnnounced(
      TenantContext context, DuePayment due, ProviderReference charge, Instant askedAt) {
    ConfirmationOutcome outcome =
        confirmation.execute(
            ConfirmPaymentCommand.aboutTheAnnounced(context, due.paymentId(), charge));
    if (outcome != ConfirmationOutcome.NOT_KNOWN) {
      transactions.run(
          context, () -> announcements.answered(due.tenantId(), due.paymentId(), charge, askedAt));
    }
    return outcome;
  }

  private Optional<Questions> take(TenantContext context, DuePayment due) {
    try {
      return transactions.execute(context, () -> take(due));
    } catch (RuntimeException failure) {
      putOff(context, due, failure);
      throw failure;
    }
  }

  /** A primeira falha é a que explica o que aconteceu; uma segunda vai junto com ela. */
  private void putOff(TenantContext context, DuePayment due, RuntimeException failure) {
    try {
      transactions.run(
          context, () -> checks.putOff(due.tenantId(), due.paymentId(), PAUSE_AFTER_FAILURE));
    } catch (RuntimeException another) {
      failure.addSuppressed(another);
    }
  }

  private Optional<Questions> take(DuePayment due) {
    Optional<TakenCheck> taken = checks.take(due.tenantId(), due.paymentId());
    if (taken.isEmpty()) {
      return Optional.empty();
    }
    Instant now = taken.get().at();
    Optional<LocatedCharge> located = taken.get().located();
    StoredPayment stored =
        store
            .find(due.tenantId(), due.paymentId())
            .orElseThrow(() -> new IllegalStateException("The payment is gone"));
    List<AnnouncedCharge> announced = announcements.unanswered(due.tenantId(), due.paymentId());
    Optional<PaymentCheck> check =
        PaymentCheck.after(stored.payment(), since(stored, located, announced), now);
    checks.schedule(due.tenantId(), due.paymentId(), now, check.map(PaymentCheck::next));
    return check.map(next -> questions(stored.payment(), now, next, located, announced));
  }

  private static PaymentCheck.Since since(
      StoredPayment stored, Optional<LocatedCharge> located, List<AnnouncedCharge> announced) {
    return new PaymentCheck.Since(
        stored.createdAt(),
        located.map(LocatedCharge::at),
        announced.stream().map(AnnouncedCharge::announcedAt).max(Comparator.naturalOrder()));
  }

  /**
   * Um pagamento confirmado não tem nada próprio a perguntar: o que o trouxe aqui é o que o
   * provedor anunciou. A cobrança do próprio pagamento não é perguntada duas vezes quando é uma das
   * anunciadas.
   */
  private static Questions questions(
      Payment payment,
      Instant now,
      PaymentCheck check,
      Optional<LocatedCharge> located,
      List<AnnouncedCharge> announced) {
    List<ProviderReference> charges = announced.stream().map(AnnouncedCharge::charge).toList();
    Optional<ProviderReference> own = payment.providerReference();
    return new Questions(
        now,
        check,
        announced,
        payment.status() != PaymentStatus.CONFIRMED && own.filter(charges::contains).isEmpty(),
        own.isPresent(),
        located.map(LocatedCharge::charge));
  }
}
