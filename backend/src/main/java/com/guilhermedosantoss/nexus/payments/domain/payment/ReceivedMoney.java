package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.util.Objects;

/**
 * O que o provedor mostrou como recebido por uma cobrança, quando foi perguntado com as nossas
 * credenciais.
 *
 * <p>É a única evidência que quita um pagamento ({@link Payment#settle}). Nunca é montada a partir
 * de uma notificação, do navegador ou da resposta à criação da cobrança: uma notificação só diz que
 * está na hora de perguntar.
 *
 * <p>Ela traz as duas pontas da ligação entre uma cobrança lá e um pagamento aqui. Toda cobrança
 * custa o mesmo, então o valor não distinguiria o dinheiro de um cliente do de outro.
 *
 * @param payment o nosso identificador, como o provedor o mostra na cobrança, e não como quem
 *     perguntou já o conhecia
 * @param reference a cobrança sobre a qual o provedor respondeu
 * @param amount quanto ele mostra como recebido, na moeda que ele diz
 */
public record ReceivedMoney(PaymentId payment, ProviderReference reference, Money amount) {

  public ReceivedMoney {
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(reference, "reference");
    Objects.requireNonNull(amount, "amount");
  }
}
