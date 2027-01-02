package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedCharge.Ending;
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
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * O provedor do desenvolvimento e dos testes automatizados ({@code PAY-03}, ADR-007):
 * determinístico, sem rede e sem dinheiro. Ele prova como esta plataforma reage a cada coisa que um
 * provedor pode fazer; <strong>não prova nada sobre o PagBank</strong>, cujo contrato é conferido
 * no sandbox dele.
 *
 * <p><b>Ele aprova cobranças que ninguém pagou</b>, então nunca pode rodar onde há clientes. A
 * configuração que o cria se recusa a subir a aplicação num endereço público ({@code
 * PaymentsConfiguration}), e todo pagamento pelo qual ele responde fica gravado como {@code
 * SIMULATED}.
 *
 * <p>A resposta é uma função do pagamento, do cenário e do relógio. Não há estado, então chamadas
 * simultâneas para o mesmo pagamento são a mesma cobrança.
 */
public final class SimulatedPaymentGateway implements PaymentGateway {

  private final SimulatedScenario scenario;
  private final Clock clock;

  public SimulatedPaymentGateway(SimulatedScenario scenario, Clock clock) {
    this.scenario = Objects.requireNonNull(scenario, "scenario");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public PaymentProvider provider() {
    return PaymentProvider.SIMULATED;
  }

  @Override
  public Set<PaymentMethod> methods() {
    return EnumSet.allOf(PaymentMethod.class);
  }

  @Override
  public PaymentEnvironment environment() {
    return PaymentEnvironment.SIMULATED;
  }

  /**
   * Nunca pede cartão: nenhuma página teria com que cifrá-lo, e um cartão digitado num laboratório
   * pode ser o de alguém.
   */
  @Override
  public boolean needsCard(PaymentMethod method) {
    return false;
  }

  @Override
  public Optional<CardPublicKey> cardPublicKey() {
    return Optional.empty();
  }

  /** Sem cartão, não há o que autenticar: o débito daqui é aprovado ou recusado pelo cenário. */
  @Override
  public Optional<CardAuthenticationSession> openCardAuthentication() {
    return Optional.empty();
  }

  /** Quem paga é exigido como o provedor de verdade exige, e não é usado para nada. */
  @Override
  public ChargeOutcome requestCharge(Payment payment, Payer payer) {
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(payer, "payer");
    return switch (scenario) {
      case APPROVED -> accepted(SimulatedCharge.of(payment, Ending.PAID));
      case PENDING -> accepted(SimulatedCharge.of(payment, Ending.OPEN));
      case CANCELED -> accepted(SimulatedCharge.of(payment, Ending.VOID));
      case UNRECOGNIZED ->
          new ChargeOutcome.InProgress(SimulatedCharge.of(payment, Ending.ODDS).reference());
      case DECLINED ->
          new ChargeOutcome.Declined(
              Optional.of(SimulatedCharge.of(payment, Ending.DENY).reference()));
      case TIMEOUT -> new ChargeOutcome.Unknown();
      case UNAVAILABLE -> new ChargeOutcome.NotCreated();
    };
  }

  /** Um Pix espera quem vai pagar; um cartão só é conhecido depois que alguém pergunta. */
  private static ChargeOutcome accepted(SimulatedCharge charge) {
    ProviderReference reference = charge.reference();
    return charge
        .deadline()
        .<ChargeOutcome>map(
            deadline -> new ChargeOutcome.AwaitingPayer(reference, pixCode(reference), deadline))
        .orElseGet(() -> new ChargeOutcome.InProgress(reference));
  }

  /**
   * De propósito, não é um código Pix: o aplicativo do banco se recusa a lê-lo, e ninguém consegue
   * pagá-lo.
   */
  private static PixCode pixCode(ProviderReference reference) {
    return new PixCode("PIX SIMULADO - SEM VALOR - " + reference.value());
  }

  @Override
  public ChargeObservation findCharge(ProviderReference reference) {
    Objects.requireNonNull(reference, "reference");
    if (scenario == SimulatedScenario.TIMEOUT || scenario == SimulatedScenario.UNAVAILABLE) {
      return new ChargeObservation.Unknown();
    }
    return SimulatedCharge.parse(reference)
        .map(this::observe)
        .orElseGet(ChargeObservation.Unknown::new);
  }

  private ChargeObservation observe(SimulatedCharge charge) {
    return switch (charge.ending()) {
      case PAID ->
          new ChargeObservation.Paid(
              new ReceivedMoney(charge.payment(), charge.reference(), charge.amount()));
      case OPEN -> unpaid(charge);
      case VOID -> new ChargeObservation.Canceled(charge.payment());
      case DENY -> new ChargeObservation.Declined(charge.payment());
      case ODDS -> new ChargeObservation.Unknown();
    };
  }

  private ChargeObservation unpaid(SimulatedCharge charge) {
    Instant now = clock.instant();
    boolean closed = charge.deadline().filter(deadline -> !now.isBefore(deadline)).isPresent();
    return closed
        ? new ChargeObservation.Canceled(charge.payment())
        : new ChargeObservation.Pending(charge.payment());
  }
}
