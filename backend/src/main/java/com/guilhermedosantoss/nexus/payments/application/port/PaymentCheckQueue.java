package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Quando cada pagamento deve ser perguntado ao provedor ({@code payment_checks}, {@code PAY-06}).
 * Todo pagamento tem lugar aqui desde o momento em que existe, dado pelo banco.
 *
 * <p>O que impede dois workers, numa instância da aplicação ou em várias, de responder à mesma
 * consulta é {@link #take} seguido de {@link #schedule} na mesma transação, e nada em memória.
 *
 * <p>Menos {@link #due}, todo método roda dentro de uma transação da organização do pagamento, e
 * falha fora de uma.
 */
public interface PaymentCheckQueue {

  /**
   * Uma consulta que é de quem chamou até a transação terminar.
   *
   * @param at a hora do banco em que ela foi pega
   * @param located a cobrança que uma pessoa disse ser a do pagamento, se houver
   */
  record TakenCheck(Instant at, Optional<LocatedCharge> located) {

    public TakenCheck {
      Objects.requireNonNull(at, "at");
      Objects.requireNonNull(located, "located");
    }
  }

  /**
   * O que um operador da plataforma achou no provedor: a cobrança de um pagamento cuja resposta se
   * perdeu, ou algo novo naquela que o pagamento já conhece ({@code GOV-39}). É uma alegação, e
   * mais nada: uma com erro de digitação é tão possível quanto uma certa, então nada no pagamento
   * muda antes de o provedor confirmar de quem é a cobrança.
   *
   * @param charge a cobrança, como o operador a digitou
   * @param at quando isso foi dito; uma alegação posterior a substitui
   */
  record LocatedCharge(ProviderReference charge, Instant at) {

    public LocatedCharge {
      Objects.requireNonNull(charge, "charge");
      Objects.requireNonNull(at, "at");
    }
  }

  /**
   * Os pagamentos que estão na hora agora, de qualquer organização, o que espera há mais tempo
   * primeiro. Roda fora de qualquer transação de organização, não pega nada, e pode responder o
   * mesmo pagamento a dois workers.
   *
   * @param limit quantos, no máximo
   */
  List<DuePayment> due(int limit);

  /**
   * Pega a consulta de um pagamento, se ainda está na hora e ninguém mais a está pegando. Nunca
   * espera. Até a transação terminar, a consulta é de quem chamou, que diz então quando é a
   * próxima.
   *
   * @return vazio quando não há o que pegar
   */
  Optional<TakenCheck> take(TenantId tenantId, PaymentId paymentId);

  /**
   * Anota quando o pagamento é perguntado de novo.
   *
   * @param takenAt quando a consulta foi pega ({@link TakenCheck#at})
   * @param next vazio quando não há mais nada a descobrir sobre o pagamento
   */
  void schedule(TenantId tenantId, PaymentId paymentId, Instant takenAt, Optional<Instant> next);

  /**
   * O pagamento não é perguntado antes de passar {@code pause}, porque a consulta dele não pôde ser
   * pega. Não faz nada quando ela já não está na hora: outro worker já a moveu.
   */
  void putOff(TenantId tenantId, PaymentId paymentId, Duration pause);

  /**
   * Não há mais nada a descobrir sobre o pagamento. Não faz nada quando a consulta dele já não é a
   * que quem chamou anotou: alguém pediu outra nesse meio tempo, porque há algo novo a descobrir.
   * Também não faz nada quando a hora dessa consulta já chegou: quem tinha algo novo achou o
   * pagamento na hora, e não teve o que mudar.
   *
   * @param scheduled a próxima consulta, como quem chamou a gravou com {@link #schedule}
   */
  void finish(TenantId tenantId, PaymentId paymentId, Instant scheduled);

  /**
   * Alguém está esperando pelo pagamento: a próxima consulta dele vem agora, ou assim que passar
   * {@code pause} desde a última. Nunca mais tarde do que já era, e nunca para um pagamento sobre o
   * qual não há mais nada a descobrir. Não faz nada, e não espera, enquanto a consulta está sendo
   * pega.
   */
  void bringForward(TenantId tenantId, PaymentId paymentId, Duration pause);

  /**
   * Há algo novo a descobrir sobre o pagamento, mesmo que não restasse nada: a próxima consulta
   * dele vem agora, ou assim que passar {@code pause} desde a última. Nunca mais tarde do que já
   * era.
   *
   * <p>Diferente de {@link #bringForward}, espera enquanto a consulta está sendo pega. Quem a está
   * pegando decidiu o que perguntar antes de isto ser sabido, e não vai perguntar de novo tão cedo
   * por conta própria.
   */
  void reopen(TenantId tenantId, PaymentId paymentId, Duration pause);
}
