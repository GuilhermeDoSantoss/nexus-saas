package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.NoOpenTransaction;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Measures and reports every call to a provider, whichever it is ({@code PAY-03}): how many, how
 * long and how they ended ({@code nexus_payments_provider_requests_seconds}).
 *
 * <p>Around the gateway, and not inside each one, so that a new provider cannot be added without
 * being observed, and the simulated one is seen exactly like the real one. For the same reason it
 * is here that a call inside a transaction is refused, before the provider hears of it ({@link
 * NoOpenTransaction}).
 *
 * <p>A call that ended in doubt, that never reached the provider or that broke here is also a
 * warning in the log, with our identifier of the payment and nothing else of it: a doubt blocks the
 * next purchase of the organization, and somebody has to be able to find it.
 *
 * <p>The reference of a charge that exists is logged as soon as it is known. The provider can only
 * be asked by that reference, and the transaction that stores it comes later and can fail, or the
 * application can stop before it; the log is then the only place that has it. It pays nothing and
 * names nobody. The code of a Pix is never logged.
 */
public final class ObservedPaymentGateway implements PaymentGateway {

  static final String REQUESTS_METER = "nexus.payments.provider.requests";

  private static final String CALL = "the payment provider";

  private static final Logger LOG = LoggerFactory.getLogger(ObservedPaymentGateway.class);

  private final PaymentGateway provider;
  private final MeterRegistry meters;

  public ObservedPaymentGateway(PaymentGateway provider, MeterRegistry meters) {
    this.provider = Objects.requireNonNull(provider, "provider");
    this.meters = Objects.requireNonNull(meters, "meters");
  }

  @Override
  public PaymentProvider provider() {
    return provider.provider();
  }

  @Override
  public ChargeOutcome requestCharge(Payment payment) {
    NoOpenTransaction.requireFor(CALL);
    ChargeOutcome outcome;
    try {
      outcome =
          measured(
              "request_charge",
              () -> provider.requestCharge(payment),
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
      LOG.warn("The provider could not be asked for the charge of payment {}", payment.id());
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
            "find_charge",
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

  /** An exception is a defect of the gateway: counted as {@code failed} and never swallowed. */
  private <T> T measured(String operation, Supplier<T> call, Function<T, String> outcomeOf) {
    Timer.Sample sample = Timer.start(meters);
    String outcome = "failed";
    try {
      T answer = call.get();
      outcome = outcomeOf.apply(answer);
      return answer;
    } finally {
      sample.stop(
          Timer.builder(REQUESTS_METER)
              .description("Calls to the payment provider")
              .tag("provider", provider.provider().name().toLowerCase(Locale.ROOT))
              .tag("operation", operation)
              .tag("outcome", outcome)
              .register(meters));
    }
  }
}
