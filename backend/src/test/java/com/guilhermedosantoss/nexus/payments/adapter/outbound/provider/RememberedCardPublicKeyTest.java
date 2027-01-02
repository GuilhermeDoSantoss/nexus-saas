package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.CardPublicKeys;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Quando a tela de contratação faz a plataforma ir ao provedor pela chave dos cartões (PAY-08): uma
 * vez por hora, e uma vez por minuto enquanto ele não responde.
 */
class RememberedCardPublicKeyTest {

  private static final Optional<CardPublicKey> FIRST = Optional.of(SyntheticCardKey.KEY);
  private static final Optional<CardPublicKey> SECOND =
      Optional.of(new CardPublicKey(SyntheticCardKey.ofBits("RSA", 2048)));

  private final MovingClock clock = new MovingClock();
  private Supplier<Optional<CardPublicKey>> provider = () -> FIRST;
  private int questions;

  private final CardPublicKeys keys = new RememberedCardPublicKey(new KeyProvider(), clock);

  @Test
  void theKeyIsAskedForOnceAnHour() {
    assertThat(keys.current()).isEqualTo(FIRST);
    provider = () -> SECOND;
    clock.advance(Duration.ofHours(1).minusMillis(1));
    assertThat(keys.current()).isEqualTo(FIRST);
    assertThat(questions).isEqualTo(1);

    clock.advance(Duration.ofMillis(1));
    assertThat(keys.current()).isEqualTo(SECOND);
    assertThat(keys.current()).isEqualTo(SECOND);
    assertThat(questions).isEqualTo(2);
  }

  /** Um provedor mudo prenderia uma requisição inteira por pessoa que abrisse a tela. */
  @Test
  void aFailureIsRememberedForAMinute() {
    provider = Optional::empty;
    assertThat(keys.current()).isEmpty();
    provider = () -> FIRST;
    clock.advance(Duration.ofMinutes(1).minusMillis(1));
    assertThat(keys.current()).isEmpty();
    assertThat(questions).isEqualTo(1);

    clock.advance(Duration.ofMillis(1));
    assertThat(keys.current()).isEqualTo(FIRST);
  }

  /** A anterior ainda vale no provedor por dias, e as vendas por cartão não param. */
  @Test
  void theKnownKeyServesWhileTheProviderDoesNotAnswer() {
    keys.current();
    provider = Optional::empty;
    clock.advance(Duration.ofHours(1));

    assertThat(keys.current()).isEqualTo(FIRST);
    assertThat(keys.current()).isEqualTo(FIRST);
    assertThat(questions).isEqualTo(2);

    clock.advance(Duration.ofMinutes(1));
    provider = () -> SECOND;
    assertThat(keys.current()).isEqualTo(SECOND);
  }

  /**
   * Trocada no provedor, a chave antiga vale por sete dias. Depois disso o cartão cifrado com ela
   * não é aberto por ninguém, e a cobrança dele poderia prender a organização: antes de arriscar, o
   * cartão deixa de ser oferecido.
   */
  @Test
  void aKeyThatNobodyConfirmsForADayIsNoLongerUsed() {
    keys.current();
    provider = Optional::empty;
    clock.advance(Duration.ofDays(1).minusMillis(1));
    assertThat(keys.current()).isEqualTo(FIRST);

    clock.advance(Duration.ofMinutes(1));
    assertThat(keys.current()).isEmpty();
    assertThat(keys.current()).isEmpty();
    assertThat(questions).isEqualTo(3);

    provider = () -> SECOND;
    clock.advance(Duration.ofMinutes(1));
    assertThat(keys.current()).isEqualTo(SECOND);
  }

  /** O dia conta da última vez em que o provedor confirmou a chave, e não da primeira. */
  @Test
  void everyAnswerOfTheProviderRenewsTheKey() {
    keys.current();
    clock.advance(Duration.ofHours(23));
    keys.current();
    provider = Optional::empty;
    clock.advance(Duration.ofHours(23));

    assertThat(keys.current()).isEqualTo(FIRST);
  }

