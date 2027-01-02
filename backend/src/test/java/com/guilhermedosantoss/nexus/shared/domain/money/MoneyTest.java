package com.guilhermedosantoss.nexus.shared.domain.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.Currency;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Um valor é um número inteiro e positivo de centavos de uma moeda, e a igualdade é exata. */
class MoneyTest {

  @Test
  void theSameCentsOfTheSameCurrencyAreTheSameAmount() {
    assertThat(Money.brl(4990)).isEqualTo(new Money(4990, Currency.getInstance("BRL")));
    assertThat(Money.brl(4990).cents()).isEqualTo(4990);
    assertThat(Money.brl(4990).currency().getCurrencyCode()).isEqualTo("BRL");
  }

  /** Um centavo a menos, um centavo a mais ou outra moeda não é o preço. */
  @Test
  void anyDifferenceIsAnotherAmount() {
    assertThat(Money.brl(4990))
        .isNotEqualTo(Money.brl(4989))
        .isNotEqualTo(Money.brl(4991))
        .isNotEqualTo(new Money(4990, Currency.getInstance("USD")));
  }

  @ParameterizedTest
  @ValueSource(longs = {0, -1, Long.MIN_VALUE})
  void anAmountIsPositive(long cents) {
    assertThatThrownBy(() -> Money.brl(cents)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void anAmountHasACurrency() {
    assertThatThrownBy(() -> new Money(4990, null)).isInstanceOf(NullPointerException.class);
  }

  /**
   * Não há entrada nem saída por uma fração binária: nem construtor nem método do tipo recebe ou
   * devolve {@code float} ou {@code double}, primitivo ou encaixotado.
   */
  @Test
  void noBinaryFractionEntersOrLeaves() {
    Stream<Class<?>> types =
        Stream.concat(
            Stream.concat(
                    Stream.<Executable>of(Money.class.getDeclaredConstructors()),
                    Stream.<Executable>of(Money.class.getDeclaredMethods()))
                .flatMap(member -> Stream.of(member.getParameterTypes())),
            Stream.of(Money.class.getDeclaredMethods()).map(Method::getReturnType));

    assertThat(types).doesNotContain(float.class, double.class, Float.class, Double.class);
    assertThat(Money.class.getDeclaredConstructors())
        .extracting(Constructor::getParameterCount)
        .containsExactly(2);
  }
}
