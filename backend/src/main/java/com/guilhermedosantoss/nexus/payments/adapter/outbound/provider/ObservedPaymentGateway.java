package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.NoOpenTransaction;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Mede e relata toda chamada a um provedor, seja ele qual for ({@code PAY-03}): quantas foram,
 * quanto demoraram e como terminaram ({@code nexus_payments_provider_requests_seconds}).
 *
 * <p>Em volta do gateway, e não dentro de cada um, para que um provedor novo não possa entrar sem
 * ser observado, e para que o simulado seja visto exatamente como o real. Pela mesma razão é aqui
 * que uma chamada dentro de uma transação é recusada, antes de o provedor saber dela ({@link
 * NoOpenTransaction}).
 *
 * <p>Uma chamada que terminou em dúvida, que não chegou ao provedor ou que quebrou aqui também é um
 * aviso no log, com o nosso identificador do pagamento e nada mais dele: uma dúvida bloqueia a
 * próxima compra da organização, e alguém precisa conseguir encontrá-la.
 *
 * <p>A referência de uma cobrança que existe vai para o log assim que é conhecida. Só com ela se
 * pode perguntar ao provedor, e a transação que a grava vem depois e pode falhar, ou a aplicação
 * pode parar antes dela; o log é, então, o único lugar que a tem. Ela não paga nada e não
 * identifica ninguém. O código de um Pix nunca vai para o log.
 */
public final class ObservedPaymentGateway implements PaymentGateway {

  static final String REQUESTS_METER = "nexus.payments.provider.requests";

  private static final String CALL = "the payment provider";

  private static final String REQUEST_CHARGE = "request_charge";
  private static final String FIND_CHARGE = "find_charge";
  private static final String FIND_CARD_KEY = "find_card_key";
  private static final String OPEN_CARD_AUTHENTICATION = "open_card_authentication";
  private static final String FAILED = "failed";

  /** Todas as formas como cada chamada pode terminar, como o rótulo as escreve. */
  private static final Map<String, List<String>> OUTCOMES =
      Map.of(
          REQUEST_CHARGE,
          List.of("awaiting_payer", "in_progress", "declined", "not_created", "unknown", FAILED),
          FIND_CHARGE,
          List.of("paid", "pending", "declined", "canceled", "unknown", FAILED),
          FIND_CARD_KEY,
          List.of("found", "unknown", FAILED),
          OPEN_CARD_AUTHENTICATION,
          List.of("opened", "unknown", FAILED));

  private static final Logger LOG = LoggerFactory.getLogger(ObservedPaymentGateway.class);

  private final PaymentGateway provider;
  private final MeterRegistry meters;

  /**
   * Toda série existe desde o início, em zero: uma que nascesse com a primeira falha já apareceria
   * valendo um, e o {@code increase()} do Prometheus, que compara duas leituras, nunca a veria.
   */
  public ObservedPaymentGateway(PaymentGateway provider, MeterRegistry meters) {
    this.provider = Objects.requireNonNull(provider, "provider");
    this.meters = Objects.requireNonNull(meters, "meters");
    OUTCOMES.forEach(
        (operation, outcomes) -> outcomes.forEach(outcome -> requests(operation, outcome)));
  }

  @Override
  public PaymentProvider provider() {
    return provider.provider();
  }

  @Override
  public Set<PaymentMethod> methods() {
    return provider.methods();
  }

  @Override
  public PaymentEnvironment environment() {
    return provider.environment();
  }

  @Override
  public boolean needsCard(PaymentMethod method) {
    return provider.needsCard(method);
  }

  /** Sem aviso no log: só quem fala com o provedor sabe por que a chave não veio. */
  @Override
  public Optional<CardPublicKey> cardPublicKey() {
    NoOpenTransaction.requireFor(CALL);
    return measured(
        FIND_CARD_KEY, provider::cardPublicKey, key -> key.isPresent() ? "found" : "unknown");
  }

  /** Também sem aviso no log, pelo mesmo motivo. */
  @Override
  public Optional<CardAuthenticationSession> openCardAuthentication() {
    NoOpenTransaction.requireFor(CALL);
    return measured(
        OPEN_CARD_AUTHENTICATION,
        provider::openCardAuthentication,
        session -> session.isPresent() ? "opened" : "unknown");
  }

  @Override
  public ChargeOutcome requestCharge(Payment payment, Payer payer) {
    NoOpenTransaction.requireFor(CALL);
    ChargeOutcome outcome;
    try {
      outcome =
          measured(
              REQUEST_CHARGE,
              () -> provider.requestCharge(payment, payer),
              answer ->
                  switch (answer) {
                    case ChargeOutcome.AwaitingPayer waiting -> "awaiting_payer";
                    case ChargeOutcome.InProgress progress -> "in_progress";
                    case ChargeOutcome.Declined declined -> "declined";
                    case ChargeOutcome.NotCreated none -> "not_created";
                    case ChargeOutcome.Unknown doubt -> "unknown";
                  });
    } catch (RuntimeException defect) {
      warnOfDoubt(payment);
      throw defect;
    }
    outcome
        .chargeReference()
        .ifPresent(reference ->
            LOG.info("Payment {} is charge {} at the provider", payment.id(), reference.value()));
    if (outcome instanceof ChargeOutcome.Unknown) {
      warnOfDoubt(payment);
    } else if (outcome instanceof ChargeOutcome.NotCreated) {
      LOG.warn("No charge was made for payment {}", payment.id());
    }
    return outcome;
  }

  private static void warnOfDoubt(Payment payment) {
    LOG.warn("Nobody knows whether the charge of payment {} was made", payment.id());
  }

  @Override
  public ChargeObservation findCharge(ProviderReference reference) {
    NoOpenTransaction.requireFor(CALL);
    ChargeObservation observation =
        measured(
            FIND_CHARGE,
            () -> provider.findCharge(reference),
            answer ->
                switch (answer) {
                  case ChargeObservation.Paid paid -> "paid";
                  case ChargeObservation.Pending pending -> "pending";
                  case ChargeObservation.Declined declined -> "declined";
                  case ChargeObservation.Canceled canceled -> "canceled";
                  case ChargeObservation.Unknown nothing -> "unknown";
                });
    if (observation instanceof ChargeObservation.Unknown) {
      LOG.warn("The provider did not say what happened to charge {}", reference.value());
    }
    return observation;
  }

  /** Uma exceção é um defeito do gateway: contada como {@code failed} e nunca engolida. */
  private <T> T measured(String operation, Supplier<T> call, Function<T, String> outcomeOf) {
    Timer.Sample sample = Timer.start(meters);
    String outcome = FAILED;
    try {
      T answer = call.get();
      outcome = outcomeOf.apply(answer);
      return answer;
    } finally {
      sample.stop(requests(operation, outcome));
    }
  }

  private Timer requests(String operation, String outcome) {
    return Timer.builder(REQUESTS_METER)
        .description("Calls to the payment provider")
        .tag("provider", provider.provider().name().toLowerCase(Locale.ROOT))
        .tag("operation", operation)
        .tag("outcome", outcome)
        .register(meters);
  }
}
