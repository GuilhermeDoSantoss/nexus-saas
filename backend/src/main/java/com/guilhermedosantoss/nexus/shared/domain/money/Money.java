package com.guilhermedosantoss.nexus.shared.domain.money;

import java.util.Currency;
import java.util.Objects;

/**
 * Um valor positivo em dinheiro, em centavos inteiros de uma moeda.
 *
 * <p><b>Por que um número inteiro de centavos.</b> Uma fração binária não consegue guardar 49,90
 * exatamente, e um valor que é quase o preço não é o preço: o que foi cobrado e o que foi recebido
 * são comparados por igualdade, nunca com tolerância. Nenhum construtor recebe um {@code float}, um
 * {@code double} ou um texto a interpretar.
 *
 * <p><b>Por que nunca zero.</b> Nada no produto cobra, paga ou devolve nada. Um plano que não custa
 * nada não tem preço, em vez de ter preço zero, então uma cobrança de zero não pode ser montada por
 * acidente.
 *
 * <p><b>Por que a moeda faz parte do valor.</b> O produto só cobra em reais ({@link #brl}), mas o
 * valor que um provedor comunica é palavra dele, não nossa. Guardar a moeda torna 4990 centavos de
 * qualquer outra um valor diferente, que a comparação recusa, em vez de um valor que parece certo.
 *
 * @param cents quantos centavos, sempre positivo
 * @param currency a moeda desses centavos
 */
public record Money(long cents, Currency currency) {

  /** A única moeda em que o produto cobra. */
  public static final Currency BRL = Currency.getInstance("BRL");

  public Money {
    Objects.requireNonNull(currency, "currency");
    if (cents <= 0) {
      throw new IllegalArgumentException("An amount of money is a positive number of cents");
    }
  }

  /** Tantos centavos de real. */
  public static Money brl(long cents) {
    return new Money(cents, BRL);
  }
}
