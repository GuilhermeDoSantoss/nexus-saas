package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

/**
 * What the simulated provider does with every charge it is asked for ({@code PAY-03}). One scenario
 * for the whole environment, chosen by configuration: the price is fixed by the catalog, so the
 * amount cannot choose the result, as it does in the sandbox of a real provider.
 */
public enum SimulatedScenario {

  /** The charge is accepted, and shown as paid when somebody asks about it. */
  APPROVED,

  /** The charge is refused at once. */
  DECLINED,

  /**
   * Nobody pays. A Pix waits until its deadline and is then closed by the provider, which is how it
   * expires here; a card stays under analysis.
   */
  PENDING,

  /** The charge is accepted and then canceled at the provider, before any payment. */
  CANCELED,

  /** The provider answers with a status that this platform does not know. */
  UNRECOGNIZED,

  /** The answer never comes, and nobody here knows whether the charge was made. */
  TIMEOUT,

  /** The provider cannot be reached, so it is certain that no charge was made. */
  UNAVAILABLE
}
