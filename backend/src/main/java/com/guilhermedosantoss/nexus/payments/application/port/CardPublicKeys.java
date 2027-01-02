package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import java.util.Optional;

/**
 * A chave com que as páginas cifram cartões agora ({@code PAY-08}). Diferente de {@link
 * PaymentGateway#cardPublicKey()}, pode ser perguntada a cada página aberta: quem a implementa não
 * vai ao provedor toda vez.
 *
 * <p>Também nunca é chamada dentro de uma transação de banco, porque às vezes vai.
 */
public interface CardPublicKeys {

  /** Vazio quando não se conhece nenhuma. */
  Optional<CardPublicKey> current();
}
