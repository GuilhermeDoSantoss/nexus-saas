package com.guilhermedosantoss.nexus.payments.adapter.config;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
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
 */
@ConfigurationProperties("nexus.payments")
record PaymentSettings(Provider provider, SimulatedScenario simulatedScenario) {

  /** The providers that can be configured. PagBank enters with its adapter ({@code PAY-07}). */
  enum Provider {
    /** Purchases are refused; everything else works. */
    NONE,
    /** The deterministic provider of development and tests, which moves no money. */
    SIMULATED
  }

  PaymentSettings {
    Objects.requireNonNull(provider, "nexus.payments.provider");
    Objects.requireNonNull(simulatedScenario, "nexus.payments.simulated-scenario");
  }
}
