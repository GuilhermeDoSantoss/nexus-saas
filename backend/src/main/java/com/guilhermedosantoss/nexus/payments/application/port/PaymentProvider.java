package com.guilhermedosantoss.nexus.payments.application.port;

/**
 * Quem fez a cobrança de um pagamento. Fica gravado com ele, para uma cobrança do provedor
 * simulado, usado no desenvolvimento e nos testes, nunca ser perguntada ao de verdade, nem o
 * contrário: um identificador só quer dizer algo para o provedor que o deu.
 */
public enum PaymentProvider {

  /** O PagBank, o provedor adotado pelo ADR-007. */
  PAGBANK,

  /** O provedor determinístico do laboratório. Não movimenta dinheiro. */
  SIMULATED
}
