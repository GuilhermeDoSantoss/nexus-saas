package com.guilhermedosantoss.nexus.payments.application.dto;

/**
 * O que acontece com o dinheiro de uma compra neste ambiente ({@code WEB-09}).
 *
 * <p>A tela de contratação precisa dizê-lo a quem paga: um código do provedor simulado não pode ser
 * pago, e um cartão de verdade não deve ser digitado no ambiente de testes de um provedor. Não há
 * um valor para cobranças reais porque esta versão não as faz; ele nasce junto com elas.
 */
public enum PaymentEnvironment {

  /** O provedor do laboratório responde sozinho. Nada sai desta aplicação. */
  SIMULATED,

  /** O ambiente de testes de um provedor de verdade, que não movimenta dinheiro. */
  SANDBOX
}