  /**
   * Uma chave vencida é o mesmo que nenhuma: quem chega enquanto outro pergunta também pergunta.
   */
  @Test
  void everybodyAsksOnceTheKeyIsTooOld() {
    keys.current();
    clock.advance(Duration.ofDays(1));
    provider =
        () -> {
          provider = Optional::empty;
          assertThat(keys.current()).isEmpty();
          return SECOND;
        };

    assertThat(keys.current()).isEqualTo(SECOND);
    assertThat(questions).isEqualTo(3);
  }

  /** Quem abre a tela enquanto outra pessoa já espera pela resposta não espera também. */
  @Test
  void onlyOneAsksWhenThereIsAKeyToUse() {
    keys.current();
    clock.advance(Duration.ofHours(1));
    provider =
        () -> {
          assertThat(keys.current()).isEqualTo(FIRST);
          return SECOND;
        };

    assertThat(keys.current()).isEqualTo(SECOND);
    assertThat(questions).isEqualTo(2);
  }

  /**
   * Duas pessoas no mesmo instante: a segunda pergunta entre a leitura e a vez da primeira, que
   * também se acharia a única. Quem perde a vez fica com a chave que já tem.
   */
  @Test
  void whoLosesTheTurnKeepsTheKeyItHas() {
    keys.current();
    clock.advance(Duration.ofHours(1));
    provider = () -> SECOND;
    clock.beforeTheNextReading(() -> assertThat(keys.current()).isEqualTo(SECOND));

    assertThat(keys.current()).isEqualTo(FIRST);
    assertThat(questions).isEqualTo(2);
  }

  /**
   * Sem nenhuma chave, dizer a alguém que não há cartão só porque outro chegou antes seria falso.
   */
  @Test
  void everybodyAsksWhileThereIsNone() {
    provider =
        () -> {
          provider = () -> FIRST;
          assertThat(keys.current()).isEqualTo(FIRST);
          return Optional.empty();
        };

    // Quem perguntou primeiro falhou, e não apaga a chave que o segundo conseguiu.
    assertThat(keys.current()).isEqualTo(FIRST);
    assertThat(keys.current()).isEqualTo(FIRST);
    assertThat(questions).isEqualTo(2);
  }

  /** Um defeito nosso aparece como defeito, e não deixa a chave presa para quem vem depois. */
  @Test
  void aDefectIsNotSwallowed() {
    keys.current();
    clock.advance(Duration.ofHours(1));
    provider =
        () -> {
          throw new IllegalStateException("defect injected");
        };
    assertThatThrownBy(keys::current).hasMessage("defect injected");
    assertThat(keys.current()).isEqualTo(FIRST);

    provider = () -> SECOND;
    clock.advance(Duration.ofMinutes(1));
    assertThat(keys.current()).isEqualTo(SECOND);
  }

  private final class KeyProvider implements PaymentGateway {

    @Override
    public Optional<CardAuthenticationSession> openCardAuthentication() {
      throw new AssertionError("Remembering a key authenticates nobody");
    }

    @Override
    public Optional<CardPublicKey> cardPublicKey() {
      questions++;
      return provider.get();
    }

    @Override
    public PaymentEnvironment environment() {
      throw new AssertionError("Only the key is asked for");
    }

    @Override
    public PaymentProvider provider() {
      throw new AssertionError("Only the key is asked for");
    }

    @Override
    public Set<PaymentMethod> methods() {
      throw new AssertionError("Only the key is asked for");
    }

    @Override
    public boolean needsCard(PaymentMethod method) {
      throw new AssertionError("Only the key is asked for");
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment, Payer payer) {
      throw new AssertionError("Only the key is asked for");
    }

    @Override
    public ChargeObservation findCharge(ProviderReference reference) {
      throw new AssertionError("Only the key is asked for");
    }
  }

  private static final class MovingClock extends Clock {

    private Instant now = Instant.parse("2026-12-31T12:00:00Z");
    private Runnable interruption = () -> {};

    void advance(Duration time) {
      now = now.plus(time);
    }

    /** O que acontece, uma vez, no meio da próxima chamada: ela lê o relógio antes de decidir. */
    void beforeTheNextReading(Runnable other) {
      interruption = other;
    }

    @Override
    public Instant instant() {
      Runnable other = interruption;
      interruption = () -> {};
      other.run();
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
