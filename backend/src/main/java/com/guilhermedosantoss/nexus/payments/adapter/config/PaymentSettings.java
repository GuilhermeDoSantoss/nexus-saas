package com.guilhermedosantoss.nexus.payments.adapter.config;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Which payment provider this environment uses ({@code nexus.payments}, PAY-03).
 *
 * <p>The production default is {@link Provider#NONE}: an installation sells nothing until somebody
 * says how. A name that is not in the list stops the application at startup.
 *
 * @param provider the provider that charges are asked of
 * @param simulatedScenario what the simulated provider does with every charge; without effect with
 *     any other provider
 * @param reconciliation the routine that asks the provider about the payments
 * @param pagbank what proves that a notification comes from PagBank
 */
@ConfigurationProperties("nexus.payments")
record PaymentSettings(
    Provider provider,
    SimulatedScenario simulatedScenario,
    Reconciliation reconciliation,
    PagBank pagbank) {

  /** The providers that can be configured. PagBank enters with its adapter ({@code PAY-07}). */
  enum Provider {
    /** Purchases are refused; everything else works. */
    NONE,
    /** The deterministic provider of development and tests, which moves no money. */
    SIMULATED
  }

  /**
   * The rounds of the reconciliation (PAY-06). They are not tied to the provider: an installation
   * that stopped selling still has payments to finish.
   *
   * @param enabled whether this instance runs them. Off only where something else drives the
   *     reconciliation, as in the tests
   * @param interval the pause between two rounds. It is how long a payment waits after its time has
   *     come, and not how often the provider is asked about it, which the domain decides
   */
  record Reconciliation(boolean enabled, Duration interval) {

    private static final Duration SHORTEST_INTERVAL = Duration.ofSeconds(1);

    Reconciliation {
      Objects.requireNonNull(interval, "nexus.payments.reconciliation.interval");
      if (interval.compareTo(SHORTEST_INTERVAL) < 0) {
        throw new IllegalArgumentException(
            "nexus.payments.reconciliation.interval must be at least one second");
      }
    }
  }

  /**
   * The credentials of PagBank that this installation has (PAY-05). They come from the environment
   * and are not tied to the provider in use: an installation that stopped selling still receives
   * what the provider has to say about the charges it made.
   *
   * @param webhookPublicKeys the keys that the provider publishes to check its notifications
   * @param token the token of the account; a secret
   */
  record PagBank(List<String> webhookPublicKeys, String token) {

    PagBank {
      webhookPublicKeys = List.copyOf(webhookPublicKeys);
      Objects.requireNonNull(token, "nexus.payments.pagbank.token");
    }

    /** Without the token: the form of a record would write it wherever the settings are printed. */
    @Override
    public String toString() {
      return "PagBank[webhookPublicKeys=" + webhookPublicKeys.size() + ", token=***]";
    }
  }

  PaymentSettings {
    Objects.requireNonNull(provider, "nexus.payments.provider");
    Objects.requireNonNull(simulatedScenario, "nexus.payments.simulated-scenario");
    Objects.requireNonNull(reconciliation, "nexus.payments.reconciliation");
    Objects.requireNonNull(pagbank, "nexus.payments.pagbank");
  }
}
