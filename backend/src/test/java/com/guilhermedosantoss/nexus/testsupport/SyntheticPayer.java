package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.payments.domain.payment.PayerDocument;

/**
 * Quem paga nos testes. O número é o da documentação do provedor, com dígitos verificadores
 * corretos, e não é de ninguém que esta plataforma conheça.
 */
public final class SyntheticPayer {

  /** Como vai no corpo de uma requisição. */
  public static final String CPF = "12345678909";

  public static final PayerDocument DOCUMENT = new PayerDocument(CPF);

  private SyntheticPayer() {}

  /** O corpo que inicia a compra do PRO por um meio. */
  public static String purchase(String method) {
    return "{\"plan\":\"PRO\",\"method\":\"%s\",\"payerDocument\":\"%s\"}".formatted(method, CPF);
  }
}
