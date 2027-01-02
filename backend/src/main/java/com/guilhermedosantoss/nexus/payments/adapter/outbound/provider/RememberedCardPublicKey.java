package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.port.CardPublicKeys;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A chave dos cartões, guardada em memória para a tela de contratação não ir ao provedor a cada
 * abertura ({@code PAY-08}).
 *
 * <p><b>A chave que se tem continua servindo por um dia sem que o provedor a confirme.</b> A
 * documentação diz que a anterior, e os cartões cifrados com ela, valem por mais sete dias depois
 * de uma troca, então uma falha passageira não para as vendas. O que ela não diz é a resposta a um
 * cartão que o provedor já não abre: se não for uma recusa reconhecida, a cobrança fica em dúvida,
 * e a organização, sem poder comprar até alguém tratar. Por isso, bem antes dos sete dias, o cartão
 * deixa de ser oferecido, e volta quando a chave voltar.
 *
 * <p><b>Uma falha também é guardada</b>, por pouco tempo. Com o provedor mudo, cada pessoa que
 * abrisse a tela prenderia uma requisição pelo tempo inteiro da espera.
 *
 * <p>É memória de uma instância só, e não decide nada: cada uma tem a sua, e perdê-la custa uma
 * pergunta.
 */
public final class RememberedCardPublicKey implements CardPublicKeys {

  /** Bem menos do que os sete dias em que a chave anterior ainda vale. */
  static final Duration FRESH = Duration.ofHours(1);

  /** Quanto esperar para perguntar de novo depois de não conseguir a chave. */
  static final Duration RETRY = Duration.ofMinutes(1);

  /** Por quanto tempo uma chave é usada sem que o provedor a confirme. */
  static final Duration LONGEST_UNCONFIRMED = Duration.ofDays(1);

  /**
   * O que se sabe.
   *
   * @param key a última chave que o provedor informou, se já informou alguma
   * @param confirmedAt quando ele a informou
   * @param askAgainAt quando perguntar de novo
   */
  private record Known(Optional<CardPublicKey> key, Instant confirmedAt, Instant askAgainAt) {

    /** A chave, enquanto ainda se pode confiar nela. */
    Optional<CardPublicKey> usableAt(Instant now) {
      return key.filter(any -> now.isBefore(confirmedAt.plus(LONGEST_UNCONFIRMED)));
    }
  }

  private final PaymentGateway provider;
  private final Clock clock;
  private final AtomicReference<Known> known =
      new AtomicReference<>(new Known(Optional.empty(), Instant.MIN, Instant.MIN));

  public RememberedCardPublicKey(PaymentGateway provider, Clock clock) {
    this.provider = Objects.requireNonNull(provider, "provider");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public Optional<CardPublicKey> current() {
    Known seen = known.get();
    Instant now = clock.instant();
    Optional<CardPublicKey> usable = seen.usableAt(now);
    if (now.isBefore(seen.askAgainAt())) {
      return usable;
    }
    // Com uma chave na mão, só quem chega primeiro pergunta, e os outros não esperam por ele. Sem
    // nenhuma, todos perguntam: a alternativa seria dizer a alguém que não há cartão.
    boolean anotherIsAsking =
        usable.isPresent()
            && !known.compareAndSet(
                seen, new Known(seen.key(), seen.confirmedAt(), now.plus(RETRY)));
    if (anotherIsAsking) {
      return usable;
    }
    Optional<CardPublicKey> answer = provider.cardPublicKey();
    return known.updateAndGet(latest -> after(answer, latest, now)).usableAt(now);
  }

  /** Quem não conseguiu a chave não apaga a que outro conseguiu enquanto isso. */
  private static Known after(Optional<CardPublicKey> answer, Known latest, Instant now) {
    if (answer.isPresent()) {
      return new Known(answer, now, now.plus(FRESH));
    }
    return latest.usableAt(now).isPresent()
        ? latest
        : new Known(Optional.empty(), now, now.plus(RETRY));
  }
}
